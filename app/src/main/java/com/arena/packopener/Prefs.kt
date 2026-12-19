package com.arena.packopener

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val ACTION_SAVE_ALL = 0
    const val ACTION_SELL_DUPES = 1
    const val ACTION_SELL_ALL = 2

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences("pack_opener", Context.MODE_PRIVATE)
    }

    var finalAction: Int
        get() = sp.getInt("final_action", ACTION_SAVE_ALL)
        set(v) {
            sp.edit().putInt("final_action", v).apply()
        }

    var continuous: Boolean
        get() = sp.getBoolean("continuous", false)
        set(v) {
            sp.edit().putBoolean("continuous", v).apply()
        }

    var coinReserve: Long
        get() = sp.getLong("coin_reserve", 50_000_000L)
        set(v) {
            sp.edit().putLong("coin_reserve", v).apply()
        }

    var maxPacks: Int
        get() = sp.getInt("max_packs", 50)
        set(v) {
            sp.edit().putInt("max_packs", v).apply()
        }

    /** 0 = lenta, 1 = normal, 2 = rápida */
    var speed: Int
        get() = sp.getInt("speed", 1)
        set(v) {
            sp.edit().putInt("speed", v).apply()
        }

    /** Límite duro de seguridad: 3 horas por sesión */
    val maxMinutes: Int
        get() = 180

    // ---------- AUTOPICKER ----------

    var autoPick: Boolean
        get() = sp.getBoolean("auto_pick", false)
        set(v) {
            sp.edit().putBoolean("auto_pick", v).apply()
        }

    /** Modo seguro: solo avisar de qué carta elegiría, sin tocar */
    var pickSafeMode: Boolean
        get() = sp.getBoolean("pick_safe_mode", true)
        set(v) {
            sp.edit().putBoolean("pick_safe_mode", v).apply()
        }

    /** Jugadores de prioridad máxima, uno por línea */
    var priorityPlayers: String
        get() = sp.getString("priority_players", "") ?: ""
        set(v) {
            sp.edit().putString("priority_players", v).apply()
        }

    var targetName: String
        get() = sp.getString("target_name", "") ?: ""
        set(v) { sp.edit().putString("target_name", v).apply() }

    var targetRating: Int
        get() = sp.getInt("target_rating", 0)
        set(v) { sp.edit().putInt("target_rating", v).apply() }

    fun priorityNamesList(): List<String> =
        priorityPlayers.split('\n', ',', ';').map { it.trim() }.filter { it.isNotEmpty() }
}
