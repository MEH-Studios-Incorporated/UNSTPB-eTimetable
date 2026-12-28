// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.auth.HttpAuthHeader
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.AuthenticationFailedCause
import io.ktor.server.auth.bearer
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.auth.principal
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.calllogging.processingTimeMillis
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import kotlinx.coroutines.runBlocking
import net.mehstudios.etimetable.api.ApiError
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.ErrorCodes
import net.mehstudios.etimetable.api.PushPlatform
import net.mehstudios.etimetable.server.accounts.Accounts
import net.mehstudios.etimetable.server.accounts.Passwords
import net.mehstudios.etimetable.server.admin.AdminAccounts
import net.mehstudios.etimetable.server.admin.AdminCookie
import net.mehstudios.etimetable.server.admin.ApiTokens
import net.mehstudios.etimetable.server.admin.AuditCategory
import net.mehstudios.etimetable.server.admin.AuditLog
import net.mehstudios.etimetable.server.admin.ComposeDrafts
import net.mehstudios.etimetable.server.admin.ImportDrafts
import net.mehstudios.etimetable.server.admin.MachineReset
import net.mehstudios.etimetable.server.admin.SupportAccount
import net.mehstudios.etimetable.server.admin.adminRoutes
import net.mehstudios.etimetable.server.admin.respondAdminError
import net.mehstudios.etimetable.server.agent.AGENT_AUTH
import net.mehstudios.etimetable.server.agent.AGENT_RATE_LIMIT
import net.mehstudios.etimetable.server.agent.TokenPrincipal
import net.mehstudios.etimetable.server.agent.agentRoutes
import net.mehstudios.etimetable.server.agent.respondTokenMissing
import net.mehstudios.etimetable.server.announcements.AnnouncementRepository
import net.mehstudios.etimetable.server.dataset.DatasetRepository
import net.mehstudios.etimetable.server.dataset.StaleTimetable
import net.mehstudios.etimetable.server.db.createDataSource
import net.mehstudios.etimetable.server.db.migrate
import net.mehstudios.etimetable.server.events.EventRepository
import net.mehstudios.etimetable.server.interactions.InteractionRepository
import net.mehstudios.etimetable.server.mail.MailSender
import net.mehstudios.etimetable.server.mail.SmtpMailSender
import net.mehstudios.etimetable.server.push.ClockCheck
import net.mehstudios.etimetable.server.push.FcmSender
import net.mehstudios.etimetable.server.push.GOOGLE_TOKEN_URL
import net.mehstudios.etimetable.server.push.HttpDateClock
import net.mehstudios.etimetable.server.push.InvalidServiceAccountKey
import net.mehstudios.etimetable.server.push.PushNotifier
import net.mehstudios.etimetable.server.push.PushSender
import net.mehstudios.etimetable.server.push.PushTokens
import net.mehstudios.etimetable.server.push.ServiceAccountKey
import net.mehstudios.etimetable.server.reports.TimetableReports
import net.mehstudios.etimetable.server.site.deleteAccountRoutes
import net.mehstudios.etimetable.server.site.siteRoutes
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import java.io.File
import javax.sql.DataSource
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

