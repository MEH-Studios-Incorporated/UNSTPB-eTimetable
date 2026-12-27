// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.app

import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import net.mehstudios.etimetable.api.ApiClient
import net.mehstudios.etimetable.api.PushPlatform
import net.mehstudios.etimetable.store.createLocalStore
import net.mehstudios.etimetable.sync.Sync
import platform.Foundation.NSLog
import platform.Foundation.NSNumber
import platform.Foundation.NSUserDefaults

/**
 * The objects the whole iOS app shares, created once by the Swift app. [pushToken] is null
 * until Apple has given the phone one.
 */
class IosApp(
    builtAddress: String,
    appVersion: String,
    session: SessionStore,
    isOnline: () -> Boolean,
    pushToken: () -> String?,
    notifications: PostedNotifications,
) {
    private val scope: CoroutineScope = MainScope()
    private val store = createLocalStore()
    val address: ServerAddressStore = ServerAddressStore(
        DefaultsAddressPrefs(),
        builtAddress,
        appVersion,
        isOnline = isOnline,
        log = ::logWarning,
    ) { api.healthAt(it) }
    private val api: ApiClient = ApiClient(Darwin.create()) { address.current }
    val repository = AppRepository(
        store,
        api,
        Sync(api, store),
        session,
        pushToken = { pushToken() },
        pushPlatform = PushPlatform.IOS,
        checkAddress = address::checkIfDue,
        tryFailover = address::tryFailover,
        notifications = notifications,
        log = ::logWarning,
    )

    // Swift cannot collect a flow; these call back on the main thread, first with the value now

    fun watchState(onChange: (AppState) -> Unit) = watch(repository.state, onChange)

    fun watchTooOld(onChange: (Boolean) -> Unit) = watch(address.tooOld, onChange)

    /** Null until the server has said whether it can send password reset emails. */
    fun watchPasswordReset(onChange: (Boolean?) -> Unit) = watch(address.passwordResetEnabled, onChange)

    private fun <T> watch(flow: Flow<T>, onChange: (T) -> Unit) {
        scope.launch { flow.collect { onChange(it) } }
    }

    /** Null when the server could not say; Swift cannot catch what [ServerAddressStore] might throw. */
    suspend fun refreshPasswordReset(): Boolean? = runCatching { address.refreshCapabilities() }.getOrNull()
}

private fun logWarning(message: String, cause: Throwable?) {
    // as the format itself: Kotlin hands a C function its other strings as char*, and %@ crashes on one
    NSLog((if (cause == null) message else "$message: $cause").replace("%", "%%"))
}

private class DefaultsAddressPrefs : AddressPrefs {
    private val defaults = NSUserDefaults.standardUserDefaults

    private fun name(key: String) = "server_address.$key"

    override fun string(key: String): String? = defaults.stringForKey(name(key))

    override fun long(key: String): Long? = (defaults.objectForKey(name(key)) as? NSNumber)?.longLongValue

    override fun boolean(key: String): Boolean? = (defaults.objectForKey(name(key)) as? NSNumber)?.boolValue

    override fun put(key: String, value: String?) = defaults.setObject(value, name(key))

    override fun put(key: String, value: Long) = defaults.setObject(NSNumber(longLong = value), name(key))

    override fun put(key: String, value: Boolean) = defaults.setBool(value, name(key))
}
