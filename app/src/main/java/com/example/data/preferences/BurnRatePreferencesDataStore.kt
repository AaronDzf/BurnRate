package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AccountType
import com.example.domain.model.RoadPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.burnRateDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "burnrate_preferences"
)

class BurnRatePreferencesDataStore(context: Context) {
    private val dataStore = context.applicationContext.burnRateDataStore

    private object Keys {
        val ACCOUNT_TYPE = stringPreferencesKey("account_type")
        val AVOID_TOLLS = booleanPreferencesKey("avoid_tolls")
        val AVOID_HIGHWAYS = booleanPreferencesKey("avoid_highways")
        val AVOID_FERRIES = booleanPreferencesKey("avoid_ferries")
    }

    /**
     * Null until the user completes the initial "Are you? -> an Individual / a business/group" prompt.
     */
    val selectedAccountType: Flow<AccountType?> = dataStore.data.map { prefs ->
        val raw = prefs[Keys.ACCOUNT_TYPE]
        enumValues<AccountType>().firstOrNull { it.name == raw }
    }

    val roadPreferences: Flow<RoadPreferences> = dataStore.data.map { prefs ->
        RoadPreferences(
            avoidTolls = prefs[Keys.AVOID_TOLLS] ?: false,
            avoidHighways = prefs[Keys.AVOID_HIGHWAYS] ?: false,
            avoidFerries = prefs[Keys.AVOID_FERRIES] ?: false
        )
    }

    suspend fun saveAccountType(accountType: AccountType) {
        dataStore.edit { prefs ->
            prefs[Keys.ACCOUNT_TYPE] = accountType.name
        }
    }

    suspend fun saveRoadPreferences(roadPrefs: RoadPreferences) {
        dataStore.edit { prefs ->
            prefs[Keys.AVOID_TOLLS] = roadPrefs.avoidTolls
            prefs[Keys.AVOID_HIGHWAYS] = roadPrefs.avoidHighways
            prefs[Keys.AVOID_FERRIES] = roadPrefs.avoidFerries
        }
    }
}
