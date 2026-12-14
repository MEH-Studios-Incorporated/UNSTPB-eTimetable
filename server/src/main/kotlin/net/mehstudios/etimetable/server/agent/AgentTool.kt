// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.agent

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.server.ApiProblem
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.admin.ApiToken
import net.mehstudios.etimetable.server.admin.AuditCategory

/**
 * One thing an agent can do. The same object answers `tools/call` on /mcp and
 * POST /api/admin/v1/tools/<name>, so the two cannot drift apart.
 */
class AgentTool(
    val name: String,
    val title: String,
    val description: String,
    /** The permission the token needs; null for tools every token may call. */
    val scope: String?,
    /** JSON Schema of the arguments. */
    val input: JsonObject,
    val readOnly: Boolean = true,
    val destructive: Boolean = false,
    val run: suspend ToolCall.(JsonObject) -> JsonElement,
) {
    fun allowedFor(token: ApiToken) = scope == null || scope in token.scopes
}

/** What a tool runs with: the server and the token that called it. */
class ToolCall(val services: Services, val token: ApiToken) {
    suspend fun audit(category: AuditCategory, summary: String) =
        services.audit.record(null, token.actor, category, summary)
}

/** Stops the tool; the agent gets [message] as text it can act on. */
fun fail(
    message: String,
    status: HttpStatusCode = HttpStatusCode.BadRequest,
    code: String = ErrorCodes.BAD_REQUEST,
): Nothing = throw ApiProblem(status, ApiError(code, message))

fun notFound(message: String): Nothing = fail(message, HttpStatusCode.NotFound, ErrorCodes.NOT_FOUND)

/** Refuses arguments the schema does not name, so a misspelt one is not silently ignored. */
internal fun checkArguments(tool: AgentTool, args: JsonObject) {
    val known = (tool.input["properties"] as? JsonObject)?.keys.orEmpty()
    val unknown = args.keys - known
    if (unknown.isNotEmpty()) {
        fail(
            "Unknown argument ${unknown.joinToString()}. ${tool.name} takes: " +
                known.joinToString().ifEmpty { "no arguments" } + ".",
        )
    }
    (tool.input["required"] as? JsonArray)?.map { (it as JsonPrimitive).content }?.forEach { name ->
        if (args[name] == null || args[name] is JsonNull) fail("$name is required.")
    }
}

internal fun JsonObject.text(name: String): String? = when (val v = this[name]) {
    null, JsonNull -> null
    is JsonPrimitive -> if (v.isString) v.content else fail("$name must be a string.")
    else -> fail("$name must be a string.")
}

internal fun JsonObject.int(name: String): Int? = when (val v = this[name]) {
    null, JsonNull -> null
    is JsonPrimitive -> v.intOrNull ?: fail("$name must be a whole number.")
    else -> fail("$name must be a whole number.")
}

internal fun JsonObject.bool(name: String): Boolean? = when (val v = this[name]) {
    null, JsonNull -> null
    is JsonPrimitive -> v.booleanOrNull ?: fail("$name must be true or false.")
    else -> fail("$name must be true or false.")
}

internal fun JsonObject.obj(name: String): JsonObject? = when (val v = this[name]) {
    null, JsonNull -> null
    is JsonObject -> v
    else -> fail("$name must be an object.")
}

internal fun JsonObject.list(name: String): List<JsonElement>? = when (val v = this[name]) {
    null, JsonNull -> null
    is JsonArray -> v
    else -> fail("$name must be a list.")
}

internal fun JsonElement.asText(what: String): String =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail("$what must be a string.")

internal fun JsonElement.asObject(what: String): JsonObject = this as? JsonObject ?: fail("$what must be an object.")

/** Paging arguments: [offset] from 0, [limit] at most [max]. */
internal fun JsonObject.page(default: Int, max: Int): Pair<Int, Int> {
    val offset = int("offset") ?: 0
    val limit = int("limit") ?: default
    if (offset < 0) fail("offset cannot be negative.")
    if (limit !in 1..max) fail("limit must be between 1 and $max.")
    return offset to limit
}

// JSON Schema pieces for the tools' arguments.

internal fun stringProp(description: String, enum: List<String>? = null): JsonObject = buildJsonObject {
    put("type", "string")
    put("description", description)
    if (enum != null) putJsonArray("enum") { enum.forEach { add(JsonPrimitive(it)) } }
}

internal fun intProp(description: String, minimum: Int? = null, maximum: Int? = null): JsonObject = buildJsonObject {
    put("type", "integer")
    put("description", description)
    if (minimum != null) put("minimum", minimum)
    if (maximum != null) put("maximum", maximum)
}

internal fun boolProp(description: String): JsonObject = buildJsonObject {
    put("type", "boolean")
    put("description", description)
}

internal fun arrayProp(description: String, items: JsonObject): JsonObject = buildJsonObject {
    put("type", "array")
    put("description", description)
    put("items", items)
}

internal fun objectSchema(
    vararg properties: Pair<String, JsonObject>,
    required: List<String> = emptyList(),
    description: String? = null,
): JsonObject = buildJsonObject {
    put("type", "object")
    if (description != null) put("description", description)
    putJsonObject("properties") { properties.forEach { (name, schema) -> put(name, schema) } }
    if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    put("additionalProperties", false)
}

internal val offsetProp = intProp("Skip this many results, for the next page.", minimum = 0)

internal fun limitProp(default: Int, max: Int) = intProp("At most this many results (default $default).", 1, max)
