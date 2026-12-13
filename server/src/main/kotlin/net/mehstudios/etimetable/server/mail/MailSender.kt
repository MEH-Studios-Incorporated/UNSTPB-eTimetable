// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.mail

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.mehstudios.etimetable.server.SmtpConfig
import net.mehstudios.etimetable.server.SmtpTls
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 15_000

interface MailSender {
    suspend fun send(to: String, subject: String, body: String)
}

/**
 * Pure-JDK SMTP client supporting plain TCP, STARTTLS (port 587), and implicit SSL/TLS (port 465),
 * plus AUTH PLAIN and AUTH LOGIN.
 */
class SmtpMailSender(private val config: SmtpConfig) : MailSender {
    override suspend fun send(to: String, subject: String, body: String) {
        val cleanTo = sanitizeHeaderValue(to, "recipient")
        val cleanFrom = sanitizeHeaderValue(config.from, "sender")
        val cleanSubject = sanitizeHeaderValue(subject, "subject")
        val envelopeFrom = extractAddress(cleanFrom)
        val envelopeTo = extractAddress(cleanTo)

        withContext(Dispatchers.IO) {
            val socket = openSocket()
            socket.use { raw ->
                raw.soTimeout = READ_TIMEOUT_MS
                var activeSocket: Socket = raw
                var conn = SmtpConn(activeSocket)
                conn.expect(220)

                val ehloHost = localEhloName()
                var capabilities = conn.ehlo(ehloHost)

                if (config.tls == SmtpTls.STARTTLS) {
                    conn.command("STARTTLS", 220)
                    activeSocket = tlsOver(activeSocket)
                    conn = SmtpConn(activeSocket)
                    capabilities = conn.ehlo(ehloHost)
                }

                val user = config.username
                val password = config.password
                if (!user.isNullOrEmpty() && !password.isNullOrEmpty()) {
                    authenticate(conn, capabilities, user, password)
                }

                conn.command("MAIL FROM:<$envelopeFrom>", 250)
                conn.command("RCPT TO:<$envelopeTo>", 250, 251)
                conn.command("DATA", 354)
                conn.writeData(cleanFrom, cleanTo, cleanSubject, body)
                conn.expect(250)
                runCatching { conn.command("QUIT", 221, 250) }
            }
        }
    }

    /** TLS over [plain], checking that the certificate is for [SmtpConfig.host], not just signed by a trusted CA. */
    private fun tlsOver(plain: Socket): SSLSocket {
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
            .createSocket(plain, config.host, config.port, true) as SSLSocket
        verifyHostname(ssl)
        ssl.soTimeout = READ_TIMEOUT_MS
        ssl.startHandshake()
        return ssl
    }

    private fun openSocket(): Socket {
        val tcp = Socket()
        tcp.connect(InetSocketAddress(config.host, config.port), CONNECT_TIMEOUT_MS)
        if (config.tls != SmtpTls.SSL) return tcp
        return try {
            tlsOver(tcp)
        } catch (e: Exception) {
            runCatching { tcp.close() }
            throw e
        }
    }

    private fun authenticate(conn: SmtpConn, capabilities: List<String>, user: String, password: String) {
        val authLine = capabilities.firstOrNull {
            it.uppercase().startsWith("AUTH ") || it.uppercase().startsWith("AUTH=")
        }?.uppercase().orEmpty()
        val encoder = Base64.getEncoder()
        if ("LOGIN" in authLine && "PLAIN" !in authLine) {
            conn.command("AUTH LOGIN", 334)
            conn.command(encoder.encodeToString(user.toByteArray(Charsets.UTF_8)), 334)
            conn.command(encoder.encodeToString(password.toByteArray(Charsets.UTF_8)), 235)
        } else {
            val token = "\u0000$user\u0000$password"
            conn.command("AUTH PLAIN ${encoder.encodeToString(token.toByteArray(Charsets.UTF_8))}", 235)
        }
    }

    private class SmtpConn(socket: Socket) {
        private val input = BufferedInputStream(socket.getInputStream())
        private val output = BufferedOutputStream(socket.getOutputStream())

