// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.html.respondHtml
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.code
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul
import net.mehstudios.etimetable.api.API_VERSION
import net.mehstudios.etimetable.server.MIN_APP_VERSION
import net.mehstudios.etimetable.server.ServerConfig
import net.mehstudios.etimetable.server.ServerSetup
import net.mehstudios.etimetable.server.Services
import java.io.File
import java.lang.management.ManagementFactory
import java.time.LocalDate
import java.util.Locale
import kotlin.time.Instant

/** What the Server page shows, gathered on each visit. */
internal class ServerState(
    val version: String,
    val startedAt: Instant,
    val serverId: String?,
    val postgres: String,
    val database: String,
    val databaseBytes: Long,
    val schemaVersion: String?,
    val updates: List<AuditEntry>,
    /** Versions the updater tried and gave up on; it does not try them again by itself. */
    val failedVersions: List<String>,
    val backups: List<File>?,
    val home: File?,
    val inDocker: Boolean,
    val diskFree: Long?,
    val diskTotal: Long?,
)

internal suspend fun serverState(services: Services): ServerState {
    val setup = services.setup
    val (postgres, database, size, schema) = services.db.connection.use { c ->
        fun one(sql: String) =
            c.createStatement().use { st -> st.executeQuery(sql).use { if (it.next()) it.getString(1) else null } }
        listOf(
            one("SHOW server_version"),
            one("SELECT current_database()"),
            one("SELECT pg_database_size(current_database())"),
            one("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1"),
        )
    }
    val home = setup.home
    return ServerState(
        version = ServerConfig.version,
        startedAt = Instant.fromEpochMilliseconds(ManagementFactory.getRuntimeMXBean().startTime),
        serverId = runCatching { services.identity.id() }.getOrNull(),
        postgres = postgres.orEmpty().substringBefore(" "),
        database = database.orEmpty(),
        databaseBytes = size?.toLongOrNull() ?: 0,
        schemaVersion = schema,
        updates = services.audit.page(AuditFilter(category = AuditCategory.SYSTEM), 0, 5),
        failedVersions = home?.resolve("updates")?.listFiles()
            ?.mapNotNull { it.name.removePrefix("failed-").takeIf { v -> v != it.name } }
            ?.sorted()
            .orEmpty(),
        backups = home?.resolve("backups")?.takeIf { it.isDirectory }
            ?.listFiles { f -> f.name.startsWith("etimetable-") }
            ?.sortedByDescending { it.lastModified() },
        home = home,
        inDocker = setup.inDocker,
        diskFree = home?.usableSpace,
        diskTotal = home?.totalSpace,
    )
}

internal fun Route.serverRoutes(services: Services) {
    page("/server", services, Access.SERVER) { admin ->
        val lang = admin.lang
        val state = serverState(services)
        val setup = services.setup
        call.respondHtml {
            adminPage(
                "Server",
                admin,
                Section.SERVER,
                context = {
                    +lang.t(
                        "Starea serverului și setările lui. Setările se schimbă din instalator, nu de aici.",
                        "Server status and configuration. Settings are changed from the installer, not here.",
                    )
                },
            ) {
                div("overview") {
                    div("ov-main") {
                        versionCard(state, lang)
                        updatesCard(state, lang)
                        settingsCard(setup, lang)
                    }
                    div("ov-side") {
                        databaseCard(state, lang)
                        pushCard(setup, lang)
                        machineCard(state, lang)
                        backupsCard(state, lang)
                        supportCard(lang)
                        diagnosticsCard(lang)
                    }
                }
            }
        }
    }
    // A plain-text snapshot for support and IT: state, settings without secrets, recent log.
    page("/server/diagnostics", services, Access.SERVER) { admin ->
        val text = diagnosticsText(serverState(services), services.setup, admin.lang)
        val name = "etimetable-diagnostic-${LocalDate.now()}.txt"
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, name).toString(),
        )
        call.respondText(text, ContentType.Text.Plain)
    }
}

