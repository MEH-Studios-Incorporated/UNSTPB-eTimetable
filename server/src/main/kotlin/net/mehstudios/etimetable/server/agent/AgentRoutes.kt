// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.agent

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.server.ApiProblem
import net.mehstudios.etimetable.server.ServerConfig
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.admin.ApiToken
import net.mehstudios.etimetable.server.admin.adminApiRoutes
import net.mehstudios.etimetable.server.admin.apiToken
import net.mehstudios.etimetable.server.admin.baseUrl
import org.slf4j.LoggerFactory

/** API tokens from the Tokenuri API page, for /mcp and /api/admin/v1. */
const val AGENT_AUTH = "agent"

/** Per token: 60 calls a minute. */
val AGENT_RATE_LIMIT = RateLimitName("agent")

/** Larger bodies get 413: a timetable is at most 5 MB and a cover picture 8 MB, in base64. */
private const val MAX_BODY_BYTES = 16 * 1024 * 1024

data class TokenPrincipal(val token: ApiToken)

/**
 * The body of the 401 for a missing, wrong, revoked or expired token, saying where to get one.
 */
suspend fun ApplicationCall.respondTokenMissing() {
    response.header(HttpHeaders.WWWAuthenticate, "Bearer")
    respond(
        HttpStatusCode.Unauthorized,
        ApiError(
            ErrorCodes.UNAUTHORIZED,
            "Send an API token from the dashboard's API tokens page as \"Authorization: Bearer <token>\". " +
                "See /llms.txt.",
        ),
    )
}

private val log = LoggerFactory.getLogger("net.mehstudios.etimetable.server.agent")

/** Newest first; a client asking for another one gets the newest. */
private val MCP_VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05")

private const val INSTRUCTIONS =
    "The dashboard of UNSTPB eTimetable, the timetable app of FAIMA (UNSTPB). Call get_overview first. " +
        "Announcements reach every student. Write drafts and let the person check them; publish, " +
        "upload or delete only when the person asked for it. Times are in Europe/Bucharest."

/**
 * Agent access (docs/agent-api.md): MCP on /mcp and the same tools over plain HTTP under
 * /api/admin/v1/tools, plus the files that tell a visiting agent where to look. Addresses in
 * them use [publicUrl] (ETT_PUBLIC_URL) when it is set, else the address the request came to.
 */
fun Route.agentRoutes(services: Services, publicUrl: String? = null) {
    // authentication first, so the rate limit counts per real token
    authenticate(AGENT_AUTH) {
        rateLimit(AGENT_RATE_LIMIT) { agentApi(services) }
    }
    // GET on /mcp opens a server-to-client stream in MCP; this server sends nothing unasked
    get("/mcp") {
        call.response.header(HttpHeaders.Allow, HttpMethod.Post.value)
        call.respond(HttpStatusCode.MethodNotAllowed)
    }
    get("/api/admin/v1/openapi.json") { call.respond(openApi(publicUrl?.trimEnd('/') ?: baseUrl(call))) }
    get("/llms.txt") {
        call.respondText(
            llmsTxt(publicUrl?.trimEnd('/') ?: baseUrl(call)),
            ContentType.parse("text/markdown; charset=utf-8"),
        )
    }
    get("/robots.txt") { call.respondText(ROBOTS_TXT, ContentType.Text.Plain) }
}

private fun Route.agentApi(services: Services) {
    adminApiRoutes(services)
    post("/mcp") { mcp(call, services) }
    route("/api/admin/v1/tools") {
        get {
            val token = call.apiToken()
            call.respond(
                buildJsonObject {
                    putJsonArray("tools") {
                        AGENT_TOOLS.filter { it.allowedFor(token) }.forEach { t ->
                            add(
                                buildJsonObject {
                                    put("name", t.name)
                                    put("title", t.title)
                                    put("description", t.description)
                                    put("permission", t.scope)
                                    put("input_schema", t.input)
                                },
                            )
                        }
                    }
                },
            )
        }
        post("/{name}") {
            val token = call.apiToken()
            val tool = AGENT_TOOLS.firstOrNull { it.name == call.parameters["name"] }
                ?: notFound("There is no tool ${call.parameters["name"]}. GET /api/admin/v1/tools lists them.")
            val text = call.receiveLimited()
            val args = if (text.isBlank()) {
                JsonObject(emptyMap())
            } else {
                runCatching { AppJson.parseToJsonElement(text) }.getOrNull() as? JsonObject
                    ?: fail("The body must be a JSON object with the tool's arguments.")
            }
            call.respond(run(tool, args, services, token))
        }
    }
}