fun main(args: Array<String>) {
    // The maintainer turns the support password into the Argon2id verifier for
    // SupportAccount.PASSWORD_HASH with this: the password comes on stdin, never the command line.
    if (args.size == 1 && args[0] == "--hash-password") {
        val password = System.`in`.bufferedReader().readLine()?.trim().orEmpty()
        if (password.isEmpty()) {
            System.err.println(
                "--hash-password: read the password on stdin, for example: echo -n 'secret' | bin/server --hash-password",
            )
            exitProcess(1)
        }
        println(Passwords.hash(password))
        exitProcess(0)
    }
    // bin/update.sh and update.ps1 write a failed update to the audit log this way, run by the
    // version that stayed: --update-failed VERSION STAYED build|start
    if (args.size == 4 && args[0] == "--update-failed") {
        val db = createDataSource(ServerConfig.load().first.database)
        val note = updateFailedNote(args[1], args[2], args[3])
        runBlocking { AuditLog(db).record(null, "eTimetable", AuditCategory.SYSTEM, note) }
        // the connection pool's threads would keep the process alive
        exitProcess(0)
    }
    // IT's way back into the dashboard, on the server's machine: --reset-admin EMAIL
    if (args.size == 2 && args[0] == "--reset-admin") {
        val db = createDataSource(ServerConfig.load().first.database)
        migrate(db)
        val reset = runBlocking { resetAdmin(AdminAccounts(db), AuditLog(db), args[1]) }
        println(
            "${reset.email}: " +
                (if (reset.created) "new administrator account" else "administrator again, two-step sign-in off") +
                ", signed out everywhere.\nTemporary password, shown only now: ${reset.password}\n" +
                "Sign in at /admin with it; the dashboard then asks for a new one.",
        )
        exitProcess(0)
    }
    val (config, source) = ServerConfig.load()
    LoggerFactory.getLogger("eTimetable").info("eTimetable {}, settings from {}", ServerConfig.version, source)
    val db = createDataSource(config.database)
    migrate(db)
    val senders = pushSenders(config.fcmServiceAccount)
    val setup = ServerSetup(
        config = config,
        settingsFile = SettingsFile.locate(System.getenv()),
        pushProject = (senders[PushPlatform.ANDROID] as? FcmSender)?.projectId,
    )
    val mail = config.smtp?.let(::SmtpMailSender)
    if (mail == null) {
        LoggerFactory.getLogger("eTimetable").info("Student password reset email is off: ETT_SMTP_HOST is not set")
    }
    val services = Services(db, senders, googleClockCheck(), setup, mail)
    if (runBlocking { services.admins.bootstrap(config.firstAdminEmail, config.firstAdminPassword) }) {
        LoggerFactory.getLogger("eTimetable").info("Created the first admin account, {}", config.firstAdminEmail)
    }
    // The built-in Multimedia Entertainment Hub LLC support account (AGENTS.md, section 1)
    if (runBlocking { services.admins.ensureSupportAccount() }) {
        LoggerFactory.getLogger("eTimetable").info("Created the support account, {}", SupportAccount.EMAIL)
    }
    recordVersion(services, ServerConfig.version)
    val secureCookies = config.publicUrl?.startsWith("https://") == true
    if (config.publicUrl == null) {
        LoggerFactory.getLogger(
            "eTimetable",
        ).warn("ETT_PUBLIC_URL is not set: the apps cannot be told if this server moves")
    }
    embeddedServer(Netty, port = config.port, host = config.host) {
        module(services, secureCookies, config.downloads, config.publicUrl, config.behindProxy, config.fallbackUrls)
    }.start(wait = true)
}

/** [AdminAccounts.resetFromMachine], written to the audit log as the server's own entry. */
internal suspend fun resetAdmin(admins: AdminAccounts, audit: AuditLog, email: String): MachineReset {
    val reset = admins.resetFromMachine(email)
    val summary = if (reset.created) {
        "Contul de administrator ${reset.email} a fost creat de pe calculatorul serverului (--reset-admin)"
    } else {
        "Contul ${reset.email} a primit din nou acces de administrator de pe calculatorul serverului " +
            "(--reset-admin): parolă temporară nouă, fără autentificare în doi pași"
    }
    audit.record(null, "eTimetable", AuditCategory.SYSTEM, summary)
    return reset
}
internal fun updateFailedNote(version: String, stayed: String, stage: String): String {
    val what = if (stage == "build") "nu s-a putut construi" else "nu a pornit"
    return "Actualizarea la versiunea $version $what; serverul a rămas la versiunea $stayed"
}

/** Writes an update or a rollback to the audit log, where the dashboard shows it. */
internal fun recordVersion(services: Services, version: String) {
    if (version == "dev") return
    val change = runBlocking { services.identity.started(version) } ?: return
    LoggerFactory.getLogger("eTimetable").info("Version change: {}", change)
    runBlocking { services.audit.record(null, "eTimetable", AuditCategory.SYSTEM, "Serverul ${change.summary}") }
}

/**
 * The push gateways this deployment has credentials for; none turns push off.
 * [fcmServiceAccount] is the value of ETT_FCM_SERVICE_ACCOUNT.
 */
