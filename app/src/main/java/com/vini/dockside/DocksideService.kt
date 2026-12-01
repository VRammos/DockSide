package com.vini.dockside

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale
import java.util.concurrent.Executors

class DocksideService : AccessibilityService(), MenuController.Host {
    private lateinit var prefs: Prefs
    private lateinit var detector: DockDetector
    private lateinit var menu: MenuController
    private lateinit var actions: SystemActions
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var lastApp: String? = null
    private var appStartTime: Long = System.currentTimeMillis()
    private val ignoredPackages = setOf("com.android.systemui")

    private var overtempCounter = 0

    private val backgroundMonitor = object : Runnable {
        override fun run() {
            checkThermalProtection()
            checkXboxP1Isolation()
            main.postDelayed(this, 4000L)
        }
    }

    override fun onServiceConnected() {
        prefs = Prefs(this)
        detector = DockDetector(this, prefs) { main.post { onDockChanged() } }
        actions = SystemActions(this)
        menu = MenuController(MenuOverlay(this), actions, prefs, this)
        detector.start(main)

        startForegroundServiceIfNeeded()
        applyOomAndDozeProtection()

        main.post(backgroundMonitor)
        KeyLog.note("serviço conectado")
    }

    private fun startForegroundServiceIfNeeded() {
        try {
            val channelId = "dockside_service_channel"
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                val channel = NotificationChannel(
                    channelId,
                    "Dockside Service",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Dockside ativo em segundo plano"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }

            val notification = if (Build.VERSION.SDK_INT >= 26) {
                android.app.Notification.Builder(this, channelId)
                    .setContentTitle("Dockside")
                    .setContentText("Dockside ativo em segundo plano")
                    .setSmallIcon(android.R.drawable.ic_menu_compass)
                    .setOngoing(true)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                android.app.Notification.Builder(this)
                    .setContentTitle("Dockside")
                    .setContentText("Dockside ativo em segundo plano")
                    .setSmallIcon(android.R.drawable.ic_menu_compass)
                    .setOngoing(true)
                    .build()
            }

            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(1001, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1001, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST)
            } else {
                startForeground(1001, notification)
            }
            KeyLog.note("[oom] Foreground Service iniciado com sucesso (channel=$channelId)")
        } catch (e: Exception) {
            KeyLog.note("[oom] erro ao iniciar Foreground Service: ${e.message}")
        }
    }

    private fun applyOomAndDozeProtection() {
        val pid = Process.myPid()
        val pkg = packageName
        io.execute {
            val sh = Shells.pick()
            val wOk = sh.run("dumpsys deviceidle whitelist +$pkg")
            val oomOk = sh.run("echo -1000 > /proc/$pid/oom_score_adj") || sh.run("echo -500 > /proc/$pid/oom_score_adj")
            KeyLog.note("[oom] Proteção OOM/Doze aplicada para pid=$pid: whitelist=${if (wOk) "ok" else "falhou"} oom_score_adj=${if (oomOk) "ok" else "falhou"}")
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        main.removeCallbacks(backgroundMonitor)
        if (::menu.isInitialized) menu.close()
        if (::detector.isInitialized) detector.stop()
        return super.onUnbind(intent)
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != packageName && pkg !in ignoredPackages) {
            if (lastApp != pkg) {
                lastApp = pkg
                appStartTime = System.currentTimeMillis()
                onAppChanged(pkg)
            }
        }
    }

    private fun onAppChanged(pkg: String) {
        if (!detector.isDocked()) return
        val rule = prefs.getAutoProfile(pkg)
        if (rule != null) {
            val parts = rule.split(",")
            if (parts.size == 2) {
                val p = parts[0].toIntOrNull()
                val f = parts[1].toIntOrNull()
                if (p != null) actions.setPerformanceProfile(p)
                if (f != null) actions.setFanMode(f)
                KeyLog.note("auto-perfil aplicado para $pkg: perf=$p fan=$f")
            }
        } else if (isLauncher(pkg)) {
            actions.setPerformanceProfile(prefs.perfMode)
            actions.setFanMode(prefs.fanMode)
            KeyLog.note("auto-perfil restaurou padroes para launcher $pkg")
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!::menu.isInitialized) return false
        if (!GamepadFilter.relevant(event)) return false

        val docked = detector.isDocked()
        val accepted = GamepadFilter.accept(event, prefs.anyGamepad)
        val isOpen = menu.isOpen
        val rootHasFocus = if (isOpen) menu.overlayRef.hasWindowFocus() else false
        val extDisp = detector.externalDisplay()

        val evDispId = runCatching { KeyEvent::class.java.getMethod("getDisplayId").invoke(event) as Int }.getOrDefault(-1)
        val noteStr = "[key] docked=$docked aceito=$accepted open=$isOpen rootHasFocus=$rootHasFocus dispId=$evDispId extDisp=#${extDisp?.displayId ?: -1}"
        KeyLog.add("svc", event, noteStr)

        if (!docked || !accepted) return false

        if (isOpen) {
            menu.onKey(event)
            return true
        }

        return menu.onKey(event)
    }

