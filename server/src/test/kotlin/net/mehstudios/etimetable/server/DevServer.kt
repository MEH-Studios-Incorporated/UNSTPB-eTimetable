// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalTime
import net.mehstudios.etimetable.api.PushPlatform
import net.mehstudios.etimetable.model.ActionButton
import net.mehstudios.etimetable.model.ActivityType
import net.mehstudios.etimetable.model.Dataset
import net.mehstudios.etimetable.model.FormField
import net.mehstudios.etimetable.model.FormFieldKinds
import net.mehstudios.etimetable.model.PollOption
import net.mehstudios.etimetable.model.PostAttachments
import net.mehstudios.etimetable.model.PostForm
import net.mehstudios.etimetable.model.PostImage
import net.mehstudios.etimetable.model.PostPoll
import net.mehstudios.etimetable.server.db.migrate
import net.mehstudios.etimetable.server.events.EventFields
import net.mehstudios.etimetable.server.events.EventImages
import net.mehstudios.etimetable.server.push.ApnsKey
import net.mehstudios.etimetable.server.push.FcmSender
import net.mehstudios.etimetable.server.timetable.TimetableSheet
import java.awt.Color
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/**
 * The development server (`./gradlew :server:runDev`): PostgreSQL runs
 * embedded with its data in server/build/dev-postgres, and an empty
 * database gets the sample semester, announcements, events and a dashboard
 * account (DEV_ADMIN_EMAIL, DEV_ADMIN_PASSWORD). When build/faima-timetable.csv
 * exists (tools/faima-timetable/update.sh), FAIMA's real timetable replaces
 * the sample one on every start.
 */
const val DEV_ADMIN_EMAIL = "admin@etimetable.test"
const val DEV_ADMIN_PASSWORD = "parola-dev"

/** The sample with a seminar over the Microeconomie course, so an Erasmus student can pick a clash. */
private fun withOverlap(sample: Dataset): Dataset {
    val course = sample.activitiesById.getValue("micro-c")
    val seminar = course.copy(
        id = "micro-s-1542",
        type = ActivityType.SEMINAR,
        slot = course.slot.copy(start = LocalTime(9, 0), end = LocalTime(11, 0)),
        professorId = null,
        roomId = null,
        audience = sample.activitiesById.getValue("mkt-p-1542").audience,
    )
    return sample.copy(activities = sample.activities + seminar)
}

fun main() {
    // A second instance (for example a test run next to your own) needs its own folder and port.
    val env = System.getenv()
    val postgres = EmbeddedPostgres.builder()
        .setDataDirectory(File(env["ETT_DEV_DB_DIR"] ?: "build/dev-postgres"))
        .setCleanDataDirectory(false)
        .setPort(env["ETT_DEV_DB_PORT"]?.toIntOrNull() ?: 54329)
        // the first start creates the data folder, which can take a while
        .setPGStartupWait(java.time.Duration.ofSeconds(60))
        .start()
    Runtime.getRuntime().addShutdownHook(Thread { postgres.close() })

    val db = postgres.postgresDatabase
    migrate(db)
    // push is on when ETT_FCM_SERVICE_ACCOUNT is set, as on a real deployment
    val senders = pushSenders(env["ETT_FCM_SERVICE_ACCOUNT"], ApnsKey.fromSettings(env))
    // as main() sets them up, so the Server page and Administratori show what a real install does
    val setup = ServerSetup(pushProject = (senders[PushPlatform.ANDROID] as? FcmSender)?.projectId)
    val services = Services(db, senders, googleClockCheck(), setup)
    runBlocking {
        if (services.admins.bootstrap(DEV_ADMIN_EMAIL, DEV_ADMIN_PASSWORD)) {
            println("Dashboard: http://localhost:8080/admin, $DEV_ADMIN_EMAIL / $DEV_ADMIN_PASSWORD")
        }
        services.admins.ensureSupportAccount()
        val faima = File("build/faima-timetable.csv")
        if (faima.exists()) {
            // FAIMA's real timetable from tools/faima-timetable/update.sh, on the sample calendar
            val result = TimetableSheet.import(faima.readText(), sampleDataset().semester)
            val dataset = result.dataset
            if (dataset == null) {
                println("faima-timetable.csv not imported:\n  " + result.errors.joinToString("\n  "))
            } else {
                services.datasets.replace(dataset, makeCurrent = true)
                println(
                    "Imported FAIMA's timetable: ${dataset.activities.size} activities, ${dataset.groups.size} groups, ${result.warnings.size} double bookings",
                )
            }
        }
        if (services.datasets.current() == null) {
            services.datasets.replace(withOverlap(sampleDataset()), makeCurrent = true)
            services.announcements.publish(
                "Orarul semestrului 1 este publicat",
                "Verificați grupa și subgrupa din profil.",
                "Secretariat",
                pinned = true,
            )
            services.announcements.publish(
                "Laboratorul de Managementul calității se mută",
                "Începând cu 4 noiembrie, laboratoarele se țin în BN 212 a.",
                "Prodecanat",
            )
            publishSamplePosts(services)
            println("Development database filled with the sample semester")
        }
    }
    val port = System.getenv("ETT_PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0") { module(services) }.start(wait = true)
}

/** A post with everything the dashboard can attach, an event to come and a past one. */
private suspend fun publishSamplePosts(services: Services) {
    val now = Clock.System.now()

    suspend fun picture(width: Int, height: Int, color: Color): String {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            paint = GradientPaint(0f, 0f, color, width.toFloat(), height.toFloat(), Color(0x292929))
            fillRect(0, 0, width, height)
            dispose()
        }
        val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        return services.events.stage(EventImages.process(bytes))
    }

    fun path(hash: String) = "/api/v1/images/$hash.jpg"
    services.announcements.publish(
        "Alege data vizitei la fabrică",
        "Mergem în **noiembrie**. Aveți nevoie de:\n- carnetul de student\n- *încălțăminte închisă*\n\n" +
            "Detalii pe [pagina facultății](https://www.faima.upb.ro).",
        "Secretariat",
        attachments = PostAttachments(
            images = listOf(
                PostImage(path(picture(1200, 800, Color(0x1D6FA5))), 1.5f, "Hala de producție"),
                PostImage(path(picture(800, 1000, Color(0x3F7A4F))), 0.8f),
            ),
            buttons = listOf(ActionButton("Programul vizitei", "https://www.faima.upb.ro", primary = true)),
            poll = PostPoll(
                "sample-poll",
                "Când preferați?",
                listOf(PollOption("tue", "Marți"), PollOption("thu", "Joi")),
                showResults = true,
            ),
            form = PostForm(
                "sample-form",
                "Înscriere",
                fields = listOf(
                    FormField("name", "Numele pe legitimație", FormFieldKinds.SHORT_TEXT, required = true),
                    FormField("bus", "Autocarul", FormFieldKinds.SINGLE_CHOICE, options = listOf("Dimineața", "Prânz")),
                ),
            ),
        ),
    )
    services.events.publish(
        EventFields(
            "Ziua carierei",
            "Companiile vin **la facultate**.",
            "Aula BN",
            "https://www.faima.upb.ro",
            now + 10.days,
            now + 10.days + 3.hours,
        ),
        picture(1200, 900, Color(0x7A4C7F)),
    )
    services.events.publish(
        EventFields("Balul bobocilor", "", "Sala Polivalentă", null, now - 10.days, null),
        picture(900, 1200, Color(0xA84B3A)),
    )
}
