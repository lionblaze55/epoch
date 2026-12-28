package app.epoch.budget.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.epoch.budget.core.Ledger
import kotlinx.coroutines.flow.first

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "epoch_settings")

/** The settings kept on this phone only: which folder, your name, this device's id, and display choices. Nothing here is synced. */
data class AppSettings(
    val treeUri: String?,
    val deviceId: String,
    val author: String,
    val privacy: Boolean,
    /** People added on this device before they have any spending in the logs. */
    val extraPeople: List<String> = emptyList(),
    /** How the category cards on Insights are ordered (a CatSort name). */
    val catSort: String = "PLAN",
    /** Ask GitHub for a newer version when the app starts (the app's only network request). */
    val updateCheck: Boolean = true,
    /** Show a popup when a newer version is found; turned off by "Don't show again". */
    val updatePopup: Boolean = true,
    /** Insights opens on the Year view instead of the month. */
    val insightYear: Boolean = false,
)

/** Local-only app config (never inside the sync folder). */
class SettingsStore(private val context: Context) {
    /** The names the settings are stored under. Never rename one: installed apps would lose that setting. */
    private object Keys {
        val TREE_URI = stringPreferencesKey("tree_uri")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val AUTHOR = stringPreferencesKey("author")
        val PRIVACY = booleanPreferencesKey("privacy")
        val PEOPLE = stringPreferencesKey("people") // names, one per line
        val CAT_SORT = stringPreferencesKey("cat_sort")
        val UPDATE_CHECK = booleanPreferencesKey("update_check")
        val UPDATE_POPUP = booleanPreferencesKey("update_popup")
        val INSIGHT_YEAR = booleanPreferencesKey("insight_year")
    }

    /** Loads settings, creating the persistent device id on first launch (e.g. "android-a8f3"). */
    suspend fun load(): AppSettings {
        val prefs = context.dataStore.data.first()
        val existing = prefs[Keys.DEVICE_ID]
        val deviceId: String = if (existing.isNullOrEmpty()) {
            val fresh = Ledger.sanitizeDeviceId("android-" + (stableHex() ?: Ledger.randomHex(4)))
            context.dataStore.edit { it[Keys.DEVICE_ID] = fresh }
            fresh
        } else {
            existing
        }
        return AppSettings(
            treeUri = prefs[Keys.TREE_URI],
            deviceId = deviceId,
            author = prefs[Keys.AUTHOR] ?: "",
            privacy = prefs[Keys.PRIVACY] ?: false,
            extraPeople = (prefs[Keys.PEOPLE] ?: "").split('\n').filter { it.isNotBlank() },
            catSort = prefs[Keys.CAT_SORT] ?: "PLAN",
            updateCheck = prefs[Keys.UPDATE_CHECK] ?: true,
            updatePopup = prefs[Keys.UPDATE_POPUP] ?: true,
            insightYear = prefs[Keys.INSIGHT_YEAR] ?: false,
        )
    }

    /**
     * The same device id after a reinstall, so a reinstall keeps writing the same logs instead of starting
     * new ones. Derived from Android's per-app ANDROID_ID, which stays put across reinstalls as long as the
     * app is signed with the same key (and changes after a factory reset). Hashed; never leaves the phone
     * except as part of the log file names in your own folder.
     */
    private fun stableHex(): String? {
        val aid = runCatching { android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID) }.getOrNull()
        return stableDeviceHex(aid)
    }

    /** Remembers the chosen budget folder. */
    suspend fun setFolder(uri: String) { context.dataStore.edit { it[Keys.TREE_URI] = uri } }
    /** Saves your name, which is written on everything you add. */
    suspend fun setAuthor(name: String) { context.dataStore.edit { it[Keys.AUTHOR] = name } }
    /** Saves whether amounts are hidden. */
    suspend fun setPrivacy(on: Boolean) { context.dataStore.edit { it[Keys.PRIVACY] = on } }
    /** Saves whether Epoch checks GitHub for new versions on its own. */
    suspend fun setUpdateCheck(on: Boolean) { context.dataStore.edit { it[Keys.UPDATE_CHECK] = on } }
    /** Saves whether a new version is announced with a popup. */
    suspend fun setUpdatePopup(on: Boolean) { context.dataStore.edit { it[Keys.UPDATE_POPUP] = on } }
    /** Saves whether Insights opens on the Year view. */
    suspend fun setInsightYear(on: Boolean) { context.dataStore.edit { it[Keys.INSIGHT_YEAR] = on } }
    /** Saves how Insights orders the category cards. */
    suspend fun setCatSort(name: String) { context.dataStore.edit { it[Keys.CAT_SORT] = name } }
    /** Saves the people added by hand (those who haven't logged anything yet). */
    suspend fun setExtraPeople(names: List<String>) { context.dataStore.edit { it[Keys.PEOPLE] = names.joinToString("\n") } }
}

/** Six hex characters derived from ANDROID_ID, or null when there isn't a usable one. */
internal fun stableDeviceHex(androidId: String?): String? {
    if (androidId.isNullOrBlank() || androidId == "9774d56d682e549c") return null // missing, or the old shared emulator value
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest("epoch-device:$androidId".toByteArray())
    return digest.take(3).joinToString("") { "%02x".format(it) }
}
