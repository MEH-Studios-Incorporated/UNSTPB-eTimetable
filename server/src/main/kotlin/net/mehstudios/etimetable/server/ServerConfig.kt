// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import net.mehstudios.etimetable.server.push.ApnsKey

/**
 * Settings read from the environment and, without Docker, from the settings file
 * (`SettingsFile`); `deploy/.env.example` lists them all.
 */
data class ServerConfig(
    val port: Int,
    val database: DatabaseConfig,
    /** The address to listen on: every interface, or 127.0.0.1 when only a proxy on this machine may connect. */
    val host: String = "0.0.0.0",
    /**
     * Address the server is reached at, as the apps should use it: scheme, name or IP address and
     * port, no path. An https:// one makes the dashboard cookie Secure, and the apps follow it when
     * it changes (`/api/v1/health`).
     */
    val publicUrl: String? = null,
    /** Secondary addresses for the same server, sent in `/api/v1/health` for failover. */
    val fallbackUrls: List<String> = emptyList(),
    /** A reverse proxy forwards the requests: trust its X-Forwarded-* headers for the client's address. */
    val behindProxy: Boolean = false,
    /** First admin account, created only while there is none. */
    val firstAdminEmail: String? = null,
    val firstAdminPassword: String? = null,
    val downloads: Downloads = Downloads(),
    /** A Firebase service account key file's JSON; without it no push is sent. */
    val fcmServiceAccount: String? = null,
    /** An APNs key for iPhones; without it they get no push. */
    val apns: ApnsKey? = null,
    /** Optional SMTP settings for student password resets; null disables email sending. */
    val smtp: SmtpConfig? = null,
) {
    companion object {
        /** From the jar manifest, so it is the release tag; "dev" when run from the IDE. */
        val version: String = ServerConfig::class.java.`package`?.implementationVersion ?: "dev"

        /**
         * The settings this server starts with: the settings file if there is one, then
         * the environment over it. [source] says where they came from, for the log.
         */
        fun load(env: Map<String, String> = System.getenv()): Pair<ServerConfig, String> {
            val file = SettingsFile.locate(env)
            val settings = if (file == null) env else SettingsFile.read(file) + env
            val source = file?.let { "the settings file ${it.absolutePath} and the environment" } ?: "the environment"
            return fromEnvironment(settings) to source
        }

        fun fromEnvironment(env: Map<String, String> = System.getenv()): ServerConfig {
            fun required(name: String) = env[name]?.takeIf { it.isNotBlank() }
                ?: error("$name is not set; see deploy/.env.example, or conf/etimetable.env.example without Docker")
            return ServerConfig(
                port = env["ETT_PORT"]?.toIntOrNull() ?: 8080,
                host = env["ETT_HOST"]?.takeIf { it.isNotBlank() } ?: "0.0.0.0",
                database = DatabaseConfig(
                    url = required("ETT_DB_URL"),
                    user = required("ETT_DB_USER"),
                    password = required("ETT_DB_PASSWORD"),
                ),
                publicUrl = env["ETT_PUBLIC_URL"]?.takeIf { it.isNotBlank() }?.let(::publicAddress),
                fallbackUrls = parseAddressList(env["ETT_FALLBACK_URLS"]),
                behindProxy = when (val v = env["ETT_BEHIND_PROXY"]?.trim()?.lowercase()) {
                    null, "", "false", "no", "0" -> false
                    "true", "yes", "1" -> true
                    else -> error("ETT_BEHIND_PROXY must be true or false, not \"$v\"")
                },
                firstAdminEmail = env["ETT_ADMIN_EMAIL"],
                firstAdminPassword = env["ETT_ADMIN_PASSWORD"],
                downloads = Downloads(
                    android = env["ETT_ANDROID_URL"]?.takeIf { it.isNotBlank() },
                    ios = env["ETT_IOS_URL"]?.takeIf { it.isNotBlank() },
                ),
                fcmServiceAccount = env["ETT_FCM_SERVICE_ACCOUNT"]?.takeIf { it.isNotBlank() },
                apns = ApnsKey.fromSettings(env),
                smtp = parseSmtp(env),
            )
        }
    }
}

enum class SmtpTls { STARTTLS, SSL, NONE }

data class SmtpConfig(
    val host: String,
    val port: Int,
    val username: String?,
    val password: String?,
    val from: String,
    val tls: SmtpTls = SmtpTls.STARTTLS,
)

internal fun parseSmtp(env: Map<String, String>): SmtpConfig? {
    val host = env["ETT_SMTP_HOST"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val tls = when (val raw = env["ETT_SMTP_TLS"]?.trim()?.lowercase()) {
        null, "", "starttls" -> SmtpTls.STARTTLS
        "ssl", "tls", "smtps" -> SmtpTls.SSL
        "none", "plain" -> SmtpTls.NONE
        else -> error("ETT_SMTP_TLS must be starttls, ssl, or none, not \"$raw\"")
    }
    val defaultPort = when (tls) {
        SmtpTls.STARTTLS -> 587
        SmtpTls.SSL -> 465
        SmtpTls.NONE -> 25
    }
    val rawPort = env["ETT_SMTP_PORT"]?.trim()?.takeIf { it.isNotEmpty() }
    val port = if (rawPort == null) {
        defaultPort
    } else {
        rawPort.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: error("ETT_SMTP_PORT must be a port between 1 and 65535, not \"$rawPort\"")
    }
    val username = env["ETT_SMTP_USER"]?.trim()?.takeIf { it.isNotEmpty() }
    val password = env["ETT_SMTP_PASSWORD"]?.takeIf { it.isNotEmpty() }
    if ((username == null) != (password == null)) {
        error("ETT_SMTP_USER and ETT_SMTP_PASSWORD must both be set when SMTP authentication is used")
    }
    val from = env["ETT_SMTP_FROM"]?.trim()?.takeIf { it.isNotEmpty() }
        ?: username?.takeIf { '@' in it }
        ?: error("ETT_SMTP_FROM must be set when ETT_SMTP_HOST is configured")
    return SmtpConfig(host = host, port = port, username = username, password = password, from = from, tls = tls)
}

/**
 * ETT_PUBLIC_URL as the apps will use it, without a trailing slash. The server answers at the root
 * of its address, so a path (a proxy under /etimetable) is refused at start rather than half working.
 */
internal fun publicAddress(value: String): String {
    val url = runCatching { java.net.URI(value.trim().trimEnd('/')) }.getOrNull()
    require(url != null && url.scheme in setOf("http", "https") && !url.host.isNullOrBlank()) {
        "ETT_PUBLIC_URL must be an address like https://etimetable.example.ro, not \"$value\""
    }
    require(url.rawPath.isNullOrEmpty() && url.rawQuery == null && url.rawFragment == null) {
        "ETT_PUBLIC_URL must not have a path (\"$value\"): give the server a name or a port of its own"
    }
    return "${url.scheme}://${url.rawAuthority}"
}

internal fun parseAddressList(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(',', ' ', '\t', '\r', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map(::publicAddress)
        .distinct()
}

data class DatabaseConfig(val url: String, val user: String, val password: String)

/** Where the public page sends students for the apps; a missing one shows as "coming soon". */
data class Downloads(val android: String? = null, val ios: String? = null)
