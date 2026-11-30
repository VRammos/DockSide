package com.vini.dockside

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.ActivityManager
import android.app.NotificationManager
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

    @Volatile
    private var shell: PrivilegedShell? = null

    private fun shell(): PrivilegedShell = shell ?: Shells.pick().also { shell = it }

    private val packageRegex = Regex("^[A-Za-z0-9_.]+$")

    fun closeApp(pkg: String) {
        if (!packageRegex.matches(pkg)) return
        io.execute {
            if (ShizukuHelper.runCommand("am force-stop $pkg")) {
                KeyLog.note("force-stop via Shizuku: $pkg")
                return@execute
            }
            val sh = shell()
            if (sh.available() && sh.run("am force-stop $pkg")) {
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
            if (ShizukuHelper.runCommand("input keyevent KEYCODE_SLEEP")) return@execute
            val sh = shell()
            if (sh.available() && sh.run("input keyevent KEYCODE_SLEEP")) return@execute
            main.post {
                if (Build.VERSION.SDK_INT >= 28) {
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                }
            }
        }
    }

    fun reboot() {
        io.execute {
            if (ShizukuHelper.runCommand("svc power reboot")) {
                KeyLog.note("reboot via Shizuku")
                return@execute
            }
            val sh = shell()
            if (sh.available() && sh.run("reboot")) {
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
            if (ShizukuHelper.runCommand("svc power shutdown")) {
                KeyLog.note("desligar via Shizuku")
                return@execute
            }
            val sh = shell()
            if (sh.available() && (sh.run("svc power shutdown") || sh.run("reboot -p"))) {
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

    fun toggleWifi() {
        val target = !isWifiEnabled()
        io.execute {
            if (ShizukuHelper.runCommand("svc wifi ${if (target) "enable" else "disable"}")) {
                KeyLog.note("wifi via Shizuku: $target")
                return@execute
            }
            main.post {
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
        val base = volumePercent()
        val target = if (direction > 0) (base / 5 + 1) * 5 else ((base + 4) / 5 - 1) * 5
        setVolumePercent(target)
    }

    fun setVolumePercent(percent: Int) {
        val target = percent.coerceIn(0, 100)
        try {
            if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            }
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, percentToIndex(target), 0)
            shownPercent = target
        } catch (e: SecurityException) {
            KeyLog.note("volume negado: ${e.message}")
        }
    }

    fun toggleMute() {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
    }

    fun sendMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    fun playPause() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    fun previousTrack() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    fun nextTrack() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)

    fun currentMediaTrack(): MediaTrackInfo {
        try {
            val mm = service.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val controllers = mm?.getActiveSessions(null) ?: emptyList<MediaController>()
            val controller = controllers.firstOrNull() ?: return MediaTrackInfo(null, null, audio.isMusicActive)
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

    // ---- Hardware Thor (Bypass Charging, Tela Interna, Perfil, Fan) ----

    fun setDirectPower(enabled: Boolean) {
        val valStr = if (enabled) "1" else "0"
        io.execute {
            ShizukuHelper.runCommand("settings put system charging_bypass $valStr") ||
                shell().run("settings put system charging_bypass $valStr")
        }
    }

    fun setInternalScreenOff(off: Boolean) {
        val valStr = if (off) "0" else "255"
        io.execute {
            ShizukuHelper.runCommand("settings put system screen_brightness $valStr") ||
                shell().run("settings put system screen_brightness $valStr")
        }
    }

    fun setPerformanceProfile(mode: Int) {
        io.execute {
            ShizukuHelper.runCommand("settings put system performance_mode $mode") ||
                shell().run("settings put system performance_mode $mode")
        }
    }

    fun setFanMode(mode: Int) {
        io.execute {
            ShizukuHelper.runCommand("settings put system fan_mode $mode") ||
                shell().run("settings put system fan_mode $mode")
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