private suspend fun ApplicationCall.receiveLimited(): String {
    val bytes = receiveChannel().readRemaining(MAX_BODY_BYTES + 1L).readByteArray()
    if (bytes.size > MAX_BODY_BYTES) {
        throw ApiProblem(HttpStatusCode.PayloadTooLarge, ApiError(ErrorCodes.BAD_REQUEST, "at most 16 MB"))
    }
    return bytes.decodeToString()
}

private suspend fun run(tool: AgentTool, args: JsonObject, services: Services, token: ApiToken): JsonElement {
    if (!tool.allowedFor(token)) {
        fail(
            "This token may not call ${tool.name}: it needs the ${tool.scope} permission, " +
                "which an administrator ticks on the dashboard's API tokens page.",
            HttpStatusCode.Forbidden,
            ErrorCodes.FORBIDDEN,
        )
    }
    checkArguments(tool, args)
    return tool.run(ToolCall(services, token), args)
}

private suspend fun mcp(call: RoutingCall, services: Services) {
    // MCP asks servers to check Origin against DNS rebinding; agents send none, browsers do
    call.request.header(HttpHeaders.Origin)?.let { origin ->
        val host = origin.substringAfter("://").substringBefore('/')
        val own = call.request.header(HttpHeaders.Host) ?: call.request.origin.serverHost
        if (!host.equals(own, ignoreCase = true)) return call.respond(HttpStatusCode.Forbidden)
    }
    val token = call.apiToken()
    val message = runCatching { AppJson.parseToJsonElement(call.receiveLimited()) }.getOrNull()
    if (message !is JsonObject) {
        val error = rpcError(JsonNull, -32700, "The body must be one JSON-RPC message.")
        return call.respondText(error.toString(), ContentType.Application.Json, HttpStatusCode.BadRequest)
    }
    val id = message["id"]
    val method = (message["method"] as? JsonPrimitive)?.content
    // a notification, or the answer to a request this server never sends
    if (id == null || method == null) return call.respond(HttpStatusCode.Accepted)
    val params = message["params"] as? JsonObject ?: JsonObject(emptyMap())
    val reply = when (method) {
        "initialize" -> rpcResult(id, initialize(params))
        "ping" -> rpcResult(id, JsonObject(emptyMap()))
        "tools/list" -> rpcResult(
            id,
            buildJsonObject {
                putJsonArray("tools") { AGENT_TOOLS.filter { it.allowedFor(token) }.forEach { add(mcpTool(it)) } }
            },
        )
        "tools/call" -> {
            val name = (params["name"] as? JsonPrimitive)?.content
            val tool = AGENT_TOOLS.firstOrNull { it.name == name }
            if (tool == null) {
                rpcError(id, -32602, "There is no tool $name.")
            } else {
                rpcResult(
                    id,
                    callTool(tool, params["arguments"] as? JsonObject ?: JsonObject(emptyMap()), services, token),
                )
            }
        }
        else -> rpcError(id, -32601, "This server does not handle $method.")
    }
    call.respondText(reply.toString(), ContentType.Application.Json)
}

private fun initialize(params: JsonObject): JsonObject {
    val asked = (params["protocolVersion"] as? JsonPrimitive)?.content
    return buildJsonObject {
        put("protocolVersion", asked?.takeIf { it in MCP_VERSIONS } ?: MCP_VERSIONS.first())
        putJsonObject("capabilities") { putJsonObject("tools") { put("listChanged", false) } }
        putJsonObject("serverInfo") {
            put("name", "unstpb-etimetable")
            put("title", "UNSTPB eTimetable")
            put("version", ServerConfig.version)
        }
        put("instructions", INSTRUCTIONS)
    }
}

private fun mcpTool(t: AgentTool) = buildJsonObject {
    put("name", t.name)
    put("title", t.title)
    put("description", t.description)
    put("inputSchema", t.input)
    putJsonObject("annotations") {
        put("title", t.title)
        put("readOnlyHint", t.readOnly)
        put("destructiveHint", t.destructive)
        put("openWorldHint", false)
    }
}

/** A tool's answer, or its failure as text the agent reads and can act on (isError). */
private suspend fun callTool(tool: AgentTool, args: JsonObject, services: Services, token: ApiToken): JsonObject {
    val (result, error) = try {
        run(tool, args, services, token) to null
    } catch (e: ApiProblem) {
        null to listOf(e.error.message.ifEmpty { e.error.code }).plus(e.error.details).joinToString("\n")
    } catch (e: Exception) {
        log.error("Agent tool ${tool.name} failed", e)
        null to "The server could not finish ${tool.name}. Nothing more is known here; the server log has the details."
    }
    return buildJsonObject {
        putJsonArray("content") {
            add(
                buildJsonObject {
                    put("type", "text")
                    put("text", error ?: result.toString())
                },
            )
        }
        if (result is JsonObject) put("structuredContent", result)
        put("isError", error != null)
    }
}

