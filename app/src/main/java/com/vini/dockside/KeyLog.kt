package com.vini.dockside

import android.util.Log
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro em memória (últimas 60 linhas) e Logcat ("DocksideDiag") para diagnóstico.
 */
object KeyLog {
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(source: String, ev: KeyEvent, note: String = "") {
        val d = ev.device
        val arrow = if (ev.action == KeyEvent.ACTION_DOWN) "v" else "^"
        val vid = d?.vendorId?.let { Integer.toHexString(it) } ?: "?"
        val pid = d?.productId?.let { Integer.toHexString(it) } ?: "?"
        val line = "${fmt.format(Date())} [$source] ${KeyEvent.keyCodeToString(ev.keyCode)} $arrow " +
            "dev=${d?.name ?: "?"} vid=$vid pid=$pid $note"
        Log.d("DocksideDiag", line)
        push(line)
    }

    @Synchronized
    fun note(msg: String) {
        val line = "${fmt.format(Date())} * $msg"
        Log.d("DocksideDiag", line)
        push(line)
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")

    @Synchronized
    fun clear() = lines.clear()

    private fun push(line: String) {
        lines.addFirst(line)
        while (lines.size > 60) lines.removeLast()
    }
}
