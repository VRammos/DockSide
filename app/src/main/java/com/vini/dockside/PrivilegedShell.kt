package com.vini.dockside

import java.io.BufferedReader

/**
 * Shell Privilegiado NATIVO do AYN Thor.
 * Executa comandos diretamente no sistema do Thor com logging detalhado no KeyLog.
 */
interface PrivilegedShell {
    val label: String
    fun available(): Boolean
    fun run(command: String): Boolean
}

object NoShell : PrivilegedShell {
    override val label = "nenhum"
    override fun available() = false
    override fun run(command: String): Boolean {
        KeyLog.note("shell [nenhum] rejeitou: $command")
        return false
    }
}

class ThorNativeShell : PrivilegedShell {
    override val label = "AYN Thor Native"

    override fun available(): Boolean {
        return run("id") || run("getprop ro.product.model")
    }

    override fun run(command: String): Boolean {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val stdout = process.inputStream.bufferedReader().use(BufferedReader::readText).trim()
            val stderr = process.errorStream.bufferedReader().use(BufferedReader::readText).trim()
            val exitCode = process.waitFor()

            val logMsg = "cmd [$command] -> exit=$exitCode" +
                (if (stdout.isNotEmpty()) " out=\"$stdout\"" else "") +
                (if (stderr.isNotEmpty()) " err=\"$stderr\"" else "")
            KeyLog.note(logMsg)

            exitCode == 0
        } catch (e: Exception) {
            KeyLog.note("cmd [$command] falhou: ${e.message}")
            false
        }
    }
}

class SuShell : PrivilegedShell {
    override val label = "root (su)"

    override fun available(): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
        p.waitFor() == 0
    } catch (_: Exception) { false }

    override fun run(command: String): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val stdout = p.inputStream.bufferedReader().use(BufferedReader::readText).trim()
        val stderr = p.errorStream.bufferedReader().use(BufferedReader::readText).trim()
        val exitCode = p.waitFor()

        val logMsg = "su [$command] -> exit=$exitCode" +
            (if (stdout.isNotEmpty()) " out=\"$stdout\"" else "") +
            (if (stderr.isNotEmpty()) " err=\"$stderr\"" else "")
        KeyLog.note(logMsg)

        exitCode == 0
    } catch (e: Exception) {
        KeyLog.note("su [$command] falhou: ${e.message}")
        false
    }
}

object Shells {
    /** Bloqueante: chamar fora da thread principal. */
    fun pick(): PrivilegedShell {
        val thor = ThorNativeShell()
        if (thor.available()) return thor
        val su = SuShell()
        if (su.available()) return su
        return ThorNativeShell()
    }
}
