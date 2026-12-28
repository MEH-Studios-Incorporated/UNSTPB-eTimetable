// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.Parameters
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import net.mehstudios.etimetable.model.Break
import net.mehstudios.etimetable.model.LocalizedText
import net.mehstudios.etimetable.model.Parity
import net.mehstudios.etimetable.model.ParityOverride
import net.mehstudios.etimetable.model.Semester

/**
 * The semester form. Breaks are one per line, "2026-12-21 2027-01-03 Vacanța de
 * iarnă | Winter break" (the second date may be left out for a single day);
 * parity changes are "2026-11-30 pară".
 */
object CalendarForm {
    fun parse(form: Parameters, id: String, lang: AdminLang = AdminLang.RO): Semester {
        fun field(name: String) = form[name].orEmpty().trim()
        fun date(name: String, label: String) = parseDate(field(name)) ?: throw AdminFormError(
            lang.t("$label lipsește sau nu este o dată.", "$label is missing or not a valid date."),
        )

        if (!Regex("^[A-Za-z0-9_-]{1,40}$").matches(id)) {
            throw AdminFormError(
                lang.t(
                    "Codul semestrului poate avea doar litere, cifre, - și _ (de exemplu 2026-1).",
                    "Semester code may contain only letters, digits, - and _ (for example 2026-1).",
                ),
            )
        }
        val nameRo = field("name_ro").ifEmpty {
            throw AdminFormError(lang.t("Numele semestrului lipsește.", "Semester name is missing."))
        }
        val first = date("first_day", lang.t("Prima zi", "First day"))
        val last = date("last_day", lang.t("Ultima zi", "Last day"))
        if (last < first) {
            throw AdminFormError(
                lang.t("Ultima zi este înaintea primei zile.", "Last day is before the first day."),
            )
        }
        // a typo in the year would otherwise number weeks across years without a word
        if (first.daysUntil(last) > 366) {
            throw AdminFormError(
                lang.t(
                    "Un semestru ține cel mult un an. Verifică anul primei și ultimei zile.",
                    "A semester lasts at most one year. Check the year on first and last day.",
                ),
            )
        }

        val breaks = field("breaks").lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            val parts = line.split(Regex("\\s+"), limit = 3)
            val start = parseDate(parts[0]) ?: throw AdminFormError(
                lang.t("Vacanța \"$line\" nu începe cu o dată.", "Break \"$line\" does not start with a date."),
            )
            val end = parts.getOrNull(1)?.let(::parseDate)
            if (end != null && end < start) {
                throw AdminFormError(
                    lang.t(
                        "Vacanța \"$line\" are data de sfârșit înaintea celei de început.",
                        "Break \"$line\" ends before its start date.",
                    ),
                )
            }
            val rest = (if (end != null) parts.drop(2) else parts.drop(1)).joinToString(" ")
            val names = rest.split('|').map { it.trim() }
            val ro = names[0]
            val en = names.getOrElse(1) { ro }
            // "2027-05-01 2027-05-32 Paște": the second word was meant as the last day
            if (Regex("^\\d+[-./]\\d+[-./]\\d+").containsMatchIn(ro)) {
                throw AdminFormError(
                    lang.t(
                        "Vacanța \"$line\" are o dată de sfârșit greșită; datele se scriu 2027-01-31.",
                        "Break \"$line\" has a wrong end date; write dates as 2027-01-31.",
                    ),
                )
            }
            if (ro.isEmpty()) {
                throw AdminFormError(lang.t("Vacanța \"$line\" nu are nume.", "Break \"$line\" has no name."))
            }
            Break(LocalizedText(ro, en), start, end ?: start)
        }
        val overrides = field("overrides").lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            val parts = line.split(Regex("\\s+"))
            val day = parseDate(parts[0]) ?: throw AdminFormError(
                lang.t("Schimbarea \"$line\" nu începe cu o dată.", "Override \"$line\" does not start with a date."),
            )
            val parity = when (parts.getOrNull(1)?.lowercase()) {
                "pară", "para", "pare", "even" -> Parity.EVEN
                "impară", "impara", "impare", "odd" -> Parity.ODD
                else -> throw AdminFormError(
                    lang.t(
                        "Schimbarea \"$line\" trebuie să spună pară sau impară.",
                        "Override \"$line\" must specify odd or even (pară/impară).",
                    ),
                )
            }
            ParityOverride(day, parity)
        }
        return Semester(id, LocalizedText(nameRo, field("name_en").ifEmpty { nameRo }), first, last, breaks, overrides)
    }

    fun breaksText(semester: Semester): String = semester.breaks.joinToString("\n") {
        val end = if (it.lastDay == it.firstDay) "" else " ${it.lastDay}"
        "${it.firstDay}$end ${it.name.ro} | ${it.name.en}"
    }

    fun overridesText(semester: Semester, lang: AdminLang = AdminLang.RO): String =
        semester.parityOverrides.joinToString("\n") {
            val word = if (lang.isEn) {
                if (it.parity == Parity.EVEN) "even" else "odd"
            } else {
                if (it.parity == Parity.EVEN) "pară" else "impară"
            }
            "${it.weekOf} $word"
        }

    private fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text) }.getOrNull()
}
