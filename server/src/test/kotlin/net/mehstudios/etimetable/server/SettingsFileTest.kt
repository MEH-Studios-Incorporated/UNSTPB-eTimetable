// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SettingsFileTest {
    @Test
    fun readsTheEnvFileFormat() {
        // a byte order mark, as Notepad saves one
        val text = "\uFEFF# a comment\r\n" +
            "ETT_PORT=8081\r\n" +
            "\r\n" +
            "export ETT_DB_USER = etimetable  # the owner\r\n" +
            "ETT_DB_PASSWORD='has # and spaces'\r\n" +
            "ETT_PUBLIC_URL=\"https://orar.example.ro\"\r\n" +
            "ETT_FCM_SERVICE_ACCOUNT='{\"type\":\"service_account\",\"private_key\":\"-----BEGIN\\nKEY\\n\"}'\r\n" +
            "ETT_ADMIN_EMAIL=\r\n"
        val settings = SettingsFile.parse(text)
        assertEquals("8081", settings["ETT_PORT"])
        assertEquals("etimetable", settings["ETT_DB_USER"])
        assertEquals("has # and spaces", settings["ETT_DB_PASSWORD"])
        assertEquals("https://orar.example.ro", settings["ETT_PUBLIC_URL"])
        assertEquals(
            """{"type":"service_account","private_key":"-----BEGIN\nKEY\n"}""",
            settings["ETT_FCM_SERVICE_ACCOUNT"],
        )
        assertEquals("", settings["ETT_ADMIN_EMAIL"])
    }

    @Test
    fun aBrokenLineSaysWhichOne() {
        val error = assertFailsWith<IllegalArgumentException> { SettingsFile.parse("ETT_PORT=1\nnot a setting\n") }
        assertEquals("Line 2 of the settings file is not NAME=value", error.message)
        assertFailsWith<IllegalArgumentException> { SettingsFile.parse("1BAD=x") }
    }

    @Test
    fun theEnvironmentWinsOverTheFile() {
        val home = Files.createTempDirectory("ett-home").toFile()
        val conf = File(home, "conf").apply { mkdirs() }
        File(conf, SettingsFile.NAME).writeText(
            "ETT_PORT=9000\nETT_DB_URL=jdbc:postgresql://db/ett\nETT_DB_USER=ett\nETT_DB_PASSWORD=from-file\n",
        )
        val file = SettingsFile.locate(emptyMap(), home)!!
        val merged = SettingsFile.read(file) + mapOf("ETT_DB_PASSWORD" to "from-env")
        val config = ServerConfig.fromEnvironment(merged)
        assertEquals(9000, config.port)
        assertEquals("from-env", config.database.password)
        // no file in the install folder: the environment alone
        assertNull(SettingsFile.locate(emptyMap(), Files.createTempDirectory("ett-empty").toFile()))
    }

    @Test
    fun aNamedFileMustExist() {
        val missing = File(Files.createTempDirectory("ett-missing").toFile(), "nope.env")
        val located = SettingsFile.locate(mapOf("ETT_CONFIG_FILE" to missing.path), home = null)
        assertEquals(missing, located)
        assertFailsWith<IllegalStateException> { SettingsFile.read(missing) }
    }

    @Test
    fun loadNamesWhereTheSettingsCameFrom() {
        val file = Files.createTempFile("ett", ".env").toFile()
        file.writeText("ETT_DB_URL=jdbc:postgresql://db/ett\nETT_DB_USER=ett\nETT_DB_PASSWORD=x\n")
        val (config, source) = ServerConfig.load(mapOf("ETT_CONFIG_FILE" to file.path, "ETT_PORT" to "8123"))
        assertEquals(8123, config.port)
        assertEquals("the settings file ${file.absolutePath} and the environment", source)
    }
}
