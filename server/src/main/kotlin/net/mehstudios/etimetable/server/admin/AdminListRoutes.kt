// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server.admin

import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import kotlinx.html.*
import net.mehstudios.etimetable.server.Services

/** The dashboard accounts, for administrators. */
internal fun Route.adminListRoutes(services: Services) {
    page("/admins", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val accounts = services.admins.list()
        val policyOn = services.admins.twoStepRequired()
        val selfHasTwoStep = accounts.firstOrNull { it.id == admin.id }?.twoStep == true
        call.respondHtml {
            adminPage(
                lang.t("Administratori", "Admins"),
                admin,
                Section.ADMINS,
                context = {
                    +lang.t(
                        "Editorii schimbă orarul, anunțurile și evenimentele; administratorii, și conturile.",
                        "Editors edit the timetable, announcements and events; administrators also manage accounts.",
                    )
                },
                actions = { a(href = "#new", classes = "btn") { +lang.t("Cont nou", "New account") } },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                tableCard {
                    table {
                        thead {
                            tr {
                                th { +lang.t("Cont", "Account") }
                                th { +lang.t("Rol", "Role") }
                                th { +lang.t("Doi pași", "Two-step") }
                                th { +lang.t("Ultima conectare", "Last sign-in") }
                                th { +lang.t("Stare", "Status") }
                            }
                        }
                        tbody {
                            accounts.forEach { a ->
                                tr {
                                    td {
                                        a(href = "/admin/admins/${a.id}") { +a.email }
                                        if (a.id == admin.id) {
                                            +" "
                                            span("tag current") { +lang.t("Tu", "You") }
                                        }
                                    }
                                    td { +roleName(a.role, lang) }
                                    td { +(if (a.twoStep) lang.t("Pornită", "On") else lang.t("Oprită", "Off")) }
                                    td("tnum") {
                                        +(
                                            a.lastSignIn?.let { shortTime(it, lang) }
                                                ?: lang.t("Niciodată", "Never")
                                            )
                                    }
                                    td {
                                        span(if (a.disabled) "dot" else "dot ok")
                                        +(
                                            if (a.disabled) {
                                                lang.t(
                                                    "Dezactivat",
                                                    "Disabled",
                                                )
                                            } else {
                                                lang.t("Activ", "Active")
                                            }
                                            )
                                    }
                                }
                            }
                        }
                    }
                }
                twoStepPolicy(
                    policyOn,
                    selfHasTwoStep,
                    accounts.count {
                        !it.disabled && !it.twoStep && !it.isSupport
                    },
                    lang,
                )
                h2 {
                    id = "new"
                    +lang.t("Cont nou", "New account")
                }
                form(action = "/admin/admins", method = FormMethod.post, classes = "card") {
                    div("cols") {
                        style = "gap: 0 16px"
                        field("email", "Email") {
                            emailInput(name = "email") {
                                id = "email"
                                required = true
                            }
                        }
                        field("role", lang.t("Rol", "Role")) {
                            select {
                                id = "role"
                                name = "role"
                                option {
                                    value = "editor"
                                    +lang.t(
                                        "Editor: orar, anunțuri, evenimente",
                                        "Editor: timetable, announcements, events",
                                    )
                                }
                                option {
                                    value = "admin"
                                    +lang.t(
                                        "Administrator: tot, inclusiv conturile",
                                        "Administrator: everything, including accounts",
                                    )
                                }
                                option {
                                    value = "it"
                                    +lang.t(
                                        "IT: starea serverului și jurnalul sistemului",
                                        "IT: server status and system log",
                                    )
                                }
                            }
                        }
                    }
                    p("hint") {
                        +lang.t(
                            "Panoul face o parolă temporară, pe care o vezi o singură dată. " +
                                "Persoana își alege parola ei la prima conectare.",
                            "The dashboard generates a temporary password shown once. " +
                                "The person chooses their own password at first sign-in.",
                        )
                    }
                    div("form-actions") { button { +lang.t("Creează contul", "Create account") } }
                }
            }
        }
    }

    action("/admins/two-step-policy", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val required = call.receiveParameters()["required"] == "true"
        val result = try {
            services.admins.requireTwoStep(required, admin)
            services.audit.record(
                admin,
                AuditCategory.ACCOUNTS,
                if (required) {
                    "a cerut autentificarea în doi pași pentru toate conturile"
                } else {
                    "nu mai cere autentificarea în doi pași pentru toate conturile"
                },
            )
            val text = if (required) {
                lang.t("Autentificarea în doi pași este obligatorie.", "Two-step sign-in is now required.")
            } else {
                lang.t("Autentificarea în doi pași nu mai este obligatorie.", "Two-step sign-in is no longer required.")
            }
            "msg=" + text.encodeURLParameter()
        } catch (e: AdminFormError) {
            "err=" + translateAdminError(e.message.orEmpty(), lang).encodeURLParameter()
        }
        call.respondRedirect("/admin/admins?$result")
    }

    action("/admins", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val form = call.receiveParameters()
        val role = roleFrom(form["role"])
        try {
            val (created, password) = services.admins.createWithTemporaryPassword(form["email"].orEmpty(), role)
            services.audit.record(
                admin,
                AuditCategory.ACCOUNTS,
                "a creat contul ${created.email} (${roleName(role).lowercase()})",
            )
            call.respondHtml { temporaryPasswordPage(admin, created.email, password, created = true) }
        } catch (e: AdminFormError) {
            call.respondRedirect(
                "/admin/admins?err=${translateAdminError(e.message.orEmpty(), lang).encodeURLParameter()}",
            )
        }
    }

    page("/admins/{id}", services, Access.ACCOUNTS) { admin ->
        val lang = admin.lang
        val account = uuid(call.parameters["id"])?.let { services.admins.account(it) }
            ?: return@page call.respond(HttpStatusCode.NotFound)
        val sessions = services.admins.sessions(account.id)
        val logins = services.admins.recentLogins(account.id, limit = 5)
        val self = account.id == admin.id
        call.respondHtml {
            adminPage(
                account.email,
                admin,
                Section.ADMINS,
                context = {
                    a(href = "/admin/admins") { +lang.t("Administratori", "Admins") }
                    +" · ${roleName(
                        account.role,
                        lang,
                    )}, ${if (account.disabled) lang.t("dezactivat", "disabled") else lang.t("activ", "active")}"
                },
            ) {
                notice(call.parameters["msg"])
                notice(call.parameters["err"], error = true)
                if (self) {
                    notice(
                        lang.t(
                            "Acesta este contul tău. Parola, sesiunile și autentificarea în doi pași se schimbă din Contul meu.",
                            "This is your own account. Password, sessions and two-step sign-in are managed in My account.",
                        ),
                    )
                }
                if (account.isSupport) {
                    notice(
                        lang.t(
                            "Contul de suport Multimedia Entertainment Hub LLC, integrat în aplicație. Nu poate fi " +
                                "dezactivat, șters sau schimbat din panou și nu vede datele studenților.",
                            "Built-in Multimedia Entertainment Hub LLC support account. It cannot be " +
                                "disabled, deleted or edited from the dashboard and cannot read student data.",
                        ),
                    )
                }
                div("cols") {
                    div("card") {
                        h2 {
                            style = "margin-top: 0"
                            +lang.t("Rol", "Role")
                        }
                        form(action = "/admin/admins/${account.id}/role", method = FormMethod.post) {
                            field("role", lang.t("Rol", "Role")) {
                                select {
                                    id = "role"
                                    name = "role"
                                    disabled = self || account.isSupport
                                    AdminRole.entries.filter {
                                        it != AdminRole.SUPPORT || account.isSupport
                                    }.forEach { r ->
                                        option {
                                            value = r.name.lowercase()
                                            selected = r == account.role
                                            +roleName(r, lang)
                                        }
                                    }
                                }
                            }
                            if (!self && !account.isSupport) {
                                button(classes = "secondary") { +lang.t("Schimbă rolul", "Change role") }
                            }
                        }
                        p("hint") {
                            +lang.t(
                                "Cont creat ${shortTime(
                                    account.createdAt,
                                    lang,
                                )}. Ultima conectare: ${account.lastSignIn?.let {
                                    shortTime(it, lang)
                                } ?: "niciodată"}.",
                                "Created ${shortTime(
                                    account.createdAt,
                                    lang,
                                )}. Last sign-in: ${account.lastSignIn?.let {
                                    shortTime(it, lang)
                                } ?: "never"}.",
                            )
                        }
                    }
                    div("card") {
                        h2 {
                            style = "margin-top: 0"
                            +lang.t("Acces", "Access")
                        }
                        p {
                            +lang.t(
                                "Sesiuni active: ${sessions.size}. Autentificare în doi pași: ${if (account.twoStep) "pornită" else "oprită"}.",
                                "Active sessions: ${sessions.size}. Two-step sign-in: ${if (account.twoStep) "on" else "off"}.",
                            )
                        }
                        if (!self && !account.isSupport) {
                            div("form-actions") {
                                style = "margin-top: 0"
                                postButton(
                                    "/admin/admins/${account.id}/password",
                                    lang.t("Parolă temporară nouă", "New temporary password"),
                                    "secondary",
                                )
                                if (account.twoStep) {
                                    postButton(
                                        "/admin/admins/${account.id}/two-step/reset",
                                        lang.t("Resetează autentificarea în doi pași", "Reset two-step sign-in"),
                                        "secondary",
                                        confirm = lang.t(
                                            "Persoana se va conecta doar cu parola, până o pornește din nou.",
                                            "They will sign in with password only until they turn it back on.",
                                        ),
                                    )
                                }
                                if (sessions.isNotEmpty()) {
                                    postButton(
                                        "/admin/admins/${account.id}/sessions/end",
                                        lang.t("Închide sesiunile", "End sessions"),
                                        "secondary",
                                    )
                                }
                                if (account.disabled) {
                                    postButton(
                                        "/admin/admins/${account.id}/enable",
                                        lang.t("Reactivează", "Re-enable"),
                                        "secondary",
                                    )
                                } else {
                                    postButton(
                                        "/admin/admins/${account.id}/disable",
                                        lang.t("Dezactivează", "Disable"),
                                        "danger",
                                        confirm = lang.t(
                                            "Contul nu se va mai putea conecta până îl reactivezi.",
                                            "This account will not be able to sign in until you re-enable it.",
                                        ),
                                    )
                                }
                                postButton(
                                    "/admin/admins/${account.id}/delete",
                                    lang.t("Șterge contul", "Delete account"),
                                    "danger",
                                    confirm = lang.t(
                                        "Ștergi contul ${account.email}? Nu se poate anula.",
                                        "Delete account ${account.email}? This cannot be undone.",
                                    ),
                                )
                            }
                            p("hint") {
                                +lang.t(
                                    "O parolă temporară nouă închide toate sesiunile; " +
                                        "persoana își alege alta la conectare.",
                                    "A new temporary password closes all sessions; " +
                                        "the person chooses a new one on next sign-in.",
                                )
                            }
                        }
                    }
                }
                h2 { +lang.t("Ultimele autentificări", "Recent sign-ins") }
                tableCard {
                    if (logins.isEmpty()) {
                        emptyState(lang.t("Nicio autentificare înregistrată", "No sign-ins recorded"))
                    } else {
                        table {
                            thead {
                                tr {
                                    th { +lang.t("Când", "When") }
                                    th { +lang.t("Rezultat", "Result") }
                                    th { +"Browser" }
                                    th { +lang.t("Adresă", "Address") }
                                }
                            }
                            tbody {
                                logins.forEach { l ->
                                    tr {
                                        td("tnum") { +shortTime(l.at, lang) }
                                        td {
                                            span(if (l.ok) "dot ok" else "dot open")
                                            +(
                                                if (l.ok) {
                                                    lang.t(
                                                        "Reușită",
                                                        "Succeeded",
                                                    )
                                                } else {
                                                    lang.t("Parolă sau cod greșit", "Wrong password or code")
                                                }
                                                )
                                        }
                                        td { +describeAgent(l.userAgent, lang) }
                                        td("tnum") { +(formatIpAddress(l.ip) ?: "-") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Runs [change] on another account; an admin cannot lock themselves out from here. */
    fun Route.manage(
        path: String,
        change: suspend io.ktor.server.routing.RoutingContext.(Admin, AdminAccount) -> String,
    ) {
        action("/admins/{id}$path", services, Access.ACCOUNTS) { admin ->
            val lang = admin.lang
            val account = uuid(call.parameters["id"])?.let { services.admins.account(it) }
                ?: return@action call.respond(HttpStatusCode.NotFound)
            if (account.id == admin.id || account.isSupport) return@action call.respond(HttpStatusCode.Forbidden)
            val query = try {
                "msg=${change(admin, account).encodeURLParameter()}"
            } catch (e: AdminFormError) {
                "err=${translateAdminError(e.message.orEmpty(), lang).encodeURLParameter()}"
            }
            val back = if (path == "/delete" &&
                query.startsWith("msg")
            ) {
                "/admin/admins"
            } else {
                "/admin/admins/${account.id}"
            }
            call.respondRedirect("$back?$query")
        }
    }

    manage("/role") { admin, account ->
        val role = roleFrom(call.receiveParameters()["role"])
        services.admins.setRole(account.id, role)
        services.audit.record(
            admin,
            AuditCategory.ACCOUNTS,
            "a schimbat rolul lui ${account.email} în ${roleName(role).lowercase()}",
        )
        admin.lang.t("Rolul a fost schimbat.", "Role updated.")
    }
    manage("/disable") { admin, account ->
        services.admins.setDisabled(account.id, true)
        services.audit.record(admin, AuditCategory.ACCOUNTS, "a dezactivat contul ${account.email}")
        admin.lang.t("Contul a fost dezactivat și sesiunile lui s-au închis.", "Account disabled and sessions ended.")
    }
    manage("/enable") { admin, account ->
        services.admins.setDisabled(account.id, false)
        services.audit.record(admin, AuditCategory.ACCOUNTS, "a reactivat contul ${account.email}")
        admin.lang.t("Contul a fost reactivat.", "Account re-enabled.")
    }
    manage("/two-step/reset") { admin, account ->
        services.admins.disableTotp(account.id, password = null)
        services.audit.record(
            admin,
            AuditCategory.ACCOUNTS,
            "a resetat autentificarea în doi pași pentru ${account.email}",
        )
        admin.lang.t(
            "Autentificarea în doi pași a fost oprită pentru acest cont.",
            "Two-step sign-in reset for this account.",
        )
    }
    manage("/sessions/end") { admin, account ->
        val ended = services.admins.endSessions(account.id)
        services.audit.record(admin, AuditCategory.ACCOUNTS, "a închis sesiunile lui ${account.email}")
        val lang = admin.lang
        lang.t(
            "$ended ${plural(ended, "sesiune închisă", "sesiuni închise")}.",
            "$ended ${plural(ended, "sesiune închisă", "sesiuni închise", "session", "sessions", lang)} ended.",
        )
    }
    manage("/delete") { admin, account ->
        services.admins.delete(account.id)
        services.audit.record(admin, AuditCategory.ACCOUNTS, "a șters contul ${account.email}")
        admin.lang.t("Contul ${account.email} a fost șters.", "Account ${account.email} deleted.")
    }
    action("/admins/{id}/password", services, Access.ACCOUNTS) { admin ->
        val account = uuid(call.parameters["id"])?.let { services.admins.account(it) }
            ?: return@action call.respond(HttpStatusCode.NotFound)
        if (account.id == admin.id || account.isSupport) return@action call.respond(HttpStatusCode.Forbidden)
        val password = services.admins.resetPassword(account.id)
        services.audit.record(admin, AuditCategory.ACCOUNTS, "a dat o parolă temporară nouă lui ${account.email}")
        call.respondHtml { temporaryPasswordPage(admin, account.email, password, created = false) }
    }
}

private fun FlowContent.postButton(action: String, label: String, kind: String, confirm: String? = null) {
    form(action = action, method = FormMethod.post, classes = "inline") {
        if (confirm != null) askFirst(confirm)
        button(classes = kind) { +label }
    }
}

private fun HTML.temporaryPasswordPage(admin: Admin, email: String, password: String, created: Boolean) {
    val lang = admin.lang
    adminPage(
        if (created) lang.t("Cont creat", "Account created") else lang.t("Parolă temporară", "Temporary password"),
        admin,
        Section.ADMINS,
        context = { a(href = "/admin/admins") { +lang.t("Administratori", "Admins") } },
    ) {
        div("card") {
            p {
                +if (created) {
                    lang.t("Contul $email a fost creat. ", "Account $email created. ")
                } else {
                    lang.t(
                        "Parola lui $email a fost înlocuită și sesiunile lui s-au închis. ",
                        "Password for $email has been replaced and its sessions were closed. ",
                    )
                }
                +lang.t(
                    "Dă-i persoanei parola temporară de mai jos pe o cale sigură: " +
                        "în persoană sau la telefon, nu în același email cu adresa.",
                    "Share the temporary password below through a separate channel: " +
                        "in person or by phone, not in the same email as the account address.",
                )
            }
            p("secret tnum") { +password }
            p("hint") {
                +lang.t(
                    "Parola nu mai apare după ce pleci de pe pagină. La conectare, panoul îi cere o parolă nouă.",
                    "This password will not be shown again once you leave this page. On sign-in, the dashboard asks for a new password.",
                )
            }
            div("form-actions") { a(href = "/admin/admins", classes = "btn") { +lang.t("Gata", "Done") } }
        }
    }
}

/** The log of changes, for administrators. */
internal fun Route.auditRoutes(services: Services) {
    page("/audit", services, Access.SERVER) { admin ->
        val lang = admin.lang
        // IT sees only what the server itself wrote; support sees everything but the student
        // category, which carries student emails (AGENTS.md, section 1); admins see all.
        val systemOnly = admin.role == AdminRole.IT
        val hideStudents = admin.role == AdminRole.SUPPORT
        val categories = when {
            systemOnly -> listOf(AuditCategory.SYSTEM)
            hideStudents -> AuditCategory.entries.filter { it != AuditCategory.STUDENTS }
            else -> AuditCategory.entries
        }
        val category = when {
            systemOnly -> AuditCategory.SYSTEM
            else -> categories.firstOrNull { it.name.lowercase() == call.parameters["category"] }
        }
        val who = call.parameters["who"]?.takeIf { it.isNotBlank() && !systemOnly }
        val filter = AuditFilter(
            category,
            who,
            call.parameters["q"].orEmpty(),
            excludeCategory = if (hideStudents && category == null) AuditCategory.STUDENTS else null,
        )
        val paging = call.parameters.paging(services.audit.count(filter), defaultSize = 25)
        val entries = services.audit.page(filter, paging.offset, paging.size)
        val authors = if (systemOnly) emptyList() else services.audit.authors()
        call.respondHtml {
            adminPage(
                lang.t("Jurnal", "Audit log"),
                admin,
                Section.AUDIT,
                context = {
                    +lang.t(
                        "Cine a schimbat ce și când. Intrările nu pot fi modificate sau șterse din panou.",
                        "Who changed what and when. Entries cannot be edited or deleted from the dashboard.",
                    )
                },
            ) {
                tableCard(
                    filters = {
                        form(action = "/admin/audit", method = FormMethod.get, classes = "filters") {
                            searchInput(name = "q") {
                                value = filter.text
                                placeholder = lang.t("Caută în jurnal", "Search audit log")
                                attributes["aria-label"] = lang.t("Caută în jurnal", "Search audit log")
                            }
                            select {
                                name = "category"
                                attributes["aria-label"] = lang.t("Categorie", "Category")
                                if (!systemOnly) {
                                    option {
                                        value = ""
                                        +lang.t("Toate categoriile", "All categories")
                                    }
                                }
                                categories.forEach { c ->
                                    option {
                                        value = c.name.lowercase()
                                        selected = c == category
                                        +auditCategoryLabel(c, lang)
                                    }
                                }
                            }
                            if (!systemOnly) {
                                select {
                                    name = "who"
                                    attributes["aria-label"] = lang.t("Cine", "Author")
                                    option {
                                        value = ""
                                        +lang.t("Toți", "All")
                                    }
                                    authors.forEach { e ->
                                        option {
                                            value = e
                                            selected = e == filter.adminEmail
                                            +e
                                        }
                                    }
                                }
                            }
                            button(classes = "secondary") { +lang.t("Filtrează", "Filter") }
                        }
                    },
                    footer = { pager(paging, "/admin/audit", call.request.queryParameters, lang) },
                ) {
                    if (entries.isEmpty()) {
                        emptyState(
                            lang.t("Nicio intrare", "No entries"),
                            lang.t(
                                "Jurnalul începe cu prima modificare făcută după actualizarea panoului.",
                                "Entries start appearing once changes are made in the dashboard.",
                            ),
                        )
                    } else {
                        table {
                            thead {
                                tr {
                                    th { +lang.t("Când", "When") }
                                    th { +lang.t("Cine", "Who") }
                                    th { +lang.t("Ce", "What") }
                                    th { +lang.t("Categorie", "Category") }
                                }
                            }
                            tbody {
                                entries.forEach { e ->
                                    tr {
                                        td("tnum") {
                                            style = "white-space: nowrap"
                                            +shortTime(e.at, lang)
                                        }
                                        td { +e.adminEmail }
                                        td { +e.summary }
                                        td { span("tag") { +auditCategoryLabel(e.category, lang) } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun FlowContent.twoStepPolicy(policyOn: Boolean, selfHasTwoStep: Boolean, without: Int, lang: AdminLang) {
    form(action = "/admin/admins/two-step-policy", method = FormMethod.post, classes = "card") {
        h2 {
            style = "margin-top: 0"
            +lang.t("Autentificare în doi pași pentru toate conturile", "Two-step sign-in for all accounts")
        }
        if (policyOn) {
            p {
                span("dot ok")
                +lang.t(
                    "Obligatorie. Un cont fără ea ajunge, după parolă, la pagina unde o pornește, și nu o poate opri.",
                    "Required. Accounts without it are sent to two-step setup after sign-in and cannot turn it off.",
                )
            }
            if (without > 0) {
                p("hint") {
                    +lang.t(
                        "$without ${plural(without, "cont activ nu a", "conturi active nu au")} pornit-o încă.",
                        "$without active ${plural(
                            without,
                            "cont activ nu a",
                            "conturi active nu au",
                            "account has",
                            "accounts have",
                            lang,
                        )} not enabled it yet.",
                    )
                }
            }
            hiddenInput(name = "required") { value = "false" }
            button(classes = "secondary") { +lang.t("Nu o mai cere", "Make optional") }
        } else {
            p {
                span("dot")
                +lang.t(
                    "Opțională. Fiecare o pornește din Contul meu.",
                    "Optional. Each admin can turn it on from My account.",
                )
            }
            hiddenInput(name = "required") { value = "true" }
            if (selfHasTwoStep) {
                button { +lang.t("Cere-o pentru toate conturile", "Require for all accounts") }
            } else {
                p("hint") {
                    +lang.t(
                        "Ca s-o poți cere pentru toți, pornește-o întâi pentru contul tău, din Contul meu.",
                        "To require it for everyone, enable it on your own account first under My account.",
                    )
                }
            }
        }
    }
}

/** A role from a form; support is never assignable, and anything unknown is the least, editor. */
private fun roleFrom(value: String?) =
    AdminRole.entries.firstOrNull { it != AdminRole.SUPPORT && it.name.lowercase() == value } ?: AdminRole.EDITOR
