package com.vini.dockside

import rikka.shizuku.Shizuku

object ShizukuHelper {
    fun isAvailable(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    fun hasPermission(): Boolean {
        if (!isAvailable()) return false
        return try {
            if (Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun requestPermission(requestCode: Int = 1001) {
        if (isAvailable() && !hasPermission()) {
            try {
                Shizuku.requestPermission(requestCode)
            } catch (_: Throwable) {}
        }
    }

    fun statusString(): String {
        return when {
            !isAvailable() -> "Não Executando"
            !hasPermission() -> "Não Autorizado"
            else -> "Conectado"
        }
    }

    fun runCommand(cmd: String): Boolean {
        if (!hasPermission()) return false
        return try {
            val clazz = Class.forName("rikka.shizuku.Shizuku")
            val method = clazz.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            val process = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val exitCode = process.waitFor()
            exitCode == 0
        } catch (e: Throwable) {
            KeyLog.note("Shizuku cmd failed ($cmd): ${e.message}")
            false
        }
    }
}