private fun FlowContent.card(title: String, more: (FlowContent.() -> Unit)? = null, body: FlowContent.() -> Unit) {
    section("ov-card") {
        div("ov-head") {
            h2 { +title }
            more?.invoke(this)
        }
        body()
    }
}

private fun FlowContent.facts(vararg lines: Pair<String, String>) {
    ul("ov-list facts") {
        lines.forEach { (what, value) ->
            li {
                span("what") { +what }
                span("value tnum") { +value }
            }
        }
    }
}

private fun FlowContent.versionCard(s: ServerState, lang: AdminLang = AdminLang.RO) {
    card(lang.t("Versiune", "Version")) {
        facts(
            lang.t("Rulează", "Running") to s.version,
            lang.t("Pornit", "Started") to shortTime(s.startedAt, lang),
            lang.t("Id-ul serverului", "Server ID") to (s.serverId ?: lang.t("necunoscut", "unknown")),
            lang.t("Versiunea API", "API version") to API_VERSION.toString(),
            lang.t("Aplicația cerută", "Minimum app") to if (MIN_APP_VERSION == "0.0.0") {
                lang.t("orice versiune", "any version")
            } else {
                lang.t("$MIN_APP_VERSION sau mai nouă", "$MIN_APP_VERSION or newer")
            },
        )
        p("ov-foot") {
            +lang.t("Pentru monitorizare: ", "For monitoring: ")
            a(href = "/api/v1/health") { code { +"/api/v1/health" } }
            +lang.t(
                " răspunde 200 cât timp serverul și baza de date merg.",
                " returns 200 while the server and database are running.",
            )
        }
    }
}

private fun FlowContent.updatesCard(s: ServerState, lang: AdminLang = AdminLang.RO) {
    card(
        lang.t("Actualizări", "Updates"),
        more = { a(href = "/admin/audit?category=system", classes = "more") { +lang.t("Tot jurnalul", "Full log") } },
    ) {
        if (s.failedVersions.isNotEmpty()) {
            notice(
                lang.t(
                    "Nu au pornit: ${s.failedVersions.joinToString()}. Serverul a rămas pe versiunea veche și nu le " +
                        "mai încearcă singur; detaliile sunt în jurnalul actualizărilor, pe calculator.",
                    "Failed to start: ${s.failedVersions.joinToString()}. The server stayed on the previous version " +
                        "and will not retry them automatically; details are in the update log on the host.",
                ),
                error = true,
            )
        }
        if (s.updates.isEmpty()) {
            emptyState(
                lang.t("Nicio actualizare încă", "No updates yet"),
                lang.t(
                    "Aici apar versiunile cu care a pornit serverul.",
                    "The versions the server has started with appear here.",
                ),
            )
        } else {
            ul("ov-list audit") {
                s.updates.forEach { e ->
                    li {
                        span("when tnum") { +shortTime(e.at, lang) }
                        span("text") { +e.summary }
                    }
                }
            }
        }
        p("ov-foot") {
            +lang.t(
                "Serverul se actualizează singur, în cel mult o oră de la o versiune nouă publicată de " +
                    "Multimedia Entertainment Hub LLC, dacă actualizările automate sunt pornite la instalare. " +
                    "Fiecare actualizare face întâi o copie a bazei de date.",
                "The server updates itself within about an hour of a new release from " +
                    "Multimedia Entertainment Hub LLC, if automatic updates were enabled during installation. " +
                    "Each update takes a database backup first.",
            )
        }
    }
}

