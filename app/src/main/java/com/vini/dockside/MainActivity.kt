package com.vini.dockside

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Tela de diagnóstico e configuração (UI toda em código, sem layouts XML). */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var detector: DockDetector
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var modeButton: Button

    private var promptedNotificationAccess = false

    private val ui = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        detector = DockDetector(this, prefs)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        status = TextView(this).apply { textSize = 15f }
        column.addView(status)

        column.addView(button("1. Ativar o serviço de acessibilidade") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        column.addView(button("2. Calibrar telas internas (fora do dock!)") {
            val names = detector.calibrateBuiltIn()
            Toast.makeText(this, "Telas internas: $names", Toast.LENGTH_LONG).show()
            refresh()
        })
        column.addView(button("3. Ativar permissão de mídia (Notificações)") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        modeButton = button("") {
            prefs.dockMode = DockMode.values()[(prefs.dockMode.ordinal + 1) % DockMode.values().size]
            refresh()
        }
        column.addView(modeButton)

        column.addView(CheckBox(this).apply {
            text = "Aceitar qualquer gamepad (inclui os botões do Thor)"
            isChecked = prefs.anyGamepad
            setOnCheckedChangeListener { _, checked -> prefs.anyGamepad = checked }
        })

        column.addView(TextView(this).apply {
            text = "\nTeste de teclas (aperte o Guide no controle):"
            textSize = 15f
        })
        logView = TextView(this).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 11f
        }
        column.addView(logView)
        column.addView(button("Copiar log") {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("dockside-log", KeyLog.dump()))
            Toast.makeText(this, "Log copiado", Toast.LENGTH_SHORT).show()
        })
        column.addView(button("Limpar log") {
            KeyLog.clear()
            refresh()
        })

        setContentView(
            ScrollView(this).apply {
                addView(
                    column,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        )
    }

    override fun onResume() {
        super.onResume()
        ui.post(ticker)
        if (!promptedNotificationAccess) {
            promptedNotificationAccess = true
            checkNotificationAccessPrompt()
        }
    }

    private fun checkNotificationAccessPrompt() {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        if (!flat.contains(packageName)) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Acesso a Notificações (Mídia)")
                .setMessage("Para exibir e controlar músicas/mídia (Spotify, YouTube, etc.) no card flutuante do Dockside, ative o acesso a notificações.")
                .setPositiveButton("Configurar") { _, _ ->
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                .setNegativeButton("Agora não", null)
                .show()
        }
    }

    override fun onPause() {
        ui.removeCallbacks(ticker)
        super.onPause()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (GamepadFilter.relevant(event)) KeyLog.add("act", event)
        return super.dispatchKeyEvent(event)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun serviceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val cls = DocksideService::class.java.name
        return enabled.contains("$packageName/$cls") || enabled.contains("$packageName/.DocksideService")
    }

    private fun refresh() {
        val external = detector.externalDisplay()
        status.text = buildString {
            appendLine("Serviço: ${if (serviceEnabled()) "LIGADO" else "DESLIGADO"}")
            appendLine("Dock: ${if (external != null) "SIM (${external.name})" else "null"}")
            appendLine("Telas internas calibradas: ${prefs.builtInDisplays.ifEmpty { setOf("(nenhuma)") }}")
            appendLine("Telas agora:")
            append(detector.describeDisplays())
        }
        modeButton.text = "Modo do dock: ${prefs.dockMode} (toque para trocar)"
        logView.text = KeyLog.dump().ifEmpty { "(vazio)" }
    }
}
