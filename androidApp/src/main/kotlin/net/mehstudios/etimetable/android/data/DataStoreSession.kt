// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import net.mehstudios.etimetable.app.SessionStore

private val Context.sessionData by preferencesDataStore("session")
private val TOKEN = stringPreferencesKey("token")
private val EMAIL = stringPreferencesKey("email")
private val REMEMBER = booleanPreferencesKey("remember")
private val PUSH_TOKEN = stringPreferencesKey("push_token")
private val ENDED_SESSION = stringPreferencesKey("ended_session")

/** The session, in the app's private storage. */
class DataStoreSession(private val context: Context) : SessionStore {
    override suspend fun token(): String? = context.sessionData.data.map { it[TOKEN] }.first()

    override suspend fun email(): String? = context.sessionData.data.map { it[EMAIL] }.first()

    override suspend fun remember(): Boolean = context.sessionData.data.map { it[REMEMBER] ?: false }.first()

    override suspend fun save(token: String, email: String, remember: Boolean) {
        context.sessionData.edit {
            it[TOKEN] = token
            it[EMAIL] = email
            it[REMEMBER] = remember
        }
    }

    override suspend fun pushToken(): String? = context.sessionData.data.map { it[PUSH_TOKEN] }.first()

    override suspend fun savePushToken(token: String) {
        context.sessionData.edit { it[PUSH_TOKEN] = token }
    }

    override suspend fun endedSession(): String? = context.sessionData.data.map { it[ENDED_SESSION] }.first()

    override suspend fun forgetEndedSession() {
        context.sessionData.edit { it.remove(ENDED_SESSION) }
    }

    override suspend fun clear(ended: String?) {
        context.sessionData.edit {
            it.clear()
            if (ended != null) it[ENDED_SESSION] = ended
        }
    }
}