internal fun pushSenders(fcmServiceAccount: String?): Map<PushPlatform, PushSender> {
    val log = LoggerFactory.getLogger("eTimetable")
    val fcm = fcmServiceAccount?.takeIf { it.isNotBlank() }
    if (fcm == null) {
        log.info("Push notifications are off: ETT_FCM_SERVICE_ACCOUNT is not set")
        return emptyMap()
    }
    // a key that is not JSON, or whose private key is not an RSA key, fails here and not at
    // the first announcement; the message names the problem and quotes nothing of the key
    val sender = try {
        FcmSender(ServiceAccountKey.parse(fcm))
    } catch (e: InvalidServiceAccountKey) {
        error("ETT_FCM_SERVICE_ACCOUNT is not a Firebase service account key: ${e.message}")
    }
    log.info("Push notifications go to Android phones through Firebase project {}", sender.projectId)
    return mapOf(PushPlatform.ANDROID to sender)
}

private val PUSH_TOKEN_PATH = Regex("(/me/push-tokens/)[^/?]+")

/** [path] as the request log shows it: a phone's push token stays out of the logs. */
internal fun loggedPath(path: String): String = PUSH_TOKEN_PATH.replace(path, "$1<token>")

/** Compares this server's clock with Google's, which push needs to match. */
internal fun googleClockCheck() = ClockCheck(HttpDateClock(GOOGLE_TOKEN_URL))

/** [clockCheck] lets publishing report a wrong clock; null skips the check, as in tests. */
/** How this server was started, for the dashboard's Server page. */
data class ServerSetup(
    val config: ServerConfig? = null,
    val settingsFile: File? = null,
    /** The Firebase project push goes through, or null when push is off. */
    val pushProject: String? = null,
    /** The install folder; null when run from Gradle or an IDE. */
    val home: File? = SettingsFile.installHome(),
    val inDocker: Boolean = File("/.dockerenv").exists(),
)

class Services(
    val db: DataSource,
    pushSenders: Map<PushPlatform, PushSender> = emptyMap(),
    clockCheck: ClockCheck? = null,
    val setup: ServerSetup = ServerSetup(),
    val mail: MailSender? = null,
) {
    val datasets = DatasetRepository(db)
    val announcements = AnnouncementRepository(db)
    val events = EventRepository(db)
    val accounts = Accounts(db)
    val admins = AdminAccounts(db)
    val audit = AuditLog(db)
    val importDrafts = ImportDrafts(db)
    val composeDrafts = ComposeDrafts(db)
    val apiTokens = ApiTokens(db)
    val reports = TimetableReports(db)
    val interactions = InteractionRepository(db)
    val pushTokens = PushTokens(db)
    val identity = ServerIdentity(db)
    val push = PushNotifier(pushTokens, pushSenders, clockCheck)
}