private fun FlowContent.settingsCard(setup: ServerSetup, lang: AdminLang = AdminLang.RO) {
    val c = setup.config
    card(lang.t("Setări", "Settings")) {
        if (c == null) {
            emptyState(
                lang.t("Setările nu sunt cunoscute", "Settings are not known"),
                lang.t("Serverul rulează din mediul de dezvoltare.", "The server is running in development mode."),
            )
            return@card
        }
        fun shown(value: String?, empty: String) = value?.takeIf { it.isNotBlank() } ?: empty
        val emptyStr = lang.t("goală", "empty")
        val setStr = lang.t("setată", "set")
        val rows = listOf(
            "ETT_PUBLIC_URL" to shown(
                c.publicUrl,
                lang.t(
                    "nesetată: aplicațiile nu pot afla dacă serverul se mută",
                    "unset: apps cannot follow a server address move",
                ),
            ),
            "ETT_FALLBACK_URLS" to if (c.fallbackUrls.isEmpty()) emptyStr else c.fallbackUrls.joinToString(", "),
            "ETT_BEHIND_PROXY" to if (c.behindProxy) lang.t("da", "yes") else lang.t("nu", "no"),
            "ETT_HOST" to c.host,
            "ETT_PORT" to c.port.toString(),
            "ETT_DB_URL" to c.database.url.substringBefore('?'),
            "ETT_DB_USER" to c.database.user,
            "ETT_DB_PASSWORD" to setStr,
            "ETT_ANDROID_URL" to shown(
                c.downloads.android,
                lang.t("goală: pagina publică scrie \"în curând\"", "empty: public page shows \"coming soon\""),
            ),
            "ETT_IOS_URL" to shown(
                c.downloads.ios,
                lang.t("goală: pagina publică scrie \"în curând\"", "empty: public page shows \"coming soon\""),
            ),
            "ETT_FCM_SERVICE_ACCOUNT" to if (c.fcmServiceAccount.isNullOrBlank()) {
                lang.t("goală: fără notificări", "empty: no push notifications")
            } else {
                setStr
            },
            "ETT_APNS_KEY" to (
                c.apns?.let { "${it.keyId}, ${it.teamId}" + if (it.sandbox) " (sandbox)" else "" }
                    ?: lang.t("goală: fără notificări pe iPhone", "empty: no push notifications on iPhones")
                ),
            "ETT_SMTP_HOST" to (
                c.smtp?.let { "${it.host}:${it.port} (${it.tls.name.lowercase()})" }
                    ?: lang.t("goală: fără email resetare parolă", "empty: no password reset email")
                ),
            "ETT_SMTP_FROM" to (c.smtp?.from ?: emptyStr),
            "ETT_SMTP_PASSWORD" to (if (c.smtp?.password.isNullOrBlank()) emptyStr else setStr),
            "ETT_ADMIN_EMAIL" to shown(c.firstAdminEmail, emptyStr),
            "ETT_ADMIN_PASSWORD" to if (c.firstAdminPassword.isNullOrBlank()) {
                emptyStr
            } else {
                lang.t("setată; poate fi ștearsă", "set; can be removed")
            },
        )
        table("settings") {
            thead {
                tr {
                    th { +lang.t("Setare", "Setting") }
                    th { +lang.t("Valoare", "Value") }
                }
            }
            tbody {
                rows.forEach { (name, value) ->
                    tr {
                        td { code { +name } }
                        td { +value }
                    }
                }
            }
        }
        p("ov-foot") {
            +lang.t("Citite la pornire din ", "Read at startup from ")
            +(
                setup.settingsFile?.absolutePath?.let { "$it ${lang.t("și din mediu", "and environment")}" }
                    ?: lang.t("mediu", "environment")
                )
            +lang.t(
                ". Parolele și cheile nu se afișează. Pentru o schimbare, IT-ul rulează din nou instalatorul cu noua " +
                    "valoare, care repornește serverul (docs/deploy.md, \"Day to day\").",
                ". Passwords and keys are hidden. To change a value, IT re-runs the installer with the updated " +
                    "setting, which restarts the server (docs/deploy.md, \"Day to day\").",
            )
        }
    }
}

private fun FlowContent.databaseCard(s: ServerState, lang: AdminLang = AdminLang.RO) {
    card(lang.t("Baza de date", "Database")) {
        facts(
            "PostgreSQL" to s.postgres,
            lang.t("Baza", "Database") to s.database,
            lang.t("Mărime", "Size") to bytes(s.databaseBytes, lang),
            lang.t("Structura", "Schema") to (
                s.schemaVersion?.let { lang.t("versiunea $it", "version $it") }
                    ?: lang.t("necunoscută", "unknown")
                ),
        )
    }
}

