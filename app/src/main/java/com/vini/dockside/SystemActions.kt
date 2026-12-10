package com.vini.dockside

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class MediaTrackInfo(
    val title: String?,
    val artist: String?,
    val isPlaying: Boolean
)

/** Ações do menu: fechar app, Home, suspender, desligar, volume/mídia, bateria e gestos do mouse. */
class SystemActions(private val service: AccessibilityService) {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val audio: AudioManager = service.getSystemService(AudioManager::class.java)
    private val battery: BatteryManager = service.getSystemService(BatteryManager::class.java)
    private val notificationManager: NotificationManager = service.getSystemService(NotificationManager::class.java)
    private val wifiManager: WifiManager? = service.applicationContext.getSystemService(WifiManager::class.java)

    private val PERF_LABELS = listOf("Padrão", "Desempenho", "Alto Desempenho")

    @Volatile
    private var shell: PrivilegedShell? = null

    @Volatile
    var onMediaStateChanged: (() -> Unit)? = null

    private var activeController: MediaController? = null

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            main.post { onMediaStateChanged?.invoke() }
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            main.post { onMediaStateChanged?.invoke() }
        }
    }

    private fun shell(): PrivilegedShell = shell ?: Shells.pick().also { shell = it }

    private val packageRegex = Regex("^[A-Za-z0-9_.]+$")

    fun closeApp(pkg: String) {
        if (!packageRegex.matches(pkg)) return
        io.execute {
            val sh = shell()
            if (sh.run("am force-stop $pkg")) {
                KeyLog.note("force-stop via ${sh.label}: $pkg")
                return@execute
            }
            main.post {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                main.postDelayed({
                    service.getSystemService(ActivityManager::class.java)
                        ?.killBackgroundProcesses(pkg)
                    KeyLog.note("killBackgroundProcesses: $pkg")
                }, 700)
            }
        }
    }

    fun goHome(): Boolean = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)

    fun back(): Boolean = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)

    fun launchApp(pkg: String) {
        try {
            val intent = service.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent != null) service.startActivity(intent)
        } catch (e: Exception) {
            KeyLog.note("launchApp error: ${e.message}")
        }
    }

    fun switchPreviousApp() {
        main.post {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            main.postDelayed({
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            }, 300)
        }
    }

    fun sleep() {
        io.execute {
            val sh = shell()
            if (sh.run("input keyevent KEYCODE_SLEEP")) return@execute
            main.post {
                if (Build.VERSION.SDK_INT >= 28) {
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                }
            }
        }
    }

    fun reboot() {
        io.execute {
            val sh = shell()
            if (sh.run("svc power reboot") || sh.run("reboot")) {
                KeyLog.note("reboot via ${sh.label}")
                return@execute
            }
            main.post {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            }
        }
    }

    fun shutdown() {
        io.execute {
            val sh = shell()
            if (sh.run("svc power shutdown") || sh.run("reboot -p")) {
                KeyLog.note("desligar via ${sh.label}")
                return@execute
            }
            main.post {
                val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
                KeyLog.note("desligar: dialogo de energia (${if (ok) "ok" else "falhou"})")
            }
        }
    }

    // ---- Wi-Fi & Bluetooth & Captura de Tela ----

    fun isWifiEnabled(): Boolean = wifiManager?.isWifiEnabled ?: false

    fun toggleWifi(onUnprivileged: () -> Unit = {}) {
        val target = !isWifiEnabled()
        io.execute {
            val sh = shell()
            if (sh.run("svc wifi ${if (target) "enable" else "disable"}")) {
                KeyLog.note("wifi via shell: $target")
                return@execute
            }
            main.post {
                onUnprivileged()
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val panelIntent = Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        service.startActivity(panelIntent)
                    } else {
                        val wifiIntent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        service.startActivity(wifiIntent)
                    }
                } catch (e: Exception) {
                    KeyLog.note("erro ao abrir config wifi: ${e.message}")
                }
            }
        }
    }

    fun isBluetoothEnabled(): Boolean {
        return try {
            val adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
            if (adapter != null) adapter.isEnabled
            else Settings.Global.getInt(service.contentResolver, Settings.Global.BLUETOOTH_ON, 0) == 1
        } catch (_: Throwable) {
            Settings.Global.getInt(service.contentResolver, Settings.Global.BLUETOOTH_ON, 0) == 1
        }
    }

    fun openBluetoothSettings() {
        try {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            service.startActivity(intent)
        } catch (e: Exception) {
            KeyLog.note("erro bluetooth settings: ${e.message}")
        }
    }

    fun takeScreenshot(delayMs: Long = 150L) {
        main.postDelayed({
            if (Build.VERSION.SDK_INT >= 28) {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            }
        }, delayMs)
    }

    // ---- Volume & Mídia ----

    private var shownPercent = -1

    private fun maxIndex(): Int = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private fun percentToIndex(percent: Int): Int =
        (percent * maxIndex() / 100f).roundToInt().coerceIn(0, maxIndex())

    fun volumePercent(): Int {
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (shownPercent in 0..100 && percentToIndex(shownPercent) == current) return shownPercent
        shownPercent = (current * 100f / maxIndex()).roundToInt().coerceIn(0, 100)
        return shownPercent
    }

    fun isMuted(): Boolean = audio.isStreamMute(AudioManager.STREAM_MUSIC)

    fun adjustVolume(direction: Int) {
        try {
            val flag = AudioManager.FLAG_SHOW_UI
            if (direction > 0) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, flag)
            } else {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, flag)
            }
            shownPercent = volumePercent()
        } catch (e: Exception) {
            KeyLog.note("adjustVolume error: ${e.message}")
        }
    }

    fun setVolumePercent(percent: Int) {
        val target = percent.coerceIn(0, 100)
        try {
            if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            }
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, percentToIndex(target), AudioManager.FLAG_SHOW_UI)
            shownPercent = target
        } catch (e: SecurityException) {
            KeyLog.note("volume negado: ${e.message}")
        }
    }

    fun toggleMute() {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
    }

    fun sendMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    fun playPause() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    fun previousTrack() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    fun nextTrack() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)

    fun isNotificationListenerGranted(): Boolean {
        val pkg = service.packageName
        val flat = Settings.Secure.getString(service.contentResolver, "enabled_notification_listeners") ?: ""
        return flat.contains(pkg)
    }

    fun openNotificationListenerSettings() {
        try {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            service.startActivity(intent)
        } catch (e: Exception) {
            KeyLog.note("erro ao abrir notification listener settings: ${e.message}")
        }
    }

    fun currentMediaTrack(): MediaTrackInfo {
        try {
            val mm = service.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val cn = ComponentName(service, DocksideMediaListener::class.java)
            val controllers = mm?.getActiveSessions(cn) ?: emptyList<MediaController>()
            val controller = controllers.firstOrNull()

            if (controller != activeController) {
                activeController?.unregisterCallback(mediaCallback)
                activeController = controller
                controller?.registerCallback(mediaCallback)
            }

            if (controller == null) return MediaTrackInfo(null, null, audio.isMusicActive)

            val metadata = controller.metadata
            val state = controller.playbackState
            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_AUTHOR)
            val isPlaying = state?.state == PlaybackState.STATE_PLAYING || audio.isMusicActive
            return MediaTrackInfo(title, artist, isPlaying)
        } catch (_: Throwable) {
            return MediaTrackInfo(null, null, audio.isMusicActive)
        }
    }

    // ---- Não Perturbe (DND) ----

    fun isDndEnabled(): Boolean {
        return notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    fun toggleDnd() {
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            try {
                val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                service.startActivity(intent)
            } catch (e: Exception) {
                KeyLog.note("DND access intent failed: ${e.message}")
            }
            return
        }
        val targetFilter = if (isDndEnabled()) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        }
        notificationManager.setInterruptionFilter(targetFilter)
    }

    // ---- Hardware Thor (Bypass Charging, Limite 80%, Tela Interna, Perfil, Fan) ----

    fun setDirectPower(enabled: Boolean) {
        val valStr = if (enabled) "1" else "0"
        io.execute {
            shell().run("settings put system charging_bypass $valStr") ||
                shell().run("echo $valStr > /sys/class/power_supply/battery/charging_enabled")
        }
    }

    fun setChargeLimit80(enabled: Boolean) {
        val valStr = if (enabled) "1" else "0"
        io.execute {
            shell().run("settings put system charge_limit_80 $valStr") ||
                shell().run("echo ${if (enabled) 80 else 100} > /sys/class/power_supply/battery/charge_control_limit_max")
        }
    }

    fun setInternalScreenOff(off: Boolean) {
        io.execute {
            val sh = shell()
            if (off) {
                sh.run("settings put system screen_brightness_mode 0")
                sh.run("settings put system screen_brightness 0")
            } else {
                sh.run("settings put system screen_brightness 150")
            }
            KeyLog.note("[screen] setInternalScreenOff off=$off")
        }
    }

    fun setPerformanceProfile(mode: Int) {
        val targetMode = mode.coerceIn(0, 2)
        io.execute {
            val sh = shell()

            val sp = service.getSharedPreferences("dockside", Context.MODE_PRIVATE)
            val currentFan = sp.getInt("fan_mode", 2)
            if (targetMode == 2 && currentFan == 0) {
                setFanMode(2)
                sp.edit().putInt("fan_mode", 2).apply()
                KeyLog.note("[perf] Regra de segurança: cooler ajustado para Inteligente ao ativar Alto Desempenho")
            }

            sh.run("settings put system performance_mode $targetMode")
            sh.run("settings put system ayn_performance_mode $targetMode")
            sh.run("settings put system custom_performance_mode $targetMode")
            sh.run("setprop sys.performance.mode $targetMode")
            sh.run("am broadcast -a com.ayn.system.PERFORMANCE_MODE_CHANGED --ei mode $targetMode")
            sh.run("am broadcast -a com.ayn.setting.PERFORMANCE_CHANGED --ei mode $targetMode")

            val label = PERF_LABELS.getOrNull(targetMode) ?: "Desconhecido"
            KeyLog.note("[perf] setPerformanceProfile target=$targetMode label=$label")
        }
    }

    fun getPerformanceProfile(): Int {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", "settings get system performance_mode"))
            val text = proc.inputStream.bufferedReader().use { it.readText() }.trim()
            val modeVal = text.toIntOrNull() ?: -1
            if (modeVal in 0..2) modeVal else -1
        } catch (_: Throwable) {
            -1
        }
    }

    fun setFanMode(mode: Int) {
        val targetMode = mode.coerceIn(0, 4)
        io.execute {
            val sh = shell()
            sh.run("settings put system fan_mode $targetMode")
            sh.run("settings put system custom_fan_mode $targetMode")
            sh.run("setprop sys.fan.mode $targetMode")
            sh.run("am broadcast -a com.ayn.system.FAN_MODE_CHANGED --ei mode $targetMode")
            sh.run("am broadcast -a com.ayn.setting.FAN_CHANGED --ei mode $targetMode")
            KeyLog.note("[fan] setFanMode target=$targetMode")
        }
    }

    fun setXboxOnlyP1(enabled: Boolean) {
        io.execute {
            val valStr = if (enabled) "1" else "0"
            shell().run("settings put system disable_internal_gamepad $valStr")
        }
    }

    fun readSocTemperature(): Float {
        try {
            val dir = File("/sys/class/thermal")
            val zones = dir.listFiles { _, name -> name.startsWith("thermal_zone") } ?: return 0f
            var sum = 0f
            var count = 0
            for (z in zones) {
                val typeFile = File(z, "type")
                if (!typeFile.exists()) continue
                val type = typeFile.readText().trim().lowercase()
                if (type.contains("cpu") || type.contains("soc") || type.contains("tsens") || type.contains("ap")) {
                    val tempFile = File(z, "temp")
                    if (!tempFile.exists()) continue
                    val raw = tempFile.readText().trim().toFloatOrNull() ?: continue
                    val temp = if (raw > 1000f) raw / 1000f else raw
                    if (temp in 20f..110f) {
                        sum += temp
                        count++
                    }
                }
            }
            if (count > 0) return sum / count
        } catch (_: Throwable) {}
        return 0f
    }

    fun injectPcKeyCommand(cmd: String) {
        io.execute {
            shell().run(cmd)
        }
    }

    fun openAudioOutputSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val intent = Intent("android.settings.PANEL_MEDIA_OUTPUT").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                service.startActivity(intent)
            } else {
                val intent = Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                service.startActivity(intent)
            }
        } catch (e: Exception) {
            val intent = Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { service.startActivity(intent) } catch (_: Exception) {}
        }
    }

    // ---- Bateria & Gestos Mouse ----

    fun batteryPercent(): Int? {
        val v = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (v in 0..100) v else null
    }

    fun isCharging(): Boolean = battery.isCharging

    fun tap(displayId: Int, x: Float, y: Float, onResult: (Boolean) -> Unit = {}) {
        val path = Path().apply { moveTo(x, y) }
        dispatchStroke(displayId, path, 50L, onResult)
    }

    fun swipe(
        displayId: Int,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        durationMs: Long,
        onResult: (Boolean) -> Unit = {},
    ) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        dispatchStroke(displayId, path, durationMs, onResult)
    }

    private fun dispatchStroke(
        displayId: Int,
        path: Path,
        durationMs: Long,
        onResult: (Boolean) -> Unit,
    ) {
        val builder = GestureDescription.Builder()
        if (Build.VERSION.SDK_INT >= 32) builder.setDisplayId(displayId)
        builder.addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
        val dispatched = service.dispatchGesture(
            builder.build(),
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = onResult(true)
                override fun onCancelled(gestureDescription: GestureDescription?) = onResult(false)
            },
            null
        )
        if (!dispatched) onResult(false)
    }
}