fun Application.module(
    services: Services,
    secureCookies: Boolean = false,
    downloads: Downloads = Downloads(),
    publicUrl: String? = null,
    behindProxy: Boolean = false,
    fallbackUrls: List<String> = emptyList(),
) {
    // Only behind a proxy: the client's address is then the last one the proxy added to
    // X-Forwarded-For. Without a proxy those headers come from the client and mean nothing.
    if (behindProxy) install(XForwardedHeaders) { useLastProxy() }
    intercept(ApplicationCallPipeline.Setup) {
        val call = context
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header("X-Frame-Options", "DENY")
        call.response.header("Referrer-Policy", "same-origin")
        // Back after signing out must not bring the page from the browser's cache
        val path = call.request.path()
        if (path.startsWith("/admin") && !path.startsWith("/admin/static/")) {
            call.response.header(HttpHeaders.CacheControl, "no-store")
        }
    }
    install(ContentNegotiation) { json(AppJson) }
    install(Compression) { gzip() }
    install(CallLogging) {
        level = Level.INFO
        filter { it.request.path().startsWith("/api") }
        format { call ->
            val status = call.response.status()?.toString() ?: "Unhandled"
            "$status: ${call.request.httpMethod.value} - ${loggedPath(call.request.path())} " +
                "in ${call.processingTimeMillis()}ms"
        }
    }
    install(StatusPages) {
        exception<ApiProblem> { call, e -> call.respond(e.status, e.error) }
        exception<BadRequestException> { call, e ->
            if (call.request.path().startsWith(
                    "/admin",
                )
            ) {
                return@exception call.respondAdminError(HttpStatusCode.BadRequest)
            }
            call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.BAD_REQUEST, e.message.orEmpty()))
        }
        exception<StaleTimetable> { call, _ -> call.respondAdminError(HttpStatusCode.Conflict) }
        exception<Throwable> { call, e ->
            call.application.environment.log.error("Unhandled error on ${call.request.path()}", e)
            if (call.request.path().startsWith("/admin")) {
                return@exception call.respondAdminError(HttpStatusCode.InternalServerError)
            }
            call.respond(HttpStatusCode.InternalServerError, ApiError(ErrorCodes.INTERNAL))
        }
        // the dashboard answers people, not apps: a page instead of an empty body
        status(HttpStatusCode.NotFound, HttpStatusCode.Forbidden, HttpStatusCode.MethodNotAllowed) { call, status ->
            if (call.request.path().startsWith("/admin")) call.respondAdminError(status)
        }
        // no handler for 401 here: Ktor repeats Content-Encoding on a compressed page whose handler
        // does not answer, and browsers then show an error instead of "wrong password"
    }
    install(RateLimit) {
        // Per client address; behind a reverse proxy that needs ETT_BEHIND_PROXY (docs/deploy.md),
        // or every request has the proxy's address and all students share one limit.
        register(AUTH_RATE_LIMIT) {
            rateLimiter(limit = 10, refillPeriod = 1.minutes)
            // without a key Ktor keeps one bucket for the whole server
            requestKey { call -> call.request.origin.remoteAddress }
        }
        // per student: the app sends its token only when Firebase changes it
        register(PUSH_TOKEN_RATE_LIMIT) {
            rateLimiter(limit = 10, refillPeriod = 1.hours)
            requestKey { call -> call.principal<StudentPrincipal>()?.studentId ?: "" }
        }
        // per API token; inside authenticate(AGENT_AUTH), so only real tokens get a bucket
        register(AGENT_RATE_LIMIT) {
            rateLimiter(limit = 60, refillPeriod = 1.minutes)
            requestKey { call -> call.principal<TokenPrincipal>()?.token?.id ?: "" }
        }
        register(INTERACTION_RATE_LIMIT) {
            rateLimiter(limit = 60, refillPeriod = 1.minutes)
            requestKey { call -> call.principal<StudentPrincipal>()?.studentId ?: "" }
        }
    }
    install(Authentication) {
        bearer(STUDENT_AUTH) {
            authenticate { credential -> services.accounts.studentFor(credential.token)?.let(::StudentPrincipal) }
        }
        // not bearer(): its 401 has no body, and an agent gets told where a token comes from
        provider(AGENT_AUTH) {
            authenticate { context ->
                val header = context.call.request.parseAuthorizationHeader() as? HttpAuthHeader.Single
                val secret = header?.takeIf { it.authScheme.equals("Bearer", ignoreCase = true) }?.blob
                val token = secret?.let { services.apiTokens.authenticate(it) }
                if (token != null) {
                    context.principal(TokenPrincipal(token))
                } else {
                    val cause = if (secret == null) {
                        AuthenticationFailedCause.NoCredentials
                    } else {
                        AuthenticationFailedCause.InvalidCredentials
                    }
                    context.challenge(AGENT_AUTH, cause) { challenge, call ->
                        call.respondTokenMissing()
                        challenge.complete()
                    }
                }
            }
        }
    }
    install(Sessions) {
        cookie<AdminCookie>("ett_admin") {
            cookie.path = "/admin"
            cookie.httpOnly = true
            cookie.secure = secureCookies
            cookie.maxAgeInSeconds = 12 * 60 * 60
            cookie.extensions["SameSite"] = "Lax"
        }
    }
    monitor.subscribe(ApplicationStopped) { services.push.close() }
    routing {
        siteRoutes(services, downloads)
        deleteAccountRoutes(services)
        apiRoutes(services, publicUrl, fallbackUrls)
        agentRoutes(services, publicUrl)
        adminRoutes(services)
    }
}