private fun FlowContent.pushCard(setup: ServerSetup, lang: AdminLang = AdminLang.RO) {
    card(lang.t("Notificări", "Push notifications")) {
        p {
            +(
                setup.pushProject?.let {
                    lang.t(
                        "Pornite: anunțurile noi ajung pe Android prin proiectul Firebase $it.",
                        "Enabled: new announcements reach Android via Firebase project $it.",
                    )
                } ?: lang.t(
                    "Oprite: lipsește cheia Firebase (ETT_FCM_SERVICE_ACCOUNT). Restul aplicației merge.",
                    "Off: Firebase key is missing (ETT_FCM_SERVICE_ACCOUNT). The rest of the app works normally.",
                )
                )
        }
        p {
            +(
                setup.pushTeam?.let {
                    lang.t(
                        "Pe iPhone: pornite, prin echipa Apple $it.",
                        "On iPhones: enabled, via Apple team $it.",
                    )
                } ?: lang.t(
                    "Pe iPhone: oprite, lipsește cheia Apple (ETT_APNS_KEY).",
                    "On iPhones: off, the Apple key is missing (ETT_APNS_KEY).",
                )
                )
        }
    }
}

private fun FlowContent.machineCard(s: ServerState, lang: AdminLang = AdminLang.RO) {
    val runtime = Runtime.getRuntime()
    card(lang.t("Calculator", "Host machine")) {
        facts(
            lang.t("Rulează", "Running") to when {
                s.inDocker -> lang.t("în Docker", "in Docker")
                s.home != null -> lang.t("fără Docker", "without Docker")
                else -> lang.t("din mediul de dezvoltare", "in development mode")
            },
            lang.t("Sistem", "OS") to
                "${System.getProperty(
                    "os.name",
                )} ${System.getProperty("os.version")}, ${System.getProperty("os.arch")}",
            "Java" to (System.getProperty("java.runtime.version") ?: System.getProperty("java.version")),
            lang.t("Procesoare", "CPUs") to runtime.availableProcessors().toString(),
            lang.t("Memorie folosită", "Memory used") to
                "${bytes(runtime.totalMemory() - runtime.freeMemory(), lang)} ${lang.t("din", "of")} " +
                bytes(runtime.maxMemory(), lang),
            lang.t("Spațiu liber", "Free disk") to if (s.diskFree != null && s.diskTotal != null && s.diskTotal > 0) {
                "${bytes(s.diskFree, lang)} ${lang.t("din", "of")} ${bytes(s.diskTotal, lang)}"
            } else {
                lang.t("necunoscut", "unknown")
            },
        )
        if (s.home != null && !s.inDocker) {
            p("ov-foot") {
                +lang.t("Instalat în ", "Installed at ")
                code { +s.home.absolutePath }
            }
        }
    }
}

private fun FlowContent.backupsCard(s: ServerState, lang: AdminLang = AdminLang.RO) {
    card(lang.t("Copii ale bazei de date", "Database backups")) {
        when {
            s.inDocker -> p {
                +lang.t(
                    "În Docker, copiile făcute la actualizări sunt pe calculatorul gazdă, în folderul ",
                    "In Docker, pre-update backups live on the host machine inside the installation's ",
                )
                code { +"backups" }
                +lang.t(
                    " al instalării, pe care serverul nu îl vede.",
                    " folder, which is outside the container.",
                )
            }
            s.backups.isNullOrEmpty() -> p {
                +lang.t("Nicio copie în ", "No backups in ")
                code { +(s.home?.resolve("backups")?.absolutePath ?: "backups") }
                +lang.t(
                    ". Actualizările fac una înainte de fiecare actualizare.",
                    ". Auto-updates take one before applying each update.",
                )
            }
            else -> ul("ov-list facts") {
                s.backups.take(5).forEach { f ->
                    li {
                        span("what") { +f.name }
                        span("value tnum") { +bytes(f.length(), lang) }
                    }
                }
            }
        }
        p("ov-foot") {
            +lang.t(
                "Copiile de la actualizări nu ajung: IT-ul face și una în fiecare noapte, pe alt calculator " +
                    "(docs/deploy.md, \"Backups\").",
                "Pre-update backups alone are not enough: IT should also run a nightly off-site backup " +
                    "(docs/deploy.md, \"Backups\").",
            )
        }
    }
}

