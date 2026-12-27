// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.data

import android.content.Context
import android.util.Log
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import io.ktor.client.engine.okhttp.OkHttp
import net.mehstudios.etimetable.android.BuildConfig
import net.mehstudios.etimetable.android.widget.WidgetUpdates
import net.mehstudios.etimetable.api.ApiClient
import net.mehstudios.etimetable.api.PushPlatform
import net.mehstudios.etimetable.app.AppRepository
import net.mehstudios.etimetable.app.ServerAddressStore
import net.mehstudios.etimetable.app.imageUrl
import net.mehstudios.etimetable.store.createLocalStore
import net.mehstudios.etimetable.sync.Sync
import okio.Path.Companion.toOkioPath

/** The objects the whole app shares, created once by the Application. */
class AppContainer(context: Context) {
    val store = createLocalStore(context)
    val connectivity = Connectivity(context)
    val address: ServerAddressStore = ServerAddressStore(
        SharedAddressPrefs(context),
        BuildConfig.API_BASE_URL,
        BuildConfig.VERSION_NAME,
        isOnline = { connectivity.online.value },
        log = ::logWarning,
    ) { api.healthAt(it) }
    private val api: ApiClient = ApiClient(OkHttp.create()) { address.current }
    val alerts = InAppAlerts()

    /** Pictures of events: in memory, and up to 100 MB on disk so they show offline. */
    val images: ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory()) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        .diskCache {
            DiskCache.Builder().directory(context.cacheDir.resolve("event-images").toOkioPath())
                .maxSizeBytes(100L * 1024 * 1024).build()
        }
        .build()
    val repository = AppRepository(
        store,
        api,
        Sync(api, store),
        DataStoreSession(context),
        pushToken = Push::token,
        pushPlatform = PushPlatform.ANDROID,
        notifications = AnnouncementNotifications.posted(context),
        checkAddress = address::checkIfDue,
        tryFailover = address::tryFailover,
        prefetchImages = { paths ->
            paths.forEach { images.enqueue(ImageRequest.Builder(context).data(imageUrl(it)).build()) }
        },
        log = ::logWarning,
    ) {
        // the home screen widgets show the same timetable
        WidgetUpdates.refresh(context.applicationContext)
    }
}

private fun logWarning(message: String, cause: Throwable?) {
    Log.w("eTimetable", message, cause)
}
