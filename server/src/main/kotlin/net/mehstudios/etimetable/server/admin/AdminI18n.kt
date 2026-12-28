// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.RoutingContext
import kotlinx.datetime.LocalDate
import net.mehstudios.etimetable.model.ActivityType
import net.mehstudios.etimetable.model.Parity
import net.mehstudios.etimetable.model.StudyLevel
import net.mehstudios.etimetable.model.WeekRule
import net.mehstudios.etimetable.server.timetable.ColumnMatch
import net.mehstudios.etimetable.server.timetable.TimetableSheet

/** Dashboard UI language, persisted in the `ett_lang` cookie across public and admin pages. */
enum class AdminLang(val code: String) {
    RO("ro"),
    EN("en"),
    ;

    val isEn: Boolean get() = this == EN
    val other: AdminLang get() = if (this == EN) RO else EN
}

internal const val LANG_COOKIE = "ett_lang"

internal fun AdminLang.t(ro: String, en: String): String = if (this == AdminLang.EN) en else ro

internal val Admin?.lang: AdminLang get() = this?.shell?.lang ?: AdminLang.RO

internal fun RoutingContext.adminLang(): AdminLang = call.adminLang()

internal fun ApplicationCall.adminLang(): AdminLang =
    if (request.cookies[LANG_COOKIE] == AdminLang.EN.code) AdminLang.EN else AdminLang.RO

private val DAYS_RO = listOf("Luni", "Marți", "Miercuri", "Joi", "Vineri", "Sâmbătă", "Duminică")
private val DAYS_EN = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

private val MONTHS_RO = listOf(
    "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie",
    "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie",
)
private val MONTHS_EN = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

internal fun dayNames(lang: AdminLang): List<String> = if (lang.isEn) DAYS_EN else DAYS_RO

internal fun dayName(day: Int, lang: AdminLang): String =
    dayNames(lang).getOrElse(day - 1) { lang.t("Ziua $day", "Day $day") }

internal fun typeName(type: ActivityType, lang: AdminLang): String = when (type) {
    ActivityType.COURSE -> lang.t("Curs", "Course")
    ActivityType.SEMINAR -> "Seminar"
    ActivityType.LAB -> lang.t("Laborator", "Lab")
    ActivityType.PROJECT -> lang.t("Proiect", "Project")
}

internal fun parityName(parity: Parity, lang: AdminLang): String = when (parity) {
    Parity.ODD -> lang.t("Săptămâna impară", "Odd week")
    Parity.EVEN -> lang.t("Săptămâna pară", "Even week")
}

internal fun studyLevelName(level: StudyLevel, lang: AdminLang): String = when (level) {
    StudyLevel.BACHELOR -> lang.t("Licență", "Bachelor")
    StudyLevel.MASTER -> "Master"
}

/** Plural helper with Romanian "de" agreement for 0 or >= 20 mod 100. */
internal fun plural(n: Int, roOne: String, roMany: String, enOne: String, enMany: String, lang: AdminLang): String =
    if (lang.isEn) {
        if (n == 1) enOne else enMany
    } else {
        plural(n, roOne, roMany)
    }

internal fun longDate(date: LocalDate, lang: AdminLang = AdminLang.RO): String {
    val months = if (lang.isEn) MONTHS_EN else MONTHS_RO
    return "${date.day} ${months[date.month.ordinal]} ${date.year}"
}

internal fun weeksLabel(rule: WeekRule, lang: AdminLang = AdminLang.RO): String? = when (rule) {
    WeekRule.All -> null
    WeekRule.Odd -> lang.t("săptămâni impare", "odd weeks")
    WeekRule.Even -> lang.t("săptămâni pare", "even weeks")
    is WeekRule.Only -> "${lang.t("săptămânile", "weeks")} ${rule.weeks.sorted().joinToString(", ")}"
}

/** Accepts only same-origin relative paths so the language switch cannot open-redirect. */
internal fun safeAdminRedirectTarget(raw: String?, fallback: String = "/admin"): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return fallback
    if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return fallback
    if (trimmed.startsWith("/") && !trimmed.startsWith("//") && !trimmed.contains('\\')) {
        return trimmed
    }
    return fallback
}

internal fun auditCategoryLabel(category: AuditCategory, lang: AdminLang): String = when (category) {
    AuditCategory.ACCOUNTS -> lang.t("Conturi și securitate", "Accounts & security")
    AuditCategory.TIMETABLE -> lang.t("Orar", "Timetable")
    AuditCategory.ANNOUNCEMENTS -> lang.t("Anunțuri", "Announcements")
    AuditCategory.EVENTS -> lang.t("Evenimente", "Events")
    AuditCategory.REPORTS -> lang.t("Probleme de orar", "Timetable reports")
    AuditCategory.STUDENTS -> lang.t("Studenți", "Students")
    AuditCategory.SYSTEM -> lang.t("Sistem și actualizări", "System & updates")
}

