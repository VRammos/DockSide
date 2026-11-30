package com.vini.dockside

/**
 * Como executar comandos privilegiados (force-stop, keyevent de sleep).
 *
 * É a peça mais incerta do projeto. Backends candidatos a investigar:
 *  1. O serviço do próprio Thor por trás de "Run script as root" (descobrir como
 *     ele é acionado no aparelho: pasta de scripts? broadcast? binder?).
 *  2. Shizuku.
 *  3. root (su), implementado abaixo por ser trivial.
 * Sem nenhum deles, o app usa os fallbacks sem privilégio (ver SystemActions).
 */
interface PrivilegedShell {
    val label: String
    fun available(): Boolean
    fun run(command: String): Boolean
}

object NoShell : PrivilegedShell {
    override val label = "nenhum"
    override fun available() = false
    override fun run(command: String) = false
}

class SuShell : PrivilegedShell {
    override val label = "root (su)"

    override fun available(): Boolean = run("id")

    override fun run(command: String): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        p.waitFor() == 0
    } catch (e: Exception) {
        false
    }
}

object Shells {
    /** Bloqueante: chamar fora da thread principal. */
    fun pick(): PrivilegedShell {
        val su = SuShell()
        return if (su.available()) su else NoShell
    }
}