    private fun onDockChanged() {
        val docked = detector.isDocked()
        val ext = detector.externalDisplay()
        KeyLog.note("[win] onDockChanged: mode=${prefs.dockMode} docked=$docked extDisp=#${ext?.displayId ?: -1} \"${ext?.name ?: "null"}\"")
        if (docked) {
            applyOomAndDozeProtection()
        } else {
            menu.close()
            if (prefs.internalScreenOff) {
                prefs.internalScreenOff = false
                actions.setInternalScreenOff(false)
                KeyLog.note("regra de seguranca: tela interna ligada ao desconectar dock")
            }
            if (prefs.xboxOnlyP1) {
                prefs.xboxOnlyP1 = false
                actions.setXboxOnlyP1(false)
                KeyLog.note("regra de seguranca P1: controle embutido reativado ao desconectar dock")
            }
        }
    }

    private fun checkThermalProtection() {
        if (!prefs.thermalProtection) {
            overtempCounter = 0
            return
        }
        val temp = actions.readSocTemperature()
        if (temp >= 85f) {
            overtempCounter++
            if (overtempCounter >= 2) {
                overtempCounter = 0
                if (prefs.fanMode != 3) {
                    prefs.fanMode = 3
                    actions.setFanMode(3)
                }
                prefs.fanLockedUntil = System.currentTimeMillis() + 120_000L
                KeyLog.note("PROTECAO TERMICA ATIVADA: SoC $temp°C -> Cooler Esporte (bloqueado 2 min)")
            }
        } else {
            overtempCounter = 0
        }
    }

    private fun checkXboxP1Isolation() {
        if (!prefs.xboxOnlyP1) return
        val hasXbox = hasXboxControllerConnected()
        if (!detector.isDocked() || !hasXbox) {
            prefs.xboxOnlyP1 = false
            actions.setXboxOnlyP1(false)
            KeyLog.note("regra de seguranca P1: controle embutido reativado (docked=${detector.isDocked()}, xbox=$hasXbox)")
        }
    }

    private fun hasXboxControllerConnected(): Boolean {
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            if (GamepadFilter.acceptDevice(dev, false)) return true
        }
        return false
    }

    // ---- MenuController.Host ----

    override val context: Context get() = this

    override fun externalDisplay(): Display? =
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)

    override fun acceptsDevice(device: InputDevice?): Boolean =
        GamepadFilter.acceptDevice(device, prefs.anyGamepad)

    override fun controllerBatteryPercent(): Int? {
        if (Build.VERSION.SDK_INT < 31) return null
        for (id in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(id) ?: continue
            if (!GamepadFilter.acceptDevice(device, prefs.anyGamepad)) continue
            val state = device.batteryState
            if (!state.isPresent) continue
            val capacity = state.capacity
            if (!capacity.isNaN()) return Math.round(capacity * 100f).coerceIn(0, 100)
        }
        return null
    }

    override fun foregroundPackage(): String? {
        val displayId = Display.DEFAULT_DISPLAY
        if (Build.VERSION.SDK_INT >= 30) {
            val windows = windowsOnAllDisplays.get(displayId)
            val pkg = windows
                ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?.mapNotNull { it.root?.packageName?.toString() }
                ?.firstOrNull { it != packageName && it !in ignoredPackages }
            if (pkg != null) return pkg
        }
        return lastApp
    }

    override fun foregroundAppSessionTimeFormatted(): String {
        val durationSeconds = maxOf(0L, (System.currentTimeMillis() - appStartTime) / 1000)
        return when {
            durationSeconds < 60 -> "${durationSeconds} seg"
            durationSeconds < 3600 -> {
                val min = durationSeconds / 60
                val sec = durationSeconds % 60
                "${min} min ${sec} seg"
            }
            else -> {
                val hr = durationSeconds / 3600
                val min = (durationSeconds % 3600) / 60
                "${hr} h ${min} min"
            }
        }
    }

    override fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    override fun isLauncher(pkg: String): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.queryIntentActivities(home, 0)
            .any { it.activityInfo.packageName == pkg }
    }
}
