package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.gembaDataStore: DataStore<Preferences> by preferencesDataStore(name = "gemba_session")

data class SessionState(
    val signedInStaffNumber: String? = null,
    val staffId: String? = null,
    val authToken: String? = null,
    val sessionExpiresAtMillis: Long = 0L,
    val viewAsRole: String? = null, // Owner prototype testing switcher
    val simulateOffline: Boolean = false,
    val lastRouteBeforeExpiry: String? = null,
)

class SessionPreferences(private val context: Context) {
    private object Keys {
        val STAFF_NUMBER = stringPreferencesKey("staff_number")
        val STAFF_ID = stringPreferencesKey("staff_id")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val SESSION_EXPIRES = longPreferencesKey("session_expires")
        val VIEW_AS_ROLE = stringPreferencesKey("view_as_role")
        val SIMULATE_OFFLINE = booleanPreferencesKey("simulate_offline")
        val LAST_ROUTE = stringPreferencesKey("last_route")
    }

    val sessionFlow: Flow<SessionState> = context.gembaDataStore.data.map { prefs ->
        SessionState(
            signedInStaffNumber = prefs[Keys.STAFF_NUMBER],
            staffId = prefs[Keys.STAFF_ID],
            authToken = prefs[Keys.AUTH_TOKEN],
            sessionExpiresAtMillis = prefs[Keys.SESSION_EXPIRES] ?: 0L,
            viewAsRole = prefs[Keys.VIEW_AS_ROLE],
            simulateOffline = prefs[Keys.SIMULATE_OFFLINE] ?: false,
            lastRouteBeforeExpiry = prefs[Keys.LAST_ROUTE],
        )
    }

    suspend fun saveSession(
        staffNumber: String,
        staffId: String? = null,
        authToken: String? = null,
        expiresAtMillis: Long? = null,
        ttlMillis: Long = 12 * 60 * 60_000L,
        preserveViewAs: Boolean = false,
    ) {
        val expires = expiresAtMillis ?: (System.currentTimeMillis() + ttlMillis)
        context.gembaDataStore.edit { prefs ->
            prefs[Keys.STAFF_NUMBER] = staffNumber
            if (!staffId.isNullOrBlank()) prefs[Keys.STAFF_ID] = staffId else prefs.remove(Keys.STAFF_ID)
            if (!authToken.isNullOrBlank()) prefs[Keys.AUTH_TOKEN] = authToken else prefs.remove(Keys.AUTH_TOKEN)
            prefs[Keys.SESSION_EXPIRES] = expires
            if (!preserveViewAs) prefs.remove(Keys.VIEW_AS_ROLE)
        }
    }

    suspend fun setViewAsRole(roleName: String?) {
        context.gembaDataStore.edit { prefs ->
            if (roleName == null) prefs.remove(Keys.VIEW_AS_ROLE)
            else prefs[Keys.VIEW_AS_ROLE] = roleName
        }
    }

    suspend fun setSimulateOffline(offline: Boolean) {
        context.gembaDataStore.edit { prefs ->
            prefs[Keys.SIMULATE_OFFLINE] = offline
        }
    }

    suspend fun saveLastRoute(route: String?) {
        context.gembaDataStore.edit { prefs ->
            if (route == null) prefs.remove(Keys.LAST_ROUTE)
            else prefs[Keys.LAST_ROUTE] = route
        }
    }

    suspend fun clearSession(preserveLastRoute: String? = null) {
        context.gembaDataStore.edit { prefs ->
            prefs.remove(Keys.STAFF_NUMBER)
            prefs.remove(Keys.STAFF_ID)
            prefs.remove(Keys.AUTH_TOKEN)
            prefs.remove(Keys.SESSION_EXPIRES)
            prefs.remove(Keys.VIEW_AS_ROLE)
            if (preserveLastRoute != null) prefs[Keys.LAST_ROUTE] = preserveLastRoute
            else prefs.remove(Keys.LAST_ROUTE)
        }
    }
}
