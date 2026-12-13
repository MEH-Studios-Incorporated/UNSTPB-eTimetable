// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import kotlinx.coroutines.test.runTest
import net.mehstudios.etimetable.server.mail.SmtpMailSender
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Base64
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmtpMailSenderTest {
    @Test
    fun sendsAuthPlainAndUtf8Base64MessageOverSmtp() = runTest {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val receivedCommands = mutableListOf<String>()
        val dataLines = mutableListOf<String>()
        val executor = Executors.newSingleThreadExecutor()
        val future = executor.submit {
            server.use { srv ->
                srv.accept().use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                    val writer = PrintWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8), true)
                    writer.print("220 localhost ESMTP\r\n")
                    writer.flush()
                    while (true) {
                        val line = reader.readLine() ?: break
                        receivedCommands += line
                        when {
                            line.startsWith("EHLO ") -> {
                                writer.print("250-localhost\r\n250 AUTH PLAIN LOGIN\r\n")
                                writer.flush()
                            }
                            line.startsWith("AUTH PLAIN ") -> {
                                writer.print("235 2.7.0 Authentication successful\r\n")
                                writer.flush()
                            }
                            line.startsWith("MAIL FROM:") -> {
                                writer.print("250 2.1.0 Ok\r\n")
                                writer.flush()
                            }
                            line.startsWith("RCPT TO:") -> {
                                writer.print("250 2.1.5 Ok\r\n")
                                writer.flush()
                            }
                            line == "DATA" -> {
                                writer.print("354 End data with <CR><LF>.<CR><LF>\r\n")
                                writer.flush()
                                while (true) {
                                    val dataLine = reader.readLine() ?: break
                                    if (dataLine == ".") break
                                    dataLines += dataLine
                                }
                                writer.print("250 2.0.0 Ok: queued\r\n")
                                writer.flush()
                            }
                            line == "QUIT" -> {
                                writer.print("221 2.0.0 Bye\r\n")
                                writer.flush()
                                break
                            }
                        }
                    }
                }
            }
        }

        val sender = SmtpMailSender(
            SmtpConfig(
                host = "127.0.0.1",
                port = server.localPort,
                username = "noreply@faima.test",
                password = "secret",
                from = "eTimetable <noreply@faima.test>",
                tls = SmtpTls.NONE,
            ),
        )
        sender.send("student@faima.test", "Cod resetare parolă", "Codul tău este 123456.")
        future.get()
        executor.shutdown()

        val expectedAuth = Base64.getEncoder().encodeToString("\u0000noreply@faima.test\u0000secret".toByteArray())
        assertTrue(receivedCommands.any { it == "AUTH PLAIN $expectedAuth" })
        assertTrue("MAIL FROM:<noreply@faima.test>" in receivedCommands)
        assertTrue("RCPT TO:<student@faima.test>" in receivedCommands)
        val rawBody = dataLines.dropWhile { it.isNotEmpty() }.drop(1).joinToString("")
        val decodedBody = String(Base64.getMimeDecoder().decode(rawBody), Charsets.UTF_8)
        assertTrue("Codul tău este 123456." in decodedBody)
        assertTrue(dataLines.any { it.startsWith("Subject: =?UTF-8?B?") })
    }

    @Test
    fun rejectsHeaderInjectionAndParsesSmtpConfigDefaults() = runTest {
        val sender = SmtpMailSender(SmtpConfig("127.0.0.1", 2525, null, null, "noreply@faima.test", SmtpTls.NONE))
        assertFailsWith<IllegalArgumentException> {
            sender.send("student@faima.test\r\nBcc: evil@test", "Subject", "Body")
        }
        assertNull(parseSmtp(emptyMap()))
        val parsed = parseSmtp(
            mapOf(
                "ETT_SMTP_HOST" to "smtp.upb.test",
                "ETT_SMTP_USER" to "orar@upb.test",
                "ETT_SMTP_PASSWORD" to "parola",
            ),
        )!!
        assertEquals(587, parsed.port)
        assertEquals(SmtpTls.STARTTLS, parsed.tls)
        assertEquals("orar@upb.test", parsed.from)
    }

    @Test
    fun tlsChecksTheServersHostname() {
        val ssl = javax.net.ssl.SSLSocketFactory.getDefault().createSocket() as javax.net.ssl.SSLSocket
        ssl.use {
            net.mehstudios.etimetable.server.mail.verifyHostname(it)
            assertEquals("HTTPS", it.sslParameters.endpointIdentificationAlgorithm)
        }
    }
}
