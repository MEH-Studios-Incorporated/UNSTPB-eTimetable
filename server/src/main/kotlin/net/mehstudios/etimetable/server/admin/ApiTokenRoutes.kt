// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.principal
import io.ktor.server.html.respondHtml
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.readRemaining
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.html.*
import kotlinx.io.readByteArray
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.server.ApiProblem
import net.mehstudios.etimetable.server.Services
import net.mehstudios.etimetable.server.agent.AGENT_AUTH
import net.mehstudios.etimetable.server.agent.TokenPrincipal
import net.mehstudios.etimetable.server.timetable.ColumnMatch
import net.mehstudios.etimetable.server.timetable.Csv
import net.mehstudios.etimetable.server.timetable.SheetFile
import net.mehstudios.etimetable.server.timetable.SheetFileError
import kotlin.time.Clock

private const val MAX_TOKEN_NAME = 100

/** The Tokenuri API page, for administrators: make a token for a program, see when it was used, revoke it. */
internal fun Route.apiTokenRoutes(services: Services) {
    page("/api-tokens", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val tokens = services.apiTokens.list()
        val today = Clock.System.facultyNow().date
        call.respondHtml {
            adminPage(
                lang.t("Tokenuri API", "API tokens"),
                admin,
                Section.API_TOKENS,
                context = {
                    +lang.t(
                        "Agenții AI și programele care lucrează cu panoul fără browser se identifică cu un token.",
                        "AI agents and tools that work with the dashboard without a browser sign in with a token.",
                    )
                },
                actions = { a(href = "#new", classes = "btn") { +lang.t("Token nou", "New token") } },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                tableCard {
                    if (tokens.isEmpty()) {
                        emptyState(
                            lang.t("Niciun token", "No tokens"),
                            lang.t(
                                "Un token lasă un agent AI sau un program să citească orarul, să scrie ciorne " +
                                    "de anunțuri și să lucreze cu problemele raportate, după drepturile bifate.",
                                "A token lets an AI agent or a tool read the timetable, write announcement " +
                                    "drafts and work on reported problems, as far as the ticked permissions allow.",
                            ),
                        )
                        return@tableCard
                    }
                    table {
                        thead {
                            tr {
                                th { +lang.t("Nume", "Name") }
                                th { +lang.t("Drepturi", "Scope") }
                                th { +lang.t("Creat", "Created") }
                                th { +lang.t("Expiră", "Expires") }
                                th { +lang.t("Folosit ultima dată", "Last used") }
                                th { +lang.t("Stare", "Status") }
                                th { }
                            }
                        }
                        tbody {
                            val now = Clock.System.now()
                            tokens.forEach { t ->
                                tr {
                                    td {
                                        strong { +t.name }
                                        div("hint") { +t.createdByEmail }
                                    }
                                    td {
                                        ALL_SCOPES.filter { it in t.scopes }.forEach {
                                            code { +it }
                                            +" "
                                        }
                                    }
                                    td("tnum") { +shortTime(t.createdAt, lang) }
                                    td("tnum") {
                                        +(t.expiresAt?.let { shortTime(it, lang) } ?: lang.t("Nu expiră", "Never"))
                                    }
                                    td("tnum") {
                                        +(t.lastUsedAt?.let { shortTime(it, lang) } ?: lang.t("Niciodată", "Never"))
                                    }
                                    td {
                                        when {
                                            t.revokedAt != null -> {
                                                span("dot")
                                                +"${lang.t("Revocat", "Revoked")} ${shortTime(t.revokedAt, lang)}"
                                            }
                                            !t.usable(now) -> {
                                                span("dot")
                                                +lang.t("Expirat", "Expired")
                                            }
                                            else -> {
                                                span("dot ok")
                                                +lang.t("Activ", "Active")
                                            }
                                        }
                                    }
                                    td("actions") {
                                        if (t.revokedAt == null) {
                                            form(
                                                action = "/admin/api-tokens/${t.id}/revoke",
                                                method = FormMethod.post,
                                                classes = "inline",
                                            ) {
                                                onSubmit = "return confirm('${
                                                    lang.t(
                                                        "Revoci tokenul? Agentul sau programul care îl folosește nu mai are acces.",
                                                        "Revoke this token? The agent or tool using it loses access.",
                                                    )
                                                }')"
                                                button(classes = "danger") { +lang.t("Revocă", "Revoke") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                h2 {
                    id = "new"
                    +lang.t("Token nou", "New token")
                }
                form(action = "/admin/api-tokens", method = FormMethod.post, classes = "card") {
                    div("cols") {
                        style = "gap: 0 16px"
                        field("name", lang.t("Nume", "Name")) {
                            textInput(name = "name") {
                                id = "name"
                                required = true
                                maxLength = MAX_TOKEN_NAME.toString()
                                placeholder = lang.t("Asistentul AI al secretariatului", "Secretariat AI assistant")
                            }
                        }
                        field("expires", lang.t("Expiră pe (opțional)", "Expires on (optional)")) {
                            dateInput(name = "expires") {
                                id = "expires"
                                value = today.plus(DEFAULT_DAYS, DateTimeUnit.DAY).toString()
                            }
                        }
                    }
                    div("field") {
                        id = "scopes"
                        label { +lang.t("Ce poate face", "What it may do") }
                        ALL_SCOPES.forEach { scope ->
                            label("check") {
                                checkBoxInput(name = "scope") {
                                    value = scope
                                    checked = scope in DEFAULT_SCOPES
                                }
                                code { +scope }
                                +" ${scopeLabel(scope, lang)}"
                            }
                        }
                        p("hint") {
                            +lang.t(
                                "Niciun token nu vede numele, emailurile sau telefoanele studenților: " +
                                    "ce citește un agent ajunge la firma care îi rulează modelul. " +
                                    "Fără $SCOPE_POSTS_PUBLISH, agentul scrie doar ciorne, pe care le publică un om din panou.",
                                "No token sees students' names, emails or phone numbers: " +
                                    "what an agent reads goes to the company that runs its model. " +
                                    "Without $SCOPE_POSTS_PUBLISH, the agent only writes drafts, which a person publishes from the dashboard.",
                            )
                        }
                    }
                    p("hint") {
                        +lang.t(
                            "Tokenul apare o singură dată, după creare; serverul păstrează doar amprenta lui. " +
                                "Cine îl are poate face tot ce permite tokenul, " +
                                "așa că dă-l doar agentului sau programului care are nevoie de el.",
                            "The secret appears only once after creation; the server only keeps its hash. " +
                                "Anyone holding it can do what the token allows, " +
                                "so share it only with the agent or tool that needs it.",
                        )
                    }
                    div("form-actions") { button { +lang.t("Creează tokenul", "Create token") } }
                }
                h2 { +lang.t("Cum se folosește", "How to use") }
                div("card") { usage("<token>", baseUrl(call), lang) }
            }
        }
    }

    action("/api-tokens", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val form = call.receiveParameters()
        val name = form["name"].orEmpty().trim()
        val scopes = form.getAll("scope").orEmpty().toSet()
        val today = Clock.System.facultyNow().date
        val expiryText = form["expires"].orEmpty().trim()
        val expiry = runCatching { LocalDate.parse(expiryText) }.getOrNull()
        val err = when {
            name.isEmpty() || name.length > MAX_TOKEN_NAME -> lang.t(
                "Numele este obligatoriu și are cel mult $MAX_TOKEN_NAME de caractere.",
                "Name is required and must be at most $MAX_TOKEN_NAME characters.",
            )
            scopes.isEmpty() -> lang.t("Bifează cel puțin un drept.", "Tick at least one permission.")
            !ALL_SCOPES.containsAll(scopes) -> lang.t("Drepturi necunoscute.", "Unknown permission.")
            expiryText.isNotEmpty() && (expiry == null || expiry <= today) -> lang.t(
                "Data de expirare trebuie să fie după ziua de azi.",
                "Expiry date must be after today.",
            )
            else -> null
        }
        if (err != null) return@action call.respondRedirect("/admin/api-tokens?err=${err.encodeURLParameter()}")
        val (token, secret) = services.apiTokens.create(name, scopes, expiry?.atStartOfDayIn(FacultyTimeZone), admin)
        services.audit.record(
            admin,
            AuditCategory.ACCOUNTS,
            "a creat tokenul API ${token.name} (${scopes.joinToString(", ")})",
        )
        call.respondHtml {
            adminPage(
                lang.t("Token creat", "Token created"),
                admin,
                Section.API_TOKENS,
                context = { a(href = "/admin/api-tokens") { +lang.t("Tokenuri API", "API tokens") } },
            ) {
                div("card") {
                    p {
                        +lang.t(
                            "Tokenul ${token.name}. Copiază-l acum în programul care îl folosește: " +
                                "nu îl mai poți vedea după ce pleci de pe pagină.",
                            "Token ${token.name}. Copy it now into the tool that uses it: " +
                                "you will not be able to see it again after leaving this page.",
                        )
                    }
                    p("secret") { +secret }
                    usage(secret, baseUrl(call), lang)
                    div("form-actions") {
                        a(href = "/admin/api-tokens", classes = "btn") { +lang.t("L-am copiat", "I copied it") }
                    }
                }
            }
        }
    }

    action("/api-tokens/{id}/revoke", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val token = uuid(call.parameters["id"])?.let { services.apiTokens.revoke(it) }
            ?: return@action call.respondRedirect("/admin/api-tokens")
        services.audit.record(admin, AuditCategory.ACCOUNTS, "a revocat tokenul API ${token.name}")
        call.respondRedirect(
            "/admin/api-tokens?msg=${
                lang.t("Tokenul ${token.name} a fost revocat.", "Token ${token.name} revoked.").encodeURLParameter()
            }",
        )
    }
}

/** Days a new token lasts unless the form says otherwise. */
private const val DEFAULT_DAYS = 90

/** Ticked on a new token: reading, and drafts that a person still publishes. */
private val DEFAULT_SCOPES = setOf(SCOPE_TIMETABLE_READ, SCOPE_POSTS_DRAFT, SCOPE_REPORTS_READ, SCOPE_RESULTS_READ)

internal fun scopeLabel(scope: String, lang: AdminLang): String = when (scope) {
    SCOPE_TIMETABLE_READ -> lang.t(
        "citește orarul, semestrele și calendarul",
        "reads the timetable, semesters and calendar",
    )
    SCOPE_TIMETABLE_WRITE -> lang.t("încarcă orarul unui semestru", "uploads a semester's timetable")
    SCOPE_POSTS_DRAFT -> lang.t(
        "citește anunțurile și evenimentele, scrie ciorne",
        "reads announcements and events, writes drafts",
    )
    SCOPE_POSTS_PUBLISH -> lang.t(
        "publică, modifică și șterge; publicarea anunță telefoanele tuturor studenților",
        "publishes, edits and deletes; publishing notifies every student's phone",
    )
    SCOPE_REPORTS_READ -> lang.t(
        "citește problemele de orar raportate, fără cine le-a trimis",
        "reads reported timetable problems, without who sent them",
    )
    SCOPE_REPORTS_WRITE -> lang.t("închide sau respinge o problemă raportată", "closes or dismisses a reported problem")
    SCOPE_RESULTS_READ -> lang.t(
        "citește rezultatele sondajelor și răspunsurile la formulare, fără nume",
        "reads poll totals and form answers, without names",
    )
    else -> scope
}

/** The address agents use, as the browser reached this page. */
internal fun baseUrl(call: ApplicationCall): String {
    val origin = call.request.origin
    val port = origin.serverPort
    val default = (origin.scheme == "https" && port == 443) || (origin.scheme == "http" && port == 80)
    return "${origin.scheme}://${origin.serverHost}" + if (default) "" else ":$port"
}

private fun FlowContent.usage(token: String, base: String, lang: AdminLang = AdminLang.RO) {
    p {
        +lang.t(
            "Agenții AI se conectează prin MCP la adresa de mai jos, cu tokenul în antetul Authorization. " +
                "Claude Code, de exemplu:",
            "AI agents connect over MCP to the address below, with the token in the Authorization header. " +
                "For example, Claude Code:",
        )
    }
    pre("usage") {
        +"claude mcp add --transport http etimetable $base/mcp \\\n"
        +"  --header \"Authorization: Bearer $token\""
    }
    p {
        +lang.t(
            "Cursor, în mcp.json (VS Code, Gemini CLI și ceilalți cer aceeași adresă și același antet, în formatul lor):",
            "Cursor, in mcp.json (VS Code, Gemini CLI and the others take the same address and header, in their own format):",
        )
    }
    pre("usage") {
        +"{\n"
        +"  \"mcpServers\": {\n"
        +"    \"etimetable\": {\n"
        +"      \"url\": \"$base/mcp\",\n"
        +"      \"headers\": { \"Authorization\": \"Bearer $token\" }\n"
        +"    }\n"
        +"  }\n"
        +"}"
    }
    p {
        +lang.t(
            "Fără MCP, aceleași unelte sunt la $base/api/admin/v1/tools, descrise în ",
            "Without MCP, the same tools are at $base/api/admin/v1/tools, described in ",
        )
        a(href = "/api/admin/v1/openapi.json") { +"openapi.json" }
        +lang.t(". Orarul se poate trimite și ca fișier CSV:", ". A timetable can also be sent as a CSV file:")
    }
    pre("usage") {
        +"curl -X POST \\\n"
        +"  -H \"Authorization: Bearer $token\" \\\n"
        +"  -H \"Content-Type: text/csv\" \\\n"
        +"  --data-binary @orar.csv \\\n"
        +"  \"$base/api/admin/v1/semesters/<${lang.t("semestru", "semester")}>/timetable?dry_run=true\""
    }
}

/** The token [AGENT_AUTH] accepted for this call. */
internal fun ApplicationCall.apiToken(): ApiToken =
    checkNotNull(principal<TokenPrincipal>()) { "route outside authenticate(AGENT_AUTH)" }.token

/**
 * Checks [bytes] as the new timetable of [semesterId] and, unless [dryRun], saves it. The
 * same path for the HTTP upload and the agent tools; [token] signs the audit entry.
 */
internal suspend fun importTimetable(
    services: Services,
    token: ApiToken,
    semesterId: String,
    bytes: ByteArray,
    dryRun: Boolean,
): TimetableImportReport {
    val version = services.datasets.version(semesterId)
        ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NO_SEMESTER)
    val existing = services.datasets.dataset(semesterId)
        ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NO_SEMESTER)
    if (bytes.size > MAX_SHEET_BYTES) {
        throw ApiProblem(HttpStatusCode.PayloadTooLarge, ApiError(ErrorCodes.BAD_REQUEST, "at most 5 MB"))
    }
    val text = try {
        SheetFile.text(bytes)
    } catch (e: SheetFileError) {
        throw ApiProblem(HttpStatusCode.BadRequest, ApiError(ErrorCodes.BAD_REQUEST, e.message.orEmpty()))
    }
    val rows = Csv.parse(text)
    val check = checkImport(existing, rows, ColumnMatch.detect(rows.firstOrNull().orEmpty()))
    if (dryRun) return check.report(semesterId, dryRun = true, saved = false, version = version)

    val imported = check.result.dataset
        ?: throw ApiProblem(
            HttpStatusCode.Conflict,
            ApiError(ErrorCodes.INVALID_TIMETABLE, details = check.result.errors),
        )
    try {
        services.datasets.replace(imported, makeCurrent = false, expectedVersion = version)
    } catch (_: IllegalStateException) {
        throw ApiProblem(HttpStatusCode.Conflict, ErrorCodes.TIMETABLE_CHANGED)
    }
    services.audit.record(
        null,
        token.actor,
        AuditCategory.TIMETABLE,
        "a importat orarul semestrului $semesterId prin API: ${diffSummary(check.diff)}",
    )
    val newVersion = services.datasets.version(semesterId) ?: version
    return check.report(semesterId, dryRun = false, saved = true, version = newVersion)
}

/**
 * The timetable upload of the admin API, for programs holding a token from the Tokenuri API
 * page. Answers are JSON; errors use the same [ApiError] body as the app API. Mounted by
 * `agentRoutes`, inside its authentication and rate limit.
 */
fun Route.adminApiRoutes(services: Services) {
    route("/api/admin/v1") {
        post("/semesters/{id}/timetable") {
            val token = call.apiToken()
            if (SCOPE_TIMETABLE_WRITE !in token.scopes) throw ApiProblem(HttpStatusCode.Forbidden, ErrorCodes.FORBIDDEN)
            val bytes = call.receiveChannel().readRemaining(MAX_SHEET_BYTES + 1L).readByteArray()
            val dryRun = call.request.queryParameters["dry_run"].let { it == "true" || it == "1" }
            call.respond(importTimetable(services, token, call.parameters["id"].orEmpty(), bytes, dryRun))
        }
    }
}
