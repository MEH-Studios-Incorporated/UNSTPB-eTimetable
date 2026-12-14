// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.readRemaining
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.html.*
import kotlinx.io.readByteArray
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.schedule.FacultyTimeZone
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.server.ApiProblem
import net.mehstudios.etimetable.server.Services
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
        call.respondHtml {
            adminPage(
                lang.t("Tokenuri API", "API tokens"),
                admin,
                Section.API_TOKENS,
                context = {
                    +lang.t(
                        "Programele care trimit orarul fără browser se identifică cu un token.",
                        "Automated tools that upload the timetable without a browser sign in with a token.",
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
                                "Un token lasă un program să trimită fișierul cu orarul unui semestru, " +
                                    "cu aceeași verificare ca importul din panou.",
                                "A token lets an external tool upload a semester timetable file, " +
                                    "with the same validation as importing from the dashboard.",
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
                                    td { code { +t.scope } }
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
                                                        "Revoci tokenul? Programul care îl folosește nu mai poate trimite orarul.",
                                                        "Revoke this token? Tools using it will no longer be able to upload timetables.",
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
                                placeholder = lang.t(
                                    "Agentul care pregătește orarul",
                                    "Timetable scheduling script",
                                )
                            }
                        }
                        field("scope", lang.t("Drepturi", "Scope")) {
                            select {
                                id = "scope"
                                name = "scope"
                                option {
                                    value = SCOPE_TIMETABLE_WRITE
                                    +"$SCOPE_TIMETABLE_WRITE (${lang.t("orarul semestrelor", "semester timetables")})"
                                }
                            }
                        }
                        field("expires", lang.t("Expiră pe (opțional)", "Expires on (optional)")) {
                            dateInput(name = "expires") { id = "expires" }
                        }
                    }
                    p("hint") {
                        +lang.t(
                            "Tokenul apare o singură dată, după creare; serverul păstrează doar amprenta lui. " +
                                "Cine îl are poate înlocui orarul oricărui semestru, " +
                                "așa că dă-l doar programului care are nevoie de el.",
                            "The secret appears only once after creation; the server only keeps its hash. " +
                                "Anyone holding it can replace any semester timetable, " +
                                "so share it only with the tool that needs it.",
                        )
                    }
                    div("form-actions") { button { +lang.t("Creează tokenul", "Create token") } }
                }
                h2 { +lang.t("Cum se folosește", "How to use") }
                div("card") { usage("<token>", lang) }
            }
        }
    }

    action("/api-tokens", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val form = call.receiveParameters()
        val name = form["name"].orEmpty().trim()
        val scope = form["scope"].orEmpty()
        val today = Clock.System.facultyNow().date
        val expiryText = form["expires"].orEmpty().trim()
        val expiry = runCatching { LocalDate.parse(expiryText) }.getOrNull()
        val err = when {
            name.isEmpty() || name.length > MAX_TOKEN_NAME -> lang.t(
                "Numele este obligatoriu și are cel mult $MAX_TOKEN_NAME de caractere.",
                "Name is required and must be at most $MAX_TOKEN_NAME characters.",
            )
            scope != SCOPE_TIMETABLE_WRITE -> lang.t("Drepturi necunoscute.", "Unknown scope.")
            expiryText.isNotEmpty() && (expiry == null || expiry <= today) -> lang.t(
                "Data de expirare trebuie să fie după ziua de azi.",
                "Expiry date must be after today.",
            )
            else -> null
        }
        if (err != null) return@action call.respondRedirect("/admin/api-tokens?err=${err.encodeURLParameter()}")
        val (token, secret) = services.apiTokens.create(name, scope, expiry?.atStartOfDayIn(FacultyTimeZone), admin)
        services.audit.record(admin, AuditCategory.ACCOUNTS, "a creat tokenul API ${token.name} ($scope)")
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
                    usage(secret, lang)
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

private fun FlowContent.usage(token: String, lang: AdminLang = AdminLang.RO) {
    p {
        +lang.t(
            "Programul trimite fișierul CSV, în formatul din ghidul de administrare, la adresa semestrului. " +
                "Cu dry_run=true primește doar diferențele și erorile, fără să se salveze ceva; " +
                "fără el, orarul se înlocuiește dacă fișierul nu are erori.",
            "The tool posts the CSV file, in the format documented in the admin guide, to the semester endpoint. " +
                "With dry_run=true it only receives the diff and errors without saving; " +
                "without it, the timetable is replaced if there are no errors.",
        )
    }
    pre("usage") {
        +"curl -X POST \\\n"
        +"  -H \"Authorization: Bearer $token\" \\\n"
        +"  -H \"Content-Type: text/csv\" \\\n"
        +"  --data-binary @orar.csv \\\n"
        +"  \"https://<server>/api/admin/v1/semesters/<${lang.t("semestru", "semester")}>/timetable?dry_run=true\""
    }
}

/**
 * The admin API: programs holding a token from the Tokenuri API page. Answers are JSON;
 * errors use the same [ApiError] body as the app API.
 */
fun Route.adminApiRoutes(services: Services) {
    route("/api/admin/v1") {
        post("/semesters/{id}/timetable") {
            val secret = call.request.header(HttpHeaders.Authorization)
                ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
                ?.substring(7)?.trim()
            val token = secret?.takeIf { it.isNotEmpty() }?.let { services.apiTokens.authenticate(it) }
            if (token == null) {
                call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
                throw ApiProblem(HttpStatusCode.Unauthorized, ErrorCodes.UNAUTHORIZED)
            }
            if (token.scope != SCOPE_TIMETABLE_WRITE) throw ApiProblem(HttpStatusCode.Forbidden, ErrorCodes.FORBIDDEN)

            val semesterId = call.parameters["id"].orEmpty()
            val version = services.datasets.version(semesterId)
                ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NO_SEMESTER)
            val existing = services.datasets.dataset(semesterId)
                ?: throw ApiProblem(HttpStatusCode.NotFound, ErrorCodes.NO_SEMESTER)
            val bytes = call.receiveChannel().readRemaining(MAX_SHEET_BYTES + 1L).readByteArray()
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
            val dryRun = call.request.queryParameters["dry_run"].let { it == "true" || it == "1" }
            if (dryRun) {
                return@post call.respond(
                    check.report(semesterId, dryRun = true, saved = false, version = version),
                )
            }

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
                "token API ${token.name}",
                AuditCategory.TIMETABLE,
                "a importat orarul semestrului $semesterId prin API: ${diffSummary(check.diff)}",
            )
            val newVersion = services.datasets.version(semesterId) ?: version
            call.respond(check.report(semesterId, dryRun = false, saved = true, version = newVersion))
        }
    }
}
