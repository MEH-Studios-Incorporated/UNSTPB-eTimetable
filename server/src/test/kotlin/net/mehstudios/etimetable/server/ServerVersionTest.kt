// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import net.mehstudios.etimetable.api.AppJson
import net.mehstudios.etimetable.api.Health
import net.mehstudios.etimetable.server.admin.AuditCategory
import net.mehstudios.etimetable.server.admin.AuditFilter
import kotlin.test.Test
import kotlin.test.assertEquals

class ServerVersionTest {
    private fun Services.systemLog(): List<String> = runBlocking {
        audit.page(AuditFilter(category = AuditCategory.SYSTEM), 0, 50).map {
            "${it.adminEmail}: ${it.summary}"
        }.reversed()
    }

    @Test
    fun updatesAndRollbacksGoToTheAuditLogAndRestartsDoNot() {
        val services = Services(TestPostgres.freshDatabase())
        recordVersion(services, "0.0.1")
        recordVersion(services, "0.0.1")
        recordVersion(services, "0.0.2")
        recordVersion(services, "0.0.10")
        recordVersion(services, "0.0.2")
        recordVersion(services, "dev")
        assertEquals(
            listOf(
                "eTimetable: Serverul rulează versiunea 0.0.1",
                "eTimetable: Serverul a fost actualizat de la versiunea 0.0.1 la 0.0.2",
                "eTimetable: Serverul a fost actualizat de la versiunea 0.0.2 la 0.0.10",
                "eTimetable: Serverul a revenit de la versiunea 0.0.10 la 0.0.2",
            ),
            services.systemLog(),
        )
    }

    @Test
    fun aFailedUpdateSaysWhatFailedAndWhichVersionStayed() {
        assertEquals(
            "Actualizarea la versiunea 0.0.3 nu a pornit; serverul a rămas la versiunea 0.0.2",
            updateFailedNote("0.0.3", "0.0.2", "start"),
        )
        assertEquals(
            "Actualizarea la versiunea 0.0.3 nu s-a putut construi; serverul a rămas la versiunea 0.0.2",
            updateFailedNote("0.0.3", "0.0.2", "build"),
        )
    }

    @Test
    fun healthNamesTheOldestAppThatWorks() = testApplication {
        val services = Services(TestPostgres.freshDatabase())
        application { module(services) }
        val client = createClient { install(ContentNegotiation) { json(AppJson) } }
        assertEquals(MIN_APP_VERSION, client.get("/api/v1/health").body<Health>().minAppVersion)
    }
}
