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
        val state = serverState(services)
        val setup = services.setup
        call.respondHtml {
            adminPage(
                "Server",
                admin,
                Section.SERVER,
                context = { +"Starea serverului și setările lui. Setările se schimbă din instalator, nu de aici." },
            ) {
                div("overview") {
                    div("ov-main") {
                        versionCard(state)
                        updatesCard(state)
                        settingsCard(setup)
                    }
                    div("ov-side") {
                        databaseCard(state)
                        pushCard(setup)
                        machineCard(state)
                        backupsCard(state)
                        supportCard()
                        diagnosticsCard()
                    }
                }
            }
        }
    }
    // A plain-text snapshot for support and IT: state, settings without secrets, recent log.
    page("/server/diagnostics", services, Access.SERVER) { _ ->
        val text = diagnosticsText(serverState(services), services.setup)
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

private fun FlowContent.versionCard(s: ServerState) {
    card("Versiune") {
        facts(
            "Rulează" to s.version,
            "Pornit" to shortTime(s.startedAt),
            "Id-ul serverului" to (s.serverId ?: "necunoscut"),
            "Versiunea API" to API_VERSION.toString(),
            "Aplicația cerută" to if (MIN_APP_VERSION == "0.0.0") "orice versiune" else "$MIN_APP_VERSION sau mai nouă",
        )
        p("ov-foot") {
            +"Pentru monitorizare: "
            a(href = "/api/v1/health") { code { +"/api/v1/health" } }
            +" răspunde 200 cât timp serverul și baza de date merg."
        }
    }
}

private fun FlowContent.updatesCard(s: ServerState) {
    card("Actualizări", more = { a(href = "/admin/audit?category=system", classes = "more") { +"Tot jurnalul" } }) {
        if (s.failedVersions.isNotEmpty()) {
            notice(
                "Nu au pornit: ${s.failedVersions.joinToString()}. Serverul a rămas pe versiunea veche și nu le " +
                    "mai încearcă singur; detaliile sunt în jurnalul actualizărilor, pe calculator.",
                error = true,
            )
        }
        if (s.updates.isEmpty()) {
            emptyState("Nicio actualizare încă", "Aici apar versiunile cu care a pornit serverul.")
        } else {
            ul("ov-list audit") {
                s.updates.forEach { e ->
                    li {
                        span("when tnum") { +shortTime(e.at) }
                        span("text") { +e.summary }
                    }
                }
            }
        }
        p("ov-foot") {
            +"Serverul se actualizează singur, în cel mult o oră de la o versiune nouă publicată de "
            +"Multimedia Entertainment Hub LLC, dacă actualizările automate sunt pornite la instalare. "
            +"Fiecare actualizare face întâi o copie a bazei de date."
        }
    }
}

private fun FlowContent.settingsCard(setup: ServerSetup) {
    val c = setup.config
    card("Setări") {
        if (c == null) {
            emptyState("Setările nu sunt cunoscute", "Serverul rulează din mediul de dezvoltare.")
            return@card
        }
        fun shown(value: String?, empty: String) = value?.takeIf { it.isNotBlank() } ?: empty
        val rows = listOf(
            "ETT_PUBLIC_URL" to shown(c.publicUrl, "nesetată: aplicațiile nu pot afla dacă serverul se mută"),
            "ETT_BEHIND_PROXY" to if (c.behindProxy) "da" else "nu",
            "ETT_HOST" to c.host,
            "ETT_PORT" to c.port.toString(),
            "ETT_DB_URL" to c.database.url.substringBefore('?'),
            "ETT_DB_USER" to c.database.user,
            "ETT_DB_PASSWORD" to "setată",
            "ETT_ANDROID_URL" to shown(c.downloads.android, "goală: pagina publică scrie \"în curând\""),
            "ETT_IOS_URL" to shown(c.downloads.ios, "goală: pagina publică scrie \"în curând\""),
            "ETT_FCM_SERVICE_ACCOUNT" to
                if (c.fcmServiceAccount.isNullOrBlank()) "goală: fără notificări" else "setată",
            "ETT_ADMIN_EMAIL" to shown(c.firstAdminEmail, "goală"),
            "ETT_ADMIN_PASSWORD" to if (c.firstAdminPassword.isNullOrBlank()) "goală" else "setată; poate fi ștearsă",
        )
        table("settings") {
            thead {
                tr {
                    th { +"Setare" }
                    th { +"Valoare" }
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
            +"Citite la pornire din "
            +(setup.settingsFile?.absolutePath?.let { "$it și din mediu" } ?: "mediu")
            +". Parolele și cheile nu se afișează. Pentru o schimbare, IT-ul rulează din nou instalatorul cu noua "
            +"valoare, care repornește serverul (docs/deploy.md, \"Day to day\")."
        }
    }
}

private fun FlowContent.databaseCard(s: ServerState) {
    card("Baza de date") {
        facts(
            "PostgreSQL" to s.postgres,
            "Baza" to s.database,
            "Mărime" to bytes(s.databaseBytes),
            "Structura" to (s.schemaVersion?.let { "versiunea $it" } ?: "necunoscută"),
        )
    }
}

private fun FlowContent.pushCard(setup: ServerSetup) {
    card("Notificări") {
        p {
            +(
                setup.pushProject?.let { "Pornite: anunțurile noi ajung pe Android prin proiectul Firebase $it." }
                    ?: "Oprite: lipsește cheia Firebase (ETT_FCM_SERVICE_ACCOUNT). Restul aplicației merge."
                )
        }
    }
}

private fun FlowContent.machineCard(s: ServerState) {
    val runtime = Runtime.getRuntime()
    card("Calculator") {
        facts(
            "Rulează" to when {
                s.inDocker -> "în Docker"
                s.home != null -> "fără Docker"
                else -> "din mediul de dezvoltare"
            },
            "Sistem" to
                "${System.getProperty(
                    "os.name",
                )} ${System.getProperty("os.version")}, ${System.getProperty("os.arch")}",
            "Java" to (System.getProperty("java.runtime.version") ?: System.getProperty("java.version")),
            "Procesoare" to runtime.availableProcessors().toString(),
            "Memorie folosită" to
                "${bytes(runtime.totalMemory() - runtime.freeMemory())} din ${bytes(runtime.maxMemory())}",
            "Spațiu liber" to if (s.diskFree != null && s.diskTotal != null && s.diskTotal > 0) {
                "${bytes(s.diskFree)} din ${bytes(s.diskTotal)}"
            } else {
                "necunoscut"
            },
        )
        if (s.home != null && !s.inDocker) {
            p("ov-foot") {
                +"Instalat în "
                code { +s.home.absolutePath }
            }
        }
    }
}

private fun FlowContent.backupsCard(s: ServerState) {
    card("Copii ale bazei de date") {
        when {
            s.inDocker -> p {
                +"În Docker, copiile făcute la actualizări sunt pe calculatorul gazdă, în folderul "
                code { +"backups" }
                +" al instalării, pe care serverul nu îl vede."
            }
            s.backups.isNullOrEmpty() -> p {
                +"Nicio copie în "
                code { +(s.home?.resolve("backups")?.absolutePath ?: "backups") }
                +". Actualizările fac una înainte de fiecare actualizare."
            }
            else -> ul("ov-list facts") {
                s.backups.take(5).forEach { f ->
                    li {
                        span("what") { +f.name }
                        span("value tnum") { +bytes(f.length()) }
                    }
                }
            }
        }
        p("ov-foot") {
            +"Copiile de la actualizări nu ajung: IT-ul face și una în fiecare noapte, pe alt calculator "
            +"(docs/deploy.md, \"Backups\")."
        }
    }
}

private fun FlowContent.supportCard() {
    card("Acces suport") {
        p {
            +"Multimedia Entertainment Hub LLC, care dezvoltă și întreține aplicația, are un cont de suport "
            +"integrat (${SupportAccount.EMAIL}), ca să poată ajuta când un server se blochează. Contul este "
            +"pornit mereu, apare în pagina Administratori și nu poate fi oprit din panou. Tot ce face ajunge "
            +"în jurnal, ca pentru orice cont."
        }
        p("ov-foot") {
            +"Are control deplin asupra serverului, cu o excepție: nu vede datele studenților (nume, email, "
            +"telefon, pagina Studenți). Detalii în docs/deploy.md."
        }
    }
}

private fun FlowContent.diagnosticsCard() {
    card("Diagnostic") {
        p {
            +"Un fișier text cu starea serverului, setările (fără parole sau chei) și ultimele linii de jurnal "
            +"din sesiunea curentă, de atașat la o sesizare."
        }
        p("ov-foot") {
            a(href = "/admin/server/diagnostics", classes = "more") { +"Descarcă diagnosticul" }
        }
    }
}

private fun diagnosticsText(s: ServerState, setup: ServerSetup): String {
    val c = setup.config
    fun shown(value: String?, empty: String) = value?.takeIf { it.isNotBlank() } ?: empty
    val settings = if (c == null) {
        listOf("(serverul rulează din mediul de dezvoltare, setările nu sunt cunoscute)")
    } else {
        listOf(
            "ETT_PUBLIC_URL = ${shown(c.publicUrl, "(nesetată)")}",
            "ETT_BEHIND_PROXY = ${if (c.behindProxy) "da" else "nu"}",
            "ETT_HOST = ${c.host}",
            "ETT_PORT = ${c.port}",
            "ETT_DB_URL = ${c.database.url.substringBefore('?')}",
            "ETT_DB_USER = ${c.database.user}",
            "ETT_DB_PASSWORD = ${if (c.database.password.isBlank()) "(goală)" else "(setată)"}",
            "ETT_ANDROID_URL = ${shown(c.downloads.android, "(goală)")}",
            "ETT_IOS_URL = ${shown(c.downloads.ios, "(goală)")}",
            "ETT_FCM_SERVICE_ACCOUNT = ${if (c.fcmServiceAccount.isNullOrBlank()) "(goală)" else "(setată)"}",
            "ETT_ADMIN_EMAIL = ${shown(c.firstAdminEmail, "(goală)")}",
            "ETT_ADMIN_PASSWORD = ${if (c.firstAdminPassword.isNullOrBlank()) "(goală)" else "(setată)"}",
        )
    }
    val runtime = Runtime.getRuntime()
    return buildString {
        appendLine("eTimetable diagnostic")
        appendLine("Generat: ${Instant.fromEpochMilliseconds(System.currentTimeMillis())}")
        appendLine("Versiune: ${s.version}")
        appendLine("Pornit: ${s.startedAt}")
        appendLine("Id server: ${s.serverId ?: "necunoscut"}")
        appendLine("Versiune API: $API_VERSION; aplicația cerută: $MIN_APP_VERSION")
        appendLine(
            "PostgreSQL: ${s.postgres}; baza: ${s.database}; mărime: ${bytes(s.databaseBytes)}; " +
                "structura: ${s.schemaVersion ?: "necunoscută"}",
        )
        appendLine("Notificări: ${setup.pushProject?.let { "pornite ($it)" } ?: "oprite"}")
        appendLine(
            "Calculator: ${if (s.inDocker) "Docker" else "fără Docker"}, " +
                "${System.getProperty(
                    "os.name",
                )} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, " +
                "Java ${System.getProperty("java.runtime.version")}, ${runtime.availableProcessors()} procesoare",
        )
        appendLine("Memorie: ${bytes(runtime.totalMemory() - runtime.freeMemory())} din ${bytes(runtime.maxMemory())}")
        if (s.diskFree != null && s.diskTotal != null) {
            appendLine("Spațiu: ${bytes(s.diskFree)} liber din ${bytes(s.diskTotal)}")
        }
        if (s.failedVersions.isNotEmpty()) appendLine("Actualizări eșuate: ${s.failedVersions.joinToString()}")
        appendLine()
        appendLine("Setări (fără parole sau chei):")
        settings.forEach { appendLine("  $it") }
        appendLine()
        appendLine("Ultimele actualizări:")
        if (s.updates.isEmpty()) {
            appendLine("  (niciuna)")
        } else {
            s.updates.forEach {
                appendLine("  ${it.at}  ${it.summary}")
            }
        }
        appendLine()
        appendLine("Jurnal (din sesiunea curentă):")
        val log = LogBuffer.recent()
        if (log.isEmpty()) appendLine("  (gol)") else log.forEach { appendLine("  $it") }
    }
}

/** 12,4 MB, as Romanian writes it. */
internal fun bytes(n: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = n.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (unit == 0) "$n B" else String.format(Locale.forLanguageTag("ro"), "%.1f %s", value, units[unit])
}