private fun FlowContent.supportCard(lang: AdminLang = AdminLang.RO) {
    card(lang.t("Acces suport", "Support access")) {
        p {
            +lang.t(
                "Multimedia Entertainment Hub LLC, care dezvoltă și întreține aplicația, are un cont de suport " +
                    "integrat (${SupportAccount.EMAIL}), ca să poată ajuta când un server se blochează. Contul este " +
                    "pornit mereu, apare în pagina Administratori și nu poate fi oprit din panou. Tot ce face ajunge " +
                    "în jurnal, ca pentru orice cont.",
                "Multimedia Entertainment Hub LLC, which develops and maintains the app, has a built-in " +
                    "support account (${SupportAccount.EMAIL}) to help when a deployment breaks. It is always " +
                    "enabled, appears on the Administrators page, and cannot be disabled from the dashboard. " +
                    "Every action it takes is recorded in the audit log like any other account.",
            )
        }
        p("ov-foot") {
            +lang.t(
                "Are control deplin asupra serverului, cu o excepție: nu vede datele studenților (nume, email, " +
                    "telefon, pagina Studenți). Detalii în docs/deploy.md.",
                "It has full control over the server with one exception: it cannot read student personal data " +
                    "(names, emails, phone numbers, the Students page). See docs/deploy.md for details.",
            )
        }
    }
}

private fun FlowContent.diagnosticsCard(lang: AdminLang = AdminLang.RO) {
    card(lang.t("Diagnostic", "Diagnostics")) {
        p {
            +lang.t(
                "Un fișier text cu starea serverului, setările (fără parole sau chei) și ultimele linii de jurnal " +
                    "din sesiunea curentă, de atașat la o sesizare.",
                "A plain-text file with server state, configuration (without passwords or keys), and recent log " +
                    "lines from the current session, ready to attach to a support ticket.",
            )
        }
        p("ov-foot") {
            a(href = "/admin/server/diagnostics", classes = "more") {
                +lang.t("Descarcă diagnosticul", "Download diagnostics")
            }
        }
    }
}