        fun ehlo(host: String): List<String> {
            writeLine("EHLO $host")
            return expect(250)
        }

        fun command(line: String, vararg expectedCodes: Int): List<String> {
            writeLine(line)
            return expect(*expectedCodes)
        }

        fun writeData(from: String, to: String, subject: String, body: String) {
            val encoder = Base64.getEncoder()
            val encodedSubject = "=?UTF-8?B?${encoder.encodeToString(subject.toByteArray(Charsets.UTF_8))}?="
            val bodyBase64 = Base64.getMimeEncoder(76, "\r\n".toByteArray(Charsets.US_ASCII))
                .encodeToString(body.replace("\r\n", "\n").replace("\n", "\r\n").toByteArray(Charsets.UTF_8))
            val message = buildString {
                append("From: ").append(from).append("\r\n")
                append("To: ").append(to).append("\r\n")
                append("Subject: ").append(encodedSubject).append("\r\n")
                append("MIME-Version: 1.0\r\n")
                append("Content-Type: text/plain; charset=UTF-8\r\n")
                append("Content-Transfer-Encoding: base64\r\n")
                append("\r\n")
                if (bodyBase64.isNotEmpty()) append(bodyBase64).append("\r\n")
                append(".\r\n")
            }
            output.write(message.toByteArray(Charsets.US_ASCII))
            output.flush()
        }

        fun expect(vararg expectedCodes: Int): List<String> {
            val lines = mutableListOf<String>()
            var code = -1
            while (true) {
                val line = readLine()
                if (line.length < 3) throw IOException("Malformed SMTP response: $line")
                val lineCode = line.substring(0, 3).toIntOrNull()
                    ?: throw IOException("Malformed SMTP status code: $line")
                code = lineCode
                lines += if (line.length > 4) line.substring(4) else ""
                if (line.length == 3 || line[3] == ' ') break
                if (line[3] != '-') throw IOException("Unexpected SMTP separator in response: $line")
            }
            if (code !in expectedCodes) {
                throw IOException(
                    "SMTP error $code (expected ${expectedCodes.joinToString("/")}): ${lines.joinToString(" | ")}",
                )
            }
            return lines
        }

        private fun writeLine(line: String) {
            output.write((line + "\r\n").toByteArray(Charsets.UTF_8))
            output.flush()
        }

        private fun readLine(): String {
            val buf = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) throw EOFException("Unexpected end of SMTP stream")
                if (b == '\n'.code) break
                if (b != '\r'.code) buf.append(b.toChar())
            }
            return buf.toString()
        }
    }

    private companion object {
        fun sanitizeHeaderValue(value: String, field: String): String {
            val trimmed = value.trim()
            require(trimmed.isNotEmpty()) { "SMTP $field must not be blank." }
            require('\r' !in trimmed && '\n' !in trimmed && '\u0000' !in trimmed) {
                "SMTP $field contains invalid control characters."
            }
            return trimmed
        }

        fun extractAddress(headerValue: String): String {
            val start = headerValue.lastIndexOf('<')
            val end = headerValue.lastIndexOf('>')
            val addr = if (start >= 0 && end > start) headerValue.substring(start + 1, end).trim() else headerValue
            require(addr.isNotEmpty() && !addr.any { it.isWhitespace() || it == '<' || it == '>' }) {
                "Invalid email address: $headerValue"
            }
            return addr
        }

        fun localEhloName(): String {
            val raw = runCatching { InetAddress.getLocalHost().hostName }.getOrNull().orEmpty()
            val clean = raw.replace(Regex("[^A-Za-z0-9.-]"), "")
            return clean.ifEmpty { "localhost" }
        }
    }
}

/**
 * Without this a raw [SSLSocket] accepts any certificate a trusted CA signed, for any host, so
 * someone on the path could read the SMTP password and every reset code.
 */
internal fun verifyHostname(ssl: SSLSocket) {
    ssl.useClientMode = true
    ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
}
