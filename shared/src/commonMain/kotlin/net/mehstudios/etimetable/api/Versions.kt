// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.api

/**
 * Compares release versions such as "1.2.10" and "1.10.0" part by part, as numbers. A part
 * that is not a number (a development build's "dev") counts as 0.
 */
fun compareVersions(a: String, b: String): Int {
    val left = a.split('.').map { it.toIntOrNull() ?: 0 }
    val right = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(left.size, right.size)) {
        val c = left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
        if (c != 0) return c
    }
    return 0
}

/** Whether an app at [version] is too old for a server that asks for at least [minimum]. */
fun appTooOld(version: String, minimum: String?): Boolean = minimum != null && compareVersions(version, minimum) < 0
