// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Keeps the last few hundred log lines in memory so the Server page can offer them for
 * diagnostics without reading the machine's log files (journald, Docker or server.log). Wired
 * from logback.xml. Only the lines since the server started are here; older ones stay in the
 * machine's own logs.
 */
object LogBuffer {
    private const val MAX = 300
    private val lines = ArrayDeque<String>()
    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC)

    @Synchronized
    fun add(line: String) {
        lines.addLast(line)
        while (lines.size > MAX) lines.removeFirst()
    }

    @Synchronized
    fun recent(): List<String> = lines.toList()

    fun format(event: ILoggingEvent): String = "${time.format(Instant.ofEpochMilli(event.timeStamp))} ${event.level} " +
        "${event.loggerName.substringAfterLast('.')} ${event.formattedMessage}"
}

/** The logback appender that feeds [LogBuffer]; named by class in logback.xml. */
class LogBufferAppender : AppenderBase<ILoggingEvent>() {
    override fun append(event: ILoggingEvent) {
        LogBuffer.add(LogBuffer.format(event))
    }
}
