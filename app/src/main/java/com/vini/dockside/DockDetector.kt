package com.vini.dockside

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.view.Display

/**
 * Descobre se há uma tela externa (TV no dock).
 *
 * O Thor tem DUAS telas internas ("Tela integrada" e "Screen-2").
 * Ao conectar/desconectar o USB-C DP, o Android gera novos displayIds que
 * incrementam a cada conexão.
 * Esta classe identifica a TV externa dinamicamente via DisplayManager sem hardcode de ID.
 */
class DockDetector(
    context: Context,
    private val prefs: Prefs,
    private val onChange: () -> Unit = {},
) {
    private val dm = context.getSystemService(DisplayManager::class.java)

    private val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = onChange()
        override fun onDisplayRemoved(displayId: Int) = onChange()
        override fun onDisplayChanged(displayId: Int) = onChange()
    }

    fun start(handler: Handler) = dm.registerDisplayListener(listener, handler)
    fun stop() = dm.unregisterDisplayListener(listener)

    fun externalDisplay(): Display? = when (prefs.dockMode) {
        DockMode.FORCE_OFF -> null
        DockMode.FORCE_ON -> findExternal() ?: dm.getDisplay(Display.DEFAULT_DISPLAY)
        DockMode.AUTO -> findExternal()
    }

    fun isDocked(): Boolean = externalDisplay() != null

    /** Chamar com o aparelho fora do dock para gravar telas internas. */
    fun calibrateBuiltIn(): Set<String> {
        val names = dm.displays.map { it.name }.toSet()
        prefs.builtInDisplays = names
        return names
    }

    fun describeDisplays(): String =
        dm.displays.joinToString("\n") { "  #${it.displayId} \"${it.name}\" (st=${it.state})" }

    private fun findExternal(): Display? {
        val builtIn = prefs.builtInDisplays
        return dm.displays
            .filter { d ->
                if (d.state == Display.STATE_OFF) return@filter false
                if (d.name.contains("DP Screen", ignoreCase = true)) return@filter true
                if (builtIn.isNotEmpty()) {
                    d.name !in builtIn
                } else {
                    d.displayId != Display.DEFAULT_DISPLAY && d.displayId != 1 && (looksExternal(d.name) || d.displayId > 1)
                }
            }
            .maxByOrNull { it.displayId }
    }

    private fun looksExternal(name: String) =
        listOf("hdmi", "external", "displayport", "dp", "tv", "monitor").any { name.contains(it, ignoreCase = true) }
}