private fun diagnosticsText(s: ServerState, setup: ServerSetup, lang: AdminLang = AdminLang.RO): String {
    val c = setup.config
    val emptyWord = lang.t("(goală)", "(empty)")
    val unsetWord = lang.t("(nesetată)", "(unset)")
    val setWord = lang.t("(setată)", "(set)")
    fun shown(value: String?, empty: String) = value?.takeIf { it.isNotBlank() } ?: empty
    val settings = if (c == null) {
        listOf(
            lang.t(
                "(serverul rulează din mediul de dezvoltare, setările nu sunt cunoscute)",
                "(server is running in development mode, settings are not available)",
            ),
        )
    } else {
        listOf(
            "ETT_PUBLIC_URL = ${shown(c.publicUrl, unsetWord)}",
            "ETT_FALLBACK_URLS = ${if (c.fallbackUrls.isEmpty()) emptyWord else c.fallbackUrls.joinToString(", ")}",
            "ETT_BEHIND_PROXY = ${if (c.behindProxy) lang.t("da", "yes") else lang.t("nu", "no")}",
            "ETT_HOST = ${c.host}",
            "ETT_PORT = ${c.port}",
            "ETT_DB_URL = ${c.database.url.substringBefore('?')}",
            "ETT_DB_USER = ${c.database.user}",
            "ETT_DB_PASSWORD = ${if (c.database.password.isBlank()) emptyWord else setWord}",
            "ETT_ANDROID_URL = ${shown(c.downloads.android, emptyWord)}",
            "ETT_IOS_URL = ${shown(c.downloads.ios, emptyWord)}",
            "ETT_FCM_SERVICE_ACCOUNT = ${if (c.fcmServiceAccount.isNullOrBlank()) emptyWord else setWord}",
            "ETT_APNS_KEY = ${if (c.apns == null) emptyWord else setWord}",
            "ETT_ADMIN_EMAIL = ${shown(c.firstAdminEmail, emptyWord)}",
            "ETT_ADMIN_PASSWORD = ${if (c.firstAdminPassword.isNullOrBlank()) emptyWord else setWord}",
        )
    }
    val runtime = Runtime.getRuntime()
    val unknown = lang.t("necunoscut", "unknown")
    return buildString {
        appendLine(lang.t("eTimetable diagnostic", "eTimetable diagnostics"))
        appendLine("${lang.t("Generat", "Generated")}: ${Instant.fromEpochMilliseconds(System.currentTimeMillis())}")
        appendLine("${lang.t("Versiune", "Version")}: ${s.version}")
        appendLine("${lang.t("Pornit", "Started")}: ${s.startedAt}")
        appendLine("${lang.t("Id server", "Server ID")}: ${s.serverId ?: unknown}")
        appendLine(
            "${lang.t("Versiune API", "API version")}: $API_VERSION; " +
                "${lang.t("aplicația cerută", "minimum app")}: $MIN_APP_VERSION",
        )
        appendLine(
            "PostgreSQL: ${s.postgres}; ${lang.t("baza", "database")}: ${s.database}; " +
                "${lang.t("mărime", "size")}: ${bytes(s.databaseBytes, lang)}; " +
                "${lang.t("structura", "schema")}: ${s.schemaVersion ?: lang.t("necunoscută", "unknown")}",
        )
        appendLine(
            "${lang.t("Notificări", "Notifications")}: " +
                (
                    setup.pushProject?.let { lang.t("pornite ($it)", "enabled ($it)") }
                        ?: lang.t("oprite", "off")
                    ) +
                "; iPhone: " +
                (
                    setup.pushTeam?.let { lang.t("pornite ($it)", "enabled ($it)") }
                        ?: lang.t("oprite", "off")
                    ),
        )
        appendLine(
            "${lang.t("Calculator", "Host")}: ${if (s.inDocker) "Docker" else lang.t("fără Docker", "no Docker")}, " +
                "${System.getProperty(
                    "os.name",
                )} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, " +
                "Java ${System.getProperty("java.runtime.version")}, " +
                "${runtime.availableProcessors()} ${lang.t("procesoare", "CPUs")}",
        )
        appendLine(
            "${lang.t("Memorie", "Memory")}: ${bytes(runtime.totalMemory() - runtime.freeMemory(), lang)} " +
                "${lang.t("din", "of")} ${bytes(runtime.maxMemory(), lang)}",
        )
        if (s.diskFree != null && s.diskTotal != null) {
            appendLine(
                "${lang.t("Spațiu", "Disk")}: ${bytes(s.diskFree, lang)} ${lang.t("liber din", "free of")} " +
                    bytes(s.diskTotal, lang),
            )
        }
        if (s.failedVersions.isNotEmpty()) {
            appendLine("${lang.t("Actualizări eșuate", "Failed updates")}: ${s.failedVersions.joinToString()}")
        }
        appendLine()
        appendLine(lang.t("Setări (fără parole sau chei):", "Settings (passwords and keys omitted):"))
        settings.forEach { appendLine("  $it") }
        appendLine()
        appendLine(lang.t("Ultimele actualizări:", "Recent updates:"))
        if (s.updates.isEmpty()) {
            appendLine("  ${lang.t("(niciuna)", "(none)")}")
        } else {
            s.updates.forEach {
                appendLine("  ${it.at}  ${it.summary}")
            }
        }
        appendLine()
        appendLine(lang.t("Jurnal (din sesiunea curentă):", "Log (current session):"))
        val log = LogBuffer.recent()
        if (log.isEmpty()) appendLine("  (${lang.t("gol", "empty")})") else log.forEach { appendLine("  $it") }
    }
}

/** 12,4 MB in Romanian, 12.4 MB in English. */
internal fun bytes(n: Long, lang: AdminLang = AdminLang.RO): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = n.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val locale = if (lang.isEn) Locale.ROOT else Locale.forLanguageTag("ro")
    return if (unit == 0) "$n B" else String.format(locale, "%.1f %s", value, units[unit])
}
