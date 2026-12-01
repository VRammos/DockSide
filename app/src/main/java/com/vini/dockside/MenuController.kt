package com.vini.dockside

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MenuController(
    private val overlay: MenuOverlay,
    private val actions: SystemActions,
    private val prefs: Prefs,
    private val host: Host,
) {
    interface Host {
        val context: android.content.Context
        fun externalDisplay(): Display?
        fun foregroundPackage(): String?
        fun appLabel(pkg: String): String
        fun isLauncher(pkg: String): Boolean
        fun acceptsDevice(device: InputDevice?): Boolean = true
        fun controllerBatteryPercent(): Int? = null
        fun foregroundAppSessionTimeFormatted(): String = "00:00:00"
    }

    private enum class FocusArea { GRID, TABS, LIST, SUB_LIST }
    private enum class FocusTarget { SIDE_PANEL, MEDIA_CARD }
    private enum class ModalState { NONE, POWER, POWER_CONFIRM_SHUTDOWN, POWER_CONFIRM_REBOOT, APP_PICKER }

    private companion object {
        const val TAB_CONTROLS = 0
        const val TAB_SYSTEM = 1
        const val TAB_OPTIONS = 2
        val TAB_LABELS = listOf("[LB] Controles", "Sistema", "Opções [RB]")

        val PERF_NAMES = listOf("Padrão", "Desempenho", "Alto Desempenho")
        val FAN_NAMES = listOf("Desligado", "Silencioso", "Inteligente", "Esporte", "Personalizado")
        val SLEEP_TIMER_OPTIONS = listOf("Desligado", "30 min", "60 min")
        const val TAG_SUB_APPS = "sub_quick_apps"
        const val TAG_SUB_MINIPAD = "sub_minipad_pc"
    }

    private val clockFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val mouse = MouseController(overlay, actions) { host.acceptsDevice(it) }
    private val handler = Handler(Looper.getMainLooper())

    private var focusTarget = FocusTarget.SIDE_PANEL
    private var focusArea = FocusArea.LIST
    private var modalState = ModalState.NONE
    private var isMouseMode = false

    private var tab = TAB_CONTROLS
    private var gridSelected = 0
    private var listSelected = 0
    private var subListSelected = 0
    private var modalSelected = 0

    private var fgPackage: String? = null
    private var listItems: List<MenuItem> = emptyList()
    private var subListItems: List<MenuItem> = emptyList()
    private var modalItems: List<MenuItem> = emptyList()

    private val pendingUp = mutableSetOf<Int>()
    private var r2Latched = false

    private var stickLatchedX = 0
    private var stickLatchedY = 0

    private var sleepTimerOptionIndex = 0
    private val sleepRunnable = Runnable {
        actions.sleep()
        sleepTimerOptionIndex = 0
    }

    init {
        actions.onMediaStateChanged = {
            if (isOpen) updateOverlay()
        }
        overlay.onKey = { ev -> onKey(ev) }
        overlay.onMotion = { ev -> onMotion(ev) }
        overlay.statusProvider = {
            StatusInfo(
                clock = clockFormat.format(Date()),
                thorPercent = actions.batteryPercent(),
                thorCharging = actions.isCharging(),
                padPercent = host.controllerBatteryPercent(),
            )
        }
    }

    val isOpen: Boolean get() = overlay.isShown
    val overlayRef: MenuOverlay get() = overlay

    fun open() {
        val display = host.externalDisplay() ?: return
        fgPackage = host.foregroundPackage()
        isMouseMode = false
        focusTarget = FocusTarget.SIDE_PANEL
        focusArea = FocusArea.LIST
        modalState = ModalState.NONE
        overlay.show(display)
        showTab(TAB_CONTROLS)
    }

    fun close() {
        mouse.stop()
        isMouseMode = false
        modalState = ModalState.NONE
        overlay.hide()
    }

    fun onMotion(ev: MotionEvent): Boolean {
        if (!isOpen) return false

        if (isMouseMode) {
            return mouse.onMotion(ev)
        }

        handleTriggerMotion(ev)

        val x = when {
            Math.abs(ev.getAxisValue(MotionEvent.AXIS_X)) > 0.5f -> ev.getAxisValue(MotionEvent.AXIS_X)
            Math.abs(ev.getAxisValue(MotionEvent.AXIS_HAT_X)) > 0.5f -> ev.getAxisValue(MotionEvent.AXIS_HAT_X)
            else -> 0f
        }
        val y = when {
            Math.abs(ev.getAxisValue(MotionEvent.AXIS_Y)) > 0.5f -> ev.getAxisValue(MotionEvent.AXIS_Y)
            Math.abs(ev.getAxisValue(MotionEvent.AXIS_HAT_Y)) > 0.5f -> ev.getAxisValue(MotionEvent.AXIS_HAT_Y)
            else -> 0f
        }

        if (y < -0.5f && stickLatchedY != -1) {
            stickLatchedY = -1
            simulateKey(KeyEvent.KEYCODE_DPAD_UP)
            return true
        } else if (y > 0.5f && stickLatchedY != 1) {
            stickLatchedY = 1
            simulateKey(KeyEvent.KEYCODE_DPAD_DOWN)
            return true
        } else if (Math.abs(y) < 0.2f) {
            stickLatchedY = 0
        }

        if (x < -0.5f && stickLatchedX != -1) {
            stickLatchedX = -1
            simulateKey(KeyEvent.KEYCODE_DPAD_LEFT)
            return true
        } else if (x > 0.5f && stickLatchedX != 1) {
            stickLatchedX = 1
            simulateKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            return true
        } else if (Math.abs(x) < 0.2f) {
            stickLatchedX = 0
        }

        return true
    }

    private fun simulateKey(keyCode: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        onKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        onKey(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun triggerMediaAction(action: () -> Unit) {
        action()
        updateOverlay()
        handler.postDelayed({ updateOverlay() }, 250L)
        handler.postDelayed({ updateOverlay() }, 700L)
    }

    private fun handleTriggerMotion(ev: MotionEvent) {
        if (!isOpen || isMouseMode) return
        val rTrig = ev.getAxisValue(MotionEvent.AXIS_RTRIGGER)
        val gas = ev.getAxisValue(MotionEvent.AXIS_GAS)
        val value = maxOf(rTrig, gas)

        if (value > 0.6f && !r2Latched) {
            r2Latched = true
            triggerMediaAction { actions.playPause() }
        } else if (value < 0.2f) {
            r2Latched = false
        }
    }

    // ---- Quick Grid Items (3x2) ----

    private fun quickGridItems(): List<QuickGridItem> {
        val wifiOn = actions.isWifiEnabled()
        val btOn = actions.isBluetoothEnabled()
        val directOn = prefs.bypassCharging
        val limit80On = prefs.chargeLimit80
        return listOf(
            QuickGridItem(0, "Wi-Fi", wifiOn) {
                actions.toggleWifi { close() }
                updateOverlay()
            },
            QuickGridItem(1, "BT", btOn) { actions.openBluetoothSettings(); close() },
            QuickGridItem(2, "Energia Direta", directOn) { toggleDirectPower() },
            QuickGridItem(3, "Limite 80%", limit80On) { toggleChargeLimit80() },
            QuickGridItem(4, "Mouse", false) { enterMouse() },
            QuickGridItem(5, "Desligar", false) { openPowerModal() },
        )
    }

    private fun toggleDirectPower() {
        prefs.bypassCharging = !prefs.bypassCharging
        actions.setDirectPower(prefs.bypassCharging)
        updateOverlay()
    }

    private fun toggleChargeLimit80() {
        prefs.chargeLimit80 = !prefs.chargeLimit80
        actions.setChargeLimit80(prefs.chargeLimit80)
        updateOverlay()
    }

    // ---- Tab Items ----

    private fun tabItems(t: Int): List<MenuItem> {
        return when (t) {
            TAB_CONTROLS -> controlItems()
            TAB_SYSTEM -> systemItems()
            else -> optionItems()
        }
    }

    private fun controlItems(): List<MenuItem> {
        val pkg = fgPackage
        val closable = pkg != null && !host.isLauncher(pkg)
        val closeLabel = if (closable) {
            "Fechar App Atual (${host.appLabel(pkg!!)})"
        } else {
            "Fechar App Atual (Nenhum)"
        }

        return listOf(
            MenuItem("Continuar") { close() },
            MenuItem("Alternar App (Alt+Tab)") { actions.switchPreviousApp(); close() },
            MenuItem("Tela Inicial") { actions.goHome(); close() },
            MenuItem(closeLabel, closable) { actions.closeApp(pkg!!); close() },
            MenuItem("Apps Rápidos  >", tag = TAG_SUB_APPS) {
                focusArea = FocusArea.SUB_LIST
                subListSelected = 0
                updateOverlay()
            }
        )
    }

    private fun subQuickAppItems(): List<MenuItem> {
        val items = mutableListOf<MenuItem>()
        val pinned = prefs.pinnedApps
        pinned.forEach { p ->
            items += MenuItem("${host.appLabel(p)}  [X]", tag = p) {
                actions.launchApp(p)
                close()
            }
        }
        items += MenuItem("+ Adicionar App") { openAppPickerModal() }
        return items
    }

    private fun systemItems(): List<MenuItem> {
        val muted = actions.isMuted()
        val pct = actions.volumePercent()
        val screenOff = prefs.internalScreenOff
        val perf = prefs.perfMode.coerceIn(0, 2)
        val fan = prefs.fanMode.coerceIn(0, 4)

        val isFanLocked = System.currentTimeMillis() < prefs.fanLockedUntil
        val remainingSec = if (isFanLocked) maxOf(1L, (prefs.fanLockedUntil - System.currentTimeMillis()) / 1000L) else 0L
        val fanLabel = if (isFanLocked) "Modo do Cooler: Esporte (🔒 ${remainingSec}s)" else "Modo do Cooler: ${FAN_NAMES[fan]}"

        return listOf(
            MenuItem(
                if (muted) "Volume:  MUDO" else "Volume:  $pct%",
                onLeft = { actions.adjustVolume(-1); updateOverlay() },
                onRight = { actions.adjustVolume(+1); updateOverlay() },
                progress = if (muted) 0 else pct,
            ) { actions.toggleMute(); updateOverlay() },
            MenuItem("Saída de Áudio (HDMI / Bluetooth)") {
                actions.openAudioOutputSettings()
                close()
            },
            MenuItem("Desligar Tela Interna: ${if (screenOff) "Sim" else "Não"}") {
                prefs.internalScreenOff = !prefs.internalScreenOff
                actions.setInternalScreenOff(prefs.internalScreenOff)
                updateOverlay()
            },
            MenuItem(
                "Perfil Desempenho: ${PERF_NAMES[perf]}",
                onLeft = { changePerfProfile(-1) },
                onRight = { changePerfProfile(+1) },
            ) { changePerfProfile(+1) },
            MenuItem(
                fanLabel,
                enabled = !isFanLocked,
                onLeft = { if (!isFanLocked) changeFanMode(-1) },
                onRight = { if (!isFanLocked) changeFanMode(+1) },
            ) { if (!isFanLocked) changeFanMode(+1) },
        )
    }

    private fun isPcApp(pkg: String?): Boolean {
        if (pkg == null) return false
        val lower = pkg.lowercase()
        return lower.contains("gamenative") || lower.contains("gamehub") || lower.contains("droiddeck")
    }

    private fun optionItems(): List<MenuItem> {
        val pkg = fgPackage
        val hasPkg = pkg != null && !host.isLauncher(pkg)
        val hasRule = hasPkg && prefs.hasAutoProfile(pkg!!)
        val perfName = PERF_NAMES[prefs.perfMode.coerceIn(0, 2)]
        val fanName = FAN_NAMES[prefs.fanMode.coerceIn(0, 4)]
        val dnd = actions.isDndEnabled()
        val timerLabel = SLEEP_TIMER_OPTIONS[sleepTimerOptionIndex]
        val thermalOn = prefs.thermalProtection
        val xboxP1On = prefs.xboxOnlyP1
        val hudOn = prefs.telemetryHud

        val autoLabel = if (hasPkg) {
            val name = host.appLabel(pkg!!)
            if (hasRule) "Auto-Perfil $name: LIGADO" else "Auto-Perfil $name: DESLIGADO (salvar $perfName / $fanName)"
        } else {
            "Auto-Perfil por App (Aguardando app)"
        }

        val items = mutableListOf(
            MenuItem("Não Perturbe: ${if (dnd) "Ativado" else "Desativado"}") {
                actions.toggleDnd()
                updateOverlay()
            },
            MenuItem(
                "Temporizador: $timerLabel",
                onLeft = { cycleSleepTimer(-1) },
                onRight = { cycleSleepTimer(+1) },
            ) { cycleSleepTimer(+1) },
            MenuItem(autoLabel, enabled = hasPkg) {
                if (hasPkg) {
                    if (hasRule) {
                        prefs.removeAutoProfile(pkg!!)
                    } else {
                        prefs.setAutoProfile(pkg!!, prefs.perfMode, prefs.fanMode)
                    }
                    updateOverlay()
                }
            },
            MenuItem("Proteção Térmica: ${if (thermalOn) "Ativada (85°C)" else "Desativada"}") {
                prefs.thermalProtection = !prefs.thermalProtection
                updateOverlay()
            },
            MenuItem("Somente Controle Xbox (P1): ${if (xboxP1On) "Ativado" else "Desativado"}") {
                prefs.xboxOnlyP1 = !prefs.xboxOnlyP1
                actions.setXboxOnlyP1(prefs.xboxOnlyP1)
                updateOverlay()
            },
            MenuItem("HUD de Telemetria: ${if (hudOn) "Ativado" else "Desativado"}") {
                prefs.telemetryHud = !prefs.telemetryHud
                updateOverlay()
            }
        )

        if (isPcApp(pkg)) {
            items += MenuItem("Mini-Pad PC  >", tag = TAG_SUB_MINIPAD) {
                focusArea = FocusArea.SUB_LIST
                subListSelected = 0
                updateOverlay()
            }
        }

        return items
    }

    private fun subPcMiniPadItems(): List<MenuItem> {
        return listOf(
            MenuItem("ESC") { actions.injectPcKeyCommand("input keyevent 111") },
            MenuItem("Enter") { actions.injectPcKeyCommand("input keyevent 66") },
            MenuItem("Alt+Enter") { actions.injectPcKeyCommand("input keycombination 113 66") },
            MenuItem("Alt+F4") { actions.injectPcKeyCommand("input keycombination 113 134") }
        )
    }

    private fun changePerfProfile(delta: Int) {
        val current = prefs.perfMode.coerceIn(0, 2)
        val next = Math.floorMod(current + delta, 3)
        prefs.perfMode = next
        actions.setPerformanceProfile(next)
        updateOverlay()
    }

    private fun changeFanMode(delta: Int) {
        if (System.currentTimeMillis() < prefs.fanLockedUntil) return
        val current = prefs.fanMode.coerceIn(0, 4)
        val next = Math.floorMod(current + delta, 5)
        prefs.fanMode = next
        actions.setFanMode(next)
        updateOverlay()
    }

    private fun cycleSleepTimer(delta: Int) {
        sleepTimerOptionIndex = Math.floorMod(sleepTimerOptionIndex + delta, SLEEP_TIMER_OPTIONS.size)
        handler.removeCallbacks(sleepRunnable)
        when (sleepTimerOptionIndex) {
            1 -> handler.postDelayed(sleepRunnable, 30 * 60 * 1000L)
            2 -> handler.postDelayed(sleepRunnable, 60 * 60 * 1000L)
        }
        updateOverlay()
    }

    // ---- Modais (Power & App Picker) ----

    private fun openPowerModal() {
        modalState = ModalState.POWER
        modalSelected = 0
        modalItems = listOf(
            MenuItem("Suspender") { actions.sleep(); close() },
            MenuItem("Reiniciar") {
                modalState = ModalState.POWER_CONFIRM_REBOOT
                modalSelected = 0
                updateOverlay()
            },
            MenuItem("Desligar") {
                modalState = ModalState.POWER_CONFIRM_SHUTDOWN
                modalSelected = 0
                updateOverlay()
            },
            MenuItem("Cancelar") { closeModal() }
        )
        updateOverlay()
    }

    private fun openAppPickerModal() {
        modalState = ModalState.APP_PICKER
        modalSelected = 0

        val pm = host.context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val list = pm.queryIntentActivities(launcherIntent, 0)
            .map { Pair(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.second }
            .sortedBy { it.first }

        modalItems = list.map { (appLabel, pkg) ->
            MenuItem(appLabel) {
                prefs.addPinnedApp(pkg)
                closeModal()
            }
        }
        updateOverlay()
    }

    private fun closeModal() {
        modalState = ModalState.NONE
        updateOverlay()
    }

    // ---- UI State Update ----

    private fun showTab(t: Int) {
        tab = t
        listItems = tabItems(t)
        listSelected = 0
        updateOverlay()
    }

    private fun updateOverlay() {
        if (!isOpen) return
        listItems = tabItems(tab)

        val pkg = fgPackage
        val appName = if (pkg != null) host.appLabel(pkg) else "Nenhum App"
        val sessionTime = host.foregroundAppSessionTimeFormatted()
        val mediaTrack = actions.currentMediaTrack()

        val mediaData = MediaCardData(
            appName = appName,
            sessionTime = sessionTime,
            trackTitle = mediaTrack.title,
            trackArtist = mediaTrack.artist,
            isPlaying = mediaTrack.isPlaying
        )

        val gItems = quickGridItems()
        val gSel = if (focusTarget == FocusTarget.SIDE_PANEL && focusArea == FocusArea.GRID) gridSelected else null
        val lSel = if (focusTarget == FocusTarget.SIDE_PANEL && focusArea == FocusArea.LIST) listSelected else null

        val showSubApps = (tab == TAB_CONTROLS && (focusArea == FocusArea.SUB_LIST || (focusArea == FocusArea.LIST && listItems.getOrNull(listSelected)?.tag == TAG_SUB_APPS)))
        val showSubPc = (tab == TAB_OPTIONS && (focusArea == FocusArea.SUB_LIST || (focusArea == FocusArea.LIST && listItems.getOrNull(listSelected)?.tag == TAG_SUB_MINIPAD)))

        subListItems = when {
            showSubApps -> subQuickAppItems()
            showSubPc -> subPcMiniPadItems()
            else -> emptyList()
        }
        val subSel = if (focusTarget == FocusTarget.SIDE_PANEL && focusArea == FocusArea.SUB_LIST) subListSelected else null

        val mediaFocused = (focusTarget == FocusTarget.MEDIA_CARD)

        val mData = when (modalState) {
            ModalState.POWER -> ModalDialogData("Opções de Energia", modalItems, modalSelected)
            ModalState.POWER_CONFIRM_SHUTDOWN -> ModalDialogData(
                "Desligar o Console?",
                listOf(
                    MenuItem("Cancelar") { closeModal() },
                    MenuItem("Confirmar Desligamento") { actions.shutdown(); close() }
                ),
                modalSelected
            )
            ModalState.POWER_CONFIRM_REBOOT -> ModalDialogData(
                "Reiniciar o Console?",
                listOf(
                    MenuItem("Cancelar") { closeModal() },
                    MenuItem("Confirmar Reinício") { actions.reboot(); close() }
                ),
                modalSelected
            )
            ModalState.APP_PICKER -> ModalDialogData("Adicionar App Rápido", modalItems, modalSelected)
            ModalState.NONE -> null
        }

        val telemetryData = if (prefs.telemetryHud) {
            TelemetryData(
                socTemp = actions.readSocTemperature(),
                fanName = FAN_NAMES[prefs.fanMode.coerceIn(0, 4)],
                thorBattery = actions.batteryPercent(),
                isCharging = actions.isCharging(),
                bypass = prefs.bypassCharging,
                limit80 = prefs.chargeLimit80,
                padBattery = host.controllerBatteryPercent()
            )
        } else null

        overlay.setPage(
            heading = null,
            tabs = TAB_LABELS,
            activeTab = tab,
            gridItems = gItems,
            gridSelected = gSel,
            items = listItems,
            listSelected = lSel,
            subListItems = if (showSubApps || showSubPc) subListItems else null,
            subListSelected = subSel,
            mediaData = mediaData,
            mediaFocused = mediaFocused,
            modalData = mData,
            telemetryData = telemetryData
        )
    }

    // ---- Modo Mouse ----

    private fun enterMouse() {
        isMouseMode = true
        mouse.start()
        overlay.enterMouseMode()
    }

    private fun exitMouse() {
        mouse.stop()
        isMouseMode = false
        overlay.exitMouseMode()
        updateOverlay()
    }

    // ---- Key Event Handler ----

    fun onKey(ev: KeyEvent): Boolean {
        val code = ev.keyCode

        if (ev.action == KeyEvent.ACTION_UP) {
            return pendingUp.remove(code) || isOpen
        }

        if (!isOpen) {
            if (GamepadFilter.isGuideCode(code)) {
                pendingUp += code
                if (ev.repeatCount == 0) open()
                return true
            }
            return false
        }

        pendingUp += code
        val first = ev.repeatCount == 0

        // Direct R2 digital press
        if (code == KeyEvent.KEYCODE_BUTTON_R2 && first) {
            triggerMediaAction { actions.playPause() }
            return true
        }

        if (isMouseMode) {
            if (first) {
                when (code) {
                    KeyEvent.KEYCODE_BUTTON_B,
                    KeyEvent.KEYCODE_BUTTON_MODE,
                    KeyEvent.KEYCODE_HOME,
                    KeyEvent.KEYCODE_BACK -> exitMouse()
                    KeyEvent.KEYCODE_BUTTON_L2 -> mouse.back()
                }
            }
            return true
        }

        // Modal Dialog navigation
        if (modalState != ModalState.NONE) {
            val currentModalList = when (modalState) {
                ModalState.POWER_CONFIRM_SHUTDOWN, ModalState.POWER_CONFIRM_REBOOT -> listOf(
                    MenuItem("Cancelar") { closeModal() },
                    MenuItem("Confirmar") {}
                )
                else -> modalItems
            }
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    modalSelected = Math.floorMod(modalSelected - 1, currentModalList.size)
                    updateOverlay()
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    modalSelected = Math.floorMod(modalSelected + 1, currentModalList.size)
                    updateOverlay()
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (first) {
                        if (modalState == ModalState.POWER_CONFIRM_SHUTDOWN) {
                            if (modalSelected == 0) closeModal() else { actions.shutdown(); close() }
                        } else if (modalState == ModalState.POWER_CONFIRM_REBOOT) {
                            if (modalSelected == 0) closeModal() else { actions.reboot(); close() }
                        } else {
                            modalItems.getOrNull(modalSelected)?.action?.invoke()
                        }
                    }
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (first) closeModal()
                }
            }
            return true
        }

        // Focus Media Card (`Y` toggle)
        if (code == KeyEvent.KEYCODE_BUTTON_Y && first) {
            focusTarget = if (focusTarget == FocusTarget.MEDIA_CARD) FocusTarget.SIDE_PANEL else FocusTarget.MEDIA_CARD
            updateOverlay()
            return true
        }

        if (focusTarget == FocusTarget.MEDIA_CARD) {
            when (code) {
                KeyEvent.KEYCODE_BUTTON_L1 -> if (first) triggerMediaAction { actions.previousTrack() }
                KeyEvent.KEYCODE_BUTTON_R1 -> if (first) triggerMediaAction { actions.nextTrack() }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) triggerMediaAction { actions.playPause() }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (first) { focusTarget = FocusTarget.SIDE_PANEL; updateOverlay() }
            }
            return true
        }

        // Focus Side Panel Navigation
        if (first) {
            when (code) {
                KeyEvent.KEYCODE_BUTTON_L1 -> {
                    tab = Math.floorMod(tab - 1, 3)
                    showTab(tab)
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_R1 -> {
                    tab = Math.floorMod(tab + 1, 3)
                    showTab(tab)
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_HOME -> {
                    close()
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (focusArea == FocusArea.SUB_LIST) {
                        focusArea = FocusArea.LIST
                        updateOverlay()
                    } else {
                        close()
                    }
                    return true
                }
            }
        }

        when (focusArea) {
            FocusArea.GRID -> {
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (gridSelected % 3 > 0) gridSelected -= 1
                        updateOverlay()
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (gridSelected % 3 < 2) gridSelected += 1
                        updateOverlay()
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (gridSelected in 0..2) {
                            gridSelected += 3
                        } else {
                            focusArea = FocusArea.TABS
                        }
                        updateOverlay()
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (gridSelected in 3..5) {
                            gridSelected -= 3
                            updateOverlay()
                        }
                    }
                    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (first) quickGridItems().getOrNull(gridSelected)?.action?.invoke()
                    }
                }
            }
            FocusArea.TABS -> {
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        tab = Math.floorMod(tab - 1, 3)
                        showTab(tab)
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        tab = Math.floorMod(tab + 1, 3)
                        showTab(tab)
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        focusArea = FocusArea.GRID
                        gridSelected = 4
                        updateOverlay()
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (listItems.isNotEmpty()) {
                            focusArea = FocusArea.LIST
                            listSelected = 0
                            updateOverlay()
                        }
                    }
                }
            }
            FocusArea.LIST -> {
                val current = listItems.getOrNull(listSelected)?.takeIf { it.enabled }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (listSelected > 0) {
                            listSelected -= 1
                        } else {
                            focusArea = FocusArea.TABS
                        }
                        updateOverlay()
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (listSelected < listItems.size - 1) {
                            listSelected += 1
                            updateOverlay()
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> current?.onLeft?.invoke()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if ((current?.tag == TAG_SUB_APPS || current?.tag == TAG_SUB_MINIPAD) && subListItems.isNotEmpty()) {
                            focusArea = FocusArea.SUB_LIST
                            subListSelected = 0
                            updateOverlay()
                        } else {
                            current?.onRight?.invoke()
                        }
                    }
                    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (first) {
                            if (current?.tag == TAG_SUB_APPS || current?.tag == TAG_SUB_MINIPAD) {
                                focusArea = FocusArea.SUB_LIST
                                subListSelected = 0
                                updateOverlay()
                            } else {
                                current?.action?.invoke()
                            }
                        }
                    }
                }
            }
            FocusArea.SUB_LIST -> {
                val currentSub = subListItems.getOrNull(subListSelected)?.takeIf { it.enabled }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (subListSelected > 0) {
                            subListSelected -= 1
                            updateOverlay()
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (subListSelected < subListItems.size - 1) {
                            subListSelected += 1
                            updateOverlay()
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        focusArea = FocusArea.LIST
                        updateOverlay()
                    }
                    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (first) currentSub?.action?.invoke()
                    }
                    KeyEvent.KEYCODE_BUTTON_X -> {
                        if (first && currentSub?.tag != null) {
                            val pkg = currentSub.tag as String
                            prefs.removePinnedApp(pkg)
                            if (subListSelected >= subListItems.size - 1) {
                                subListSelected = maxOf(0, subListItems.size - 2)
                            }
                            updateOverlay()
                        }
                    }
                }
            }
        }

        return true
    }
}
