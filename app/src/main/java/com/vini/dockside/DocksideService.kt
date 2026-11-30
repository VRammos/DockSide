package com.vini.dockside

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

class DocksideService : AccessibilityService(), MenuController.Host {
    private lateinit var prefs: Prefs
    private lateinit var detector: DockDetector
    private lateinit var menu: MenuController
    private lateinit var actions: SystemActions
    private val main = Handler(Looper.getMainLooper())

    private var lastApp: String? = null
    private var appStartTime: Long = System.currentTimeMillis()
    private val ignoredPackages = setOf("com.android.systemui")

    override fun onServiceConnected() {
        prefs = Prefs(this)
        detector = DockDetector(this, prefs) { main.post { onDockChanged() } }
        actions = SystemActions(this)
        menu = MenuController(MenuOverlay(this), actions, prefs, this)
        detector.start(main)
        KeyLog.note("serviço conectado")
    }

    override fun onUnbind(intent: Intent?): Boolean {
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
        if (!docked) {
            menu.close()
            if (prefs.internalScreenOff) {
                prefs.internalScreenOff = false
                actions.setInternalScreenOff(false)
                KeyLog.note("regra de seguranca: tela interna ligada ao desconectar dock")
            }
        }
    }

    // ---- MenuController.Host ----

    override val context: Context get() = this

    override fun externalDisplay(): Display? = detector.externalDisplay()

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
        val displayId = detector.externalDisplay()?.displayId
        if (displayId != null && Build.VERSION.SDK_INT >= 30) {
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
