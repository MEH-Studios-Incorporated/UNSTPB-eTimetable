// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.app

// What the shared code needs from the phone; each app implements these with its platform's storage.

/** The student's session token, in the app's private storage. */
interface SessionStore {
    suspend fun token(): String?

    suspend fun email(): String?

    /** Whether the student ticked "remember me"; otherwise the session ends when the app is closed. */
    suspend fun remember(): Boolean

    suspend fun save(token: String, email: String, remember: Boolean)

    /** The push token the server has for this session, so it is sent only when it changes. */
    suspend fun pushToken(): String?

    suspend fun savePushToken(token: String)

    /**
     * A session that ended on the phone but not yet on the server, as after signing out
     * offline. Ending it there also removes this phone's push token.
     */
    suspend fun endedSession(): String?

    suspend fun forgetEndedSession()

    /** Forgets the session; [ended] is kept for [endedSession] when the server still has it. */
    suspend fun clear(ended: String?)
}

/** Where [ServerAddressStore] keeps what it learned. Every read gives null for a key never written. */
interface AddressPrefs {
    fun string(key: String): String?

    fun long(key: String): Long?

    fun boolean(key: String): Boolean?

    /** Null removes the key. */
    fun put(key: String, value: String?)

    fun put(key: String, value: Long)

    fun put(key: String, value: Boolean)
}

/** Removes announcement notifications once the app has shown what they said. */
interface PostedNotifications {
    fun cancel(id: String)

    fun cancelAll()

    /** For a repository without a phone around it, as in tests. */
    object None : PostedNotifications {
        override fun cancel(id: String) = Unit

        override fun cancelAll() = Unit
    }
}
