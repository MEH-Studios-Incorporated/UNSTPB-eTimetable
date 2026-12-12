// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import java.io.File

/**
 * The optional settings file of an install without Docker: `conf/etimetable.env` in
 * the server's folder, or the file named by `ETT_CONFIG_FILE`. It has the format of
 * `deploy/.env`, so one set of instructions covers both: `NAME=value` lines, `#`
 * comments, values optionally in single or double quotes. Environment variables
 * win over the file, so a service manager can still override one setting.
 */
object SettingsFile {
    const val NAME = "etimetable.env"

    /** The file to read, or null when there is none. */
    fun locate(env: Map<String, String>, home: File? = installHome()): File? {
        env["ETT_CONFIG_FILE"]?.takeIf { it.isNotBlank() }?.let { return File(it) }
        return home?.resolve("conf")?.resolve(NAME)?.takeIf { it.isFile }
    }

    /** The settings in [file]; a missing file named by `ETT_CONFIG_FILE` is an error. */
    fun read(file: File): Map<String, String> {
        if (!file.isFile) error("The settings file ${file.absolutePath} does not exist (ETT_CONFIG_FILE)")
        return parse(file.readText())
    }

    fun parse(text: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        // Notepad on Windows may save a byte order mark and CRLF line ends
        text.removePrefix("﻿").lineSequence().forEachIndexed { index, raw ->
            val line = raw.trimEnd('\r').trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val body = line.removePrefix("export ").trimStart()
            val eq = body.indexOf('=')
            require(eq > 0) { "Line ${index + 1} of the settings file is not NAME=value" }
            val name = body.substring(0, eq).trim()
            require(NAME_PATTERN.matches(name)) { "Line ${index + 1} of the settings file has a bad name: $name" }
            out[name] = unquote(body.substring(eq + 1).trim())
        }
        return out
    }

    private fun unquote(value: String): String = when {
        value.length >= 2 && value.first() == '\'' && value.last() == '\'' -> value.substring(1, value.length - 1)
        value.length >= 2 && value.first() == '"' && value.last() == '"' ->
            value.substring(1, value.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        // an unquoted value may end in a comment, as in .env files
        else -> value.substringBefore(" #").trim()
    }

    /**
     * The folder the server is installed in: the parent of `lib/` holding its jar. Null
     * when it runs from Gradle or an IDE, where the classes are not in a jar.
     */
    fun installHome(): File? {
        val location = runCatching {
            File(SettingsFile::class.java.protectionDomain.codeSource.location.toURI())
        }.getOrNull() ?: return null
        if (!location.isFile || location.parentFile?.name != "lib") return null
        return location.parentFile.parentFile
    }

    private val NAME_PATTERN = Regex("[A-Za-z_][A-Za-z0-9_]*")
}
