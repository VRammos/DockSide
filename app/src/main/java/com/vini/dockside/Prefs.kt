package com.vini.dockside

import android.content.Context

enum class DockMode { AUTO, FORCE_ON, FORCE_OFF }

/** Configurações do Dockside, guardadas em SharedPreferences. */
class Prefs(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("dockside", Context.MODE_PRIVATE)

    var dockMode: DockMode
        get() = runCatching { DockMode.valueOf(sp.getString("dock_mode", null) ?: "AUTO") }
            .getOrDefault(DockMode.AUTO)
        set(v) = sp.edit().putString("dock_mode", v.name).apply()

    var anyGamepad: Boolean
        get() = sp.getBoolean("any_gamepad", false)
        set(v) = sp.edit().putBoolean("any_gamepad", v).apply()

    var builtInDisplays: Set<String>
        get() = sp.getStringSet("builtin_displays", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("builtin_displays", v).apply()

    var pinnedApps: Set<String>
        get() = sp.getStringSet("pinned_apps", setOf("com.discord", "com.android.chrome")) ?: emptySet()
        set(v) = sp.edit().putStringSet("pinned_apps", v).apply()

    fun addPinnedApp(pkg: String) {
        val set = pinnedApps.toMutableSet()
        set.add(pkg)
        pinnedApps = set
    }

    fun removePinnedApp(pkg: String) {
        val set = pinnedApps.toMutableSet()
        set.remove(pkg)
        pinnedApps = set
    }

    var bypassCharging: Boolean
        get() = sp.getBoolean("bypass_charging", false)
        set(v) = sp.edit().putBoolean("bypass_charging", v).apply()

    var internalScreenOff: Boolean
        get() = sp.getBoolean("internal_screen_off", false)
        set(v) = sp.edit().putBoolean("internal_screen_off", v).apply()

    var perfMode: Int
        get() = sp.getInt("perf_mode", 0) // 0: Standard, 1: Performance, 2: High
        set(v) = sp.edit().putInt("perf_mode", v).apply()

    var fanMode: Int
        get() = sp.getInt("fan_mode", 2) // 0: Off, 1: Quiet, 2: Smart, 3: Sport, 4: Custom
        set(v) = sp.edit().putInt("fan_mode", v).apply()

    fun getAutoProfile(pkg: String): String? = sp.getString("auto_profile_$pkg", null)

    fun setAutoProfile(pkg: String, perfMode: Int, fanMode: Int) {
        sp.edit().putString("auto_profile_$pkg", "$perfMode,$fanMode").apply()
    }

    fun removeAutoProfile(pkg: String) {
        sp.edit().remove("auto_profile_$pkg").apply()
    }

    fun hasAutoProfile(pkg: String): Boolean = sp.contains("auto_profile_$pkg")
}
