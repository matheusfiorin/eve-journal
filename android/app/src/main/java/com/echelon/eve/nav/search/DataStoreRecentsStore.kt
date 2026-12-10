package com.echelon.eve.nav.search

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

// Its own file, not "echelon-prefs": the search owns this data and core.data.Prefs stays as it is.
// A damaged file is replaced with an empty one: losing five recents is better than a search that throws on every pick.
private val Context.searchStore: DataStore<Preferences> by preferencesDataStore(
    "echelon-search",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** The recents on the device. A file that can't be read or written shows no recents rather than breaking the search. */
class DataStoreRecentsStore(context: Context) : RecentsStore {
    private val store = context.applicationContext.searchStore
    private val key = stringPreferencesKey("recents")
    override val recents: Flow<List<String>> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { RecentsText.decode(it[key]) }
    override suspend fun remember(id: String) {
        if (!RecentsText.keeps(id)) return
        try {
            store.edit { it[key] = RecentsText.encode(Search.remember(RecentsText.decode(it[key]), id)) }
        } catch (_: IOException) {
        }
    }
    override suspend fun clear() {
        try {
            store.edit { it.remove(key) }
        } catch (_: IOException) {
        }
    }
}
