package fi.pp.tee.laivahalytin.data.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting

class FetchTimestamps private constructor(
    private val getter: (String) -> Long,
    private val setter: (String, Long) -> Unit
) {
    fun lastFetchMs(key: String): Long = getter(key)
    fun setLastFetchMs(key: String, epochMs: Long) = setter(key, epochMs)

    companion object {
        const val KEY_PORT_CALLS = "port_calls_last_fetch"
        const val KEY_NEARBY_SHIPS = "nearby_ships_last_fetch"
        private const val PREFS_NAME = "fetch_timestamps"

        fun of(context: Context): FetchTimestamps {
            val prefs: SharedPreferences =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return FetchTimestamps(
                getter = { key -> prefs.getLong(key, 0L) },
                setter = { key, v -> prefs.edit().putLong(key, v).apply() }
            )
        }

        @VisibleForTesting
        fun ofMap(store: MutableMap<String, Long>): FetchTimestamps = FetchTimestamps(
            getter = { key -> store[key] ?: 0L },
            setter = { key, v -> store[key] = v }
        )
    }
}