/** Translates validation messages thrown by shared services such as [AdminAccounts]. */
internal fun translateAdminError(message: String, lang: AdminLang): String {
    if (!lang.isEn || message.isBlank()) return message
    return when {
        message == "Adresa de email nu este validă." -> "The email address is not valid."
        message == "Parola actuală nu este corectă." -> "Current password is incorrect."
        message == "Parola nouă trebuie să fie diferită de cea actuală." ->
            "The new password must differ from the current one."
        message == "Parola nu este corectă." -> "The password is incorrect."
        message == "Codul nu se potrivește. Verifică ora telefonului și încearcă din nou." ->
            "The code does not match. Check your phone clock and try again."
        message == "Pornește întâi autentificarea în doi pași pentru contul tău, din Contul meu." ->
            "Enable two-step sign-in on your own account first under My account."
        message == "Autentificarea în doi pași este deja pornită." -> "Two-step sign-in is already on."
        message == "Autentificarea în doi pași este obligatorie pentru toate conturile." ->
            "Two-step sign-in is required for all accounts."
        message == "Parola poate avea cel mult 200 de caractere." ->
            "The password can be at most 200 characters long."
        message == "Parola nu poate conține adresa de email." ->
            "The password cannot contain the email address."
        message == "Parola are prea puține caractere diferite." ->
            "The password has too few distinct characters."
        message == "Fișierul Excel nu are nicio foaie de calcul." -> "The Excel file has no worksheet."
        message == "Fișierul Excel are prea multe părți." -> "The Excel file has too many parts."
        message == "Fișierul Excel este prea mare după dezarhivare." -> "The Excel file is too large once unpacked."
        message == "Fișierul nu este un Excel (.xlsx) valid." || message == "Fișierul Excel nu este valid." ->
            "This is not a valid Excel (.xlsx) file."
        message.startsWith("Fișierul nu este un CSV sau un Excel (.xlsx).") ->
            "The file is not a CSV or Excel (.xlsx) file. Save an old .xls file as .xlsx or \"CSV UTF-8\" first."
        message.startsWith("Foaia are mai mult de ") -> message.replace("Foaia are mai mult de", "The sheet has over")
            .replace("de rânduri", "rows").replace("de coloane", "columns")
        message.startsWith("zi necunoscută ") -> message.replace("zi necunoscută", "unknown day")
        message.startsWith("oră greșită ") ->
            message.replace("oră greșită", "wrong time").replace("de exemplu", "for example")
        message.startsWith("săptămâni greșite ") -> message.replace("săptămâni greșite", "wrong weeks")
        message.startsWith("Există deja un cont cu adresa ") ->
            "An account with ${message.removePrefix(
                "Există deja un cont cu adresa ",
            ).removeSuffix(".")} already exists."
        message.startsWith("Parola trebuie să aibă cel puțin ") -> {
            val n = message.removePrefix("Parola trebuie să aibă cel puțin ").substringBefore(" ")
            "The password must be at least $n characters long."
        }
        else -> message
    }
}

internal fun columnDescription(column: String, lang: AdminLang): String {
    if (!lang.isEn) return ColumnMatch.DESCRIPTIONS[column] ?: column
    return when (column) {
        "id" -> "Activity ID"
        "programme" -> "Programme code"
        "programme_name" -> "Programme name"
        "year" -> "Study year"
        "series" -> "Series"
        "audience" -> "Groups or half-groups"
        "subject_code" -> "Subject code"
        "subject_ro" -> "Subject name (Romanian)"
        "subject_en" -> "Subject name (English)"
        "type" -> "Activity type"
        "day" -> "Day"
        "start" -> "Start time"
        "end" -> "End time"
        "weeks" -> "Weeks"
        "professor" -> "Professor"
        "professor_email" -> "Professor email"
        "room" -> "Room"
        "erasmus" -> "Open to Erasmus students"
        else -> column
    }
}

internal fun weeksInputText(rule: WeekRule, lang: AdminLang): String = if (lang.isEn) {
    when (rule) {
        WeekRule.All -> "all"
        WeekRule.Odd -> "odd"
        WeekRule.Even -> "even"
        is WeekRule.Only -> rule.weeks.sorted().joinToString(",")
    }
} else {
    TimetableSheet.weeksText(rule)
}