private fun rpcResult(id: JsonElement, result: JsonElement) = buildJsonObject {
    put("jsonrpc", "2.0")
    put("id", id)
    put("result", result)
}

private fun rpcError(id: JsonElement, code: Int, message: String) = buildJsonObject {
    put("jsonrpc", "2.0")
    put("id", id)
    putJsonObject("error") {
        put("code", code)
        put("message", message)
    }
}

private fun openApi(base: String): JsonObject = buildJsonObject {
    put("openapi", "3.1.0")
    putJsonObject("info") {
        put("title", "UNSTPB eTimetable admin API")
        put("version", ServerConfig.version)
        put(
            "description",
            "The tools an agent or a script can call with an API token from the dashboard's API tokens page. " +
                "The same tools are on the MCP server at $base/mcp. See $base/llms.txt.",
        )
    }
    putJsonArray("servers") { add(buildJsonObject { put("url", "$base/api/admin/v1") }) }
    putJsonObject("components") {
        putJsonObject("securitySchemes") {
            putJsonObject("token") {
                put("type", "http")
                put("scheme", "bearer")
            }
        }
    }
    putJsonArray("security") { add(buildJsonObject { putJsonArray("token") { } }) }
    putJsonObject("paths") {
        AGENT_TOOLS.forEach { t ->
            putJsonObject("/tools/${t.name}") {
                putJsonObject("post") {
                    put("operationId", t.name)
                    put("summary", t.title)
                    put("description", t.description + (t.scope?.let { " Needs the $it permission." } ?: ""))
                    putJsonObject("requestBody") {
                        put("required", false)
                        putJsonObject("content") { putJsonObject("application/json") { put("schema", t.input) } }
                    }
                    putJsonObject("responses") {
                        putJsonObject("200") { put("description", "The result, a JSON object.") }
                        putJsonObject("400") { put("description", "Wrong arguments; message says which.") }
                        putJsonObject("401") { put("description", "No token, or a revoked or expired one.") }
                        putJsonObject("403") { put("description", "The token lacks the permission.") }
                        putJsonObject("429") { put("description", "Over 60 calls a minute.") }
                    }
                }
            }
        }
    }
}

private fun llmsTxt(base: String): String = buildString {
    appendLine("# UNSTPB eTimetable")
    appendLine()
    appendLine(
        "> The timetable app of FAIMA, the Faculty of Entrepreneurship, Business Engineering and Management " +
            "at UNSTPB (Bucharest). This server sends students their timetable, announcements and events, " +
            "and has a dashboard for faculty staff at $base/admin.",
    )
    appendLine()
    appendLine("## For AI agents")
    appendLine()
    appendLine(
        "Faculty staff can have an AI agent work with the dashboard. The agent does not sign in to the web " +
            "pages and should not scrape them. It uses an API token that an administrator makes on the " +
            "dashboard's API tokens page ($base/admin/api-tokens), with the permissions ticked there.",
    )
    appendLine()
    appendLine("- MCP server (Streamable HTTP): $base/mcp, with the header `Authorization: Bearer <token>`.")
    appendLine("- The same tools over plain HTTP: POST $base/api/admin/v1/tools/<name> with the arguments as JSON.")
    appendLine("- OpenAPI description: $base/api/admin/v1/openapi.json")
    appendLine()
    appendLine(
        "No token can read students' names, emails or phone numbers, manage accounts or tokens, or change " +
            "server settings. Every change an agent makes is in the dashboard's audit log under the token's name. " +
            "Announcements go to every student. A draft reaches nobody until it is published.",
    )
    appendLine()
    appendLine("## Tools")
    appendLine()
    AGENT_TOOLS.forEach { t ->
        appendLine("- ${t.name}${t.scope?.let { " ($it)" } ?: ""}: ${t.description}")
    }
    appendLine()
    appendLine("## Public pages")
    appendLine()
    appendLine("- $base/: what the app does and where to download it, in Romanian or English (?lang=en).")
}

private const val ROBOTS_TXT = """# AI agents: read /llms.txt. Staff agents use the MCP server at /mcp with an
# API token; the dashboard pages are for people and need a staff account.
User-agent: *
Allow: /llms.txt
Allow: /api/admin/v1/openapi.json
Disallow: /admin/
Disallow: /api/
Disallow: /mcp
"""
