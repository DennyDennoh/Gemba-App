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
    val sessionExpiresAtMillis: Long = 0L,
    val viewAsRole: String? = null, // Owner prototype testing switcher
    val simulateOffline: Boolean = false,
    val lastRouteBeforeExpiry: String? = null,
)

class SessionPreferences(private val context: Context) {
    private object Keys {
        val STAFF_NUMBER = stringPreferencesKey("staff_number")
        val SESSION_EXPIRES = longPreferencesKey("session_expires")
        val VIEW_AS_ROLE = stringPreferencesKey("view_as_role")
        val SIMULATE_OFFLINE = booleanPreferencesKey("simulate_offline")
        val LAST_ROUTE = stringPreferencesKey("last_route")
    }

    val sessionFlow: Flow<SessionState> = context.gembaDataStore.data.map { prefs ->
        SessionState(
            signedInStaffNumber = prefs[Keys.STAFF_NUMBER],
            sessionExpiresAtMillis = prefs[Keys.SESSION_EXPIRES] ?: 0L,
            viewAsRole = prefs[Keys.VIEW_AS_ROLE],
            simulateOffline = prefs[Keys.SIMULATE_OFFLINE] ?: false,
            lastRouteBeforeExpiry = prefs[Keys.LAST_ROUTE],
        )
    }

    suspend fun saveSession(staffNumber: String, ttlMillis: Long = 12 * 60 * 60_000L) {
        val expires = System.currentTimeMillis() + ttlMillis
        context.gembaDataStore.edit { prefs ->
            prefs[Keys.STAFF_NUMBER] = staffNumber
            prefs[Keys.SESSION_EXPIRES] = expires
            prefs.remove(Keys.VIEW_AS_ROLE)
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
            prefs.remove(Keys.SESSION_EXPIRES)
            prefs.remove(Keys.VIEW_AS_ROLE)
            if (preserveLastRoute != null) prefs[Keys.LAST_ROUTE] = preserveLastRoute
            else prefs.remove(Keys.LAST_ROUTE)
        }
    }
}
