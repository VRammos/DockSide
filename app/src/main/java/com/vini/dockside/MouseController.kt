package com.vini.dockside

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Modo Mouse: o analógico esquerdo move o cursor na tela externa, RT clica, LT volta e o
 * analógico direito rola a página.
 *
 * Os eixos chegam como MotionEvent pela View do overlay (ver MenuOverlay.onMotion).
 * Um evento de eixo só é enviado quando o valor MUDA, então o movimento contínuo e a
 * rolagem são feitos por um ticker de ~60 quadros/s que lê o último valor dos analógicos.
 * Os gatilhos também podem chegar como KEYCODE_BUTTON_R2/L2 (tratado no MenuController).
 */
class MouseController(
    private val overlay: MenuOverlay,
    private val actions: SystemActions,
    private val accepts: (InputDevice?) -> Boolean,
) {
    private companion object {
        const val FRAME_MS = 16L
        const val DEADZONE = 0.18f
        /** Fração do maior lado da tela percorrida por segundo com o analógico no máximo. */
        const val MAX_SPEED_SCREENS_PER_SEC = 0.6f
        const val TRIGGER_ON = 0.6f
        const val TRIGGER_OFF = 0.3f
        /** Evita clique duplo quando o controle manda eixo E tecla para o mesmo gatilho. */
        const val DEBOUNCE_MS = 200L

        // Rolagem (analógico direito)
        const val SCROLL_DEADZONE = 0.25f
        const val SCROLL_GESTURE_MS = 120L
        const val SCROLL_COOLDOWN_MS = 200L
        /** Se o callback do gesto nunca voltar, libera o próximo disparo depois disso. */
        const val SCROLL_STALE_MS = 1000L
        /** Comprimento do arrasto, como fração do maior lado da tela (mín. e máx.). */
        const val SCROLL_MIN_FRACTION = 0.08f
        const val SCROLL_MAX_FRACTION = 0.25f
    }

    var active = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var x = 0f
    private var y = 0f
    private var axisX = 0f
    private var axisY = 0f
    private var scrollH = 0f
    private var scrollV = 0f
    private var rtDown = false
    private var ltDown = false
    private var lastTick = 0L
    private var lastClickAt = 0L
    private var lastBackAt = 0L
    private var lastScrollAt = 0L
    private var scrollInFlight = false
    private var loggedFirstMotion = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!active) return
            step()
            handler.postDelayed(this, FRAME_MS)
        }
    }

    fun start() {
        val (w, h) = overlay.screenSize()
        x = w / 2f
        y = h / 2f
        axisX = 0f
        axisY = 0f
        scrollH = 0f
        scrollV = 0f
        rtDown = false
        ltDown = false
        scrollInFlight = false
        loggedFirstMotion = false
        active = true
        overlay.enterMouseMode()
        overlay.setCursor(x, y)
        lastTick = SystemClock.uptimeMillis()
        handler.post(ticker)
        KeyLog.note("modo mouse ligado (tela ${overlay.displayId}, ${w}x$h)")
    }

    fun stop() {
        if (!active) return
        active = false
        handler.removeCallbacks(ticker)
        overlay.exitMouseMode()
        KeyLog.note("modo mouse desligado")
    }

    /** Chamado pela View do overlay. Retorna true quando consumiu o evento. */
    fun onMotion(ev: MotionEvent): Boolean {
        if (!active || !ev.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        if (!accepts(ev.device)) return false
        if (ev.action != MotionEvent.ACTION_MOVE) return true

        axisX = ev.getAxisValue(MotionEvent.AXIS_X)
        axisY = ev.getAxisValue(MotionEvent.AXIS_Y)
        // Analógico direito: Z = horizontal, RZ = vertical.
        scrollH = ev.getAxisValue(MotionEvent.AXIS_Z)
        scrollV = ev.getAxisValue(MotionEvent.AXIS_RZ)
        val rt = max(ev.getAxisValue(MotionEvent.AXIS_RTRIGGER), ev.getAxisValue(MotionEvent.AXIS_GAS))
        val lt = max(ev.getAxisValue(MotionEvent.AXIS_LTRIGGER), ev.getAxisValue(MotionEvent.AXIS_BRAKE))

        if (!loggedFirstMotion) {
            loggedFirstMotion = true
            KeyLog.note(
                "mouse: 1o eixo de ${ev.device?.name} x=$axisX y=$axisY z=$scrollH rz=$scrollV lt=$lt rt=$rt"
            )
        }

        if (!rtDown && rt > TRIGGER_ON) {
            rtDown = true
            leftClick()
        } else if (rtDown && rt < TRIGGER_OFF) {
            rtDown = false
        }
        if (!ltDown && lt > TRIGGER_ON) {
            ltDown = true
            back()
        } else if (ltDown && lt < TRIGGER_OFF) {
            ltDown = false
        }
        return true
    }

    /** RT (clique esquerdo): toque curto na posição do cursor, na tela externa. */
    fun leftClick() {
        val now = SystemClock.uptimeMillis()
        if (now - lastClickAt < DEBOUNCE_MS) return
        lastClickAt = now
        val p = overlay.cursorOnScreen(x, y)
        val display = overlay.displayId
        actions.tap(display, p.x, p.y) { ok ->
            KeyLog.note("clique (${p.x.toInt()},${p.y.toInt()}) tela $display: ${if (ok) "ok" else "falhou"}")
        }
    }

    /** LT (clique direito): botão Voltar do sistema. */
    fun back() {
        val now = SystemClock.uptimeMillis()
        if (now - lastBackAt < DEBOUNCE_MS) return
        lastBackAt = now
        actions.back()
    }

    private fun step() {
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastTick).coerceAtMost(50L) / 1000f
        lastTick = now
        moveCursor(dt)
        scroll(now)
    }

    private fun moveCursor(dt: Float) {
        val mag = hypot(axisX, axisY)
        if (mag <= DEADZONE) return
        val norm = ((mag - DEADZONE) / (1f - DEADZONE)).coerceIn(0f, 1f)
        val (w, h) = overlay.screenSize()
        // Curva quadrática: precisão perto do centro, velocidade na ponta.
        val speed = max(w, h) * MAX_SPEED_SCREENS_PER_SEC * norm * norm
        x = (x + axisX / mag * speed * dt).coerceIn(0f, (w - 1).toFloat())
        y = (y + axisY / mag * speed * dt).coerceIn(0f, (h - 1).toFloat())
        overlay.setCursor(x, y)
    }

    /**
     * Rolagem pelo analógico direito: a cada [SCROLL_COOLDOWN_MS] dispara um arrasto de
     * [SCROLL_GESTURE_MS] a partir do cursor, no sentido OPOSTO ao do analógico (direção
     * natural de leitura: para baixo no analógico = dedo sobe = a página desce).
     * Só um arrasto por vez, para um não cancelar o anterior.
     */
    private fun scroll(now: Long) {
        val h = if (abs(scrollH) > SCROLL_DEADZONE) scrollH else 0f
        val v = if (abs(scrollV) > SCROLL_DEADZONE) scrollV else 0f
        if (h == 0f && v == 0f) return

        if (scrollInFlight && now - lastScrollAt > SCROLL_STALE_MS) scrollInFlight = false
        if (scrollInFlight || now - lastScrollAt < SCROLL_COOLDOWN_MS) return
        lastScrollAt = now

        val (w, hgt) = overlay.screenSize()
        val len = hypot(h, v)
        val norm = ((max(abs(h), abs(v)) - SCROLL_DEADZONE) / (1f - SCROLL_DEADZONE)).coerceIn(0f, 1f)
        val dist = max(w, hgt) *
            (SCROLL_MIN_FRACTION + (SCROLL_MAX_FRACTION - SCROLL_MIN_FRACTION) * norm)
        val maxX = (w - 1).toFloat()
        val maxY = (hgt - 1).toFloat()

        var sx = x
        var sy = y
        var ex = sx - h / len * dist
        var ey = sy - v / len * dist
        // Se o fim do arrasto sair da tela, desloca também o começo para manter o comprimento.
        val cx = ex.coerceIn(0f, maxX)
        val cy = ey.coerceIn(0f, maxY)
        sx = (sx - (ex - cx)).coerceIn(0f, maxX)
        sy = (sy - (ey - cy)).coerceIn(0f, maxY)
        ex = cx
        ey = cy

        val a = overlay.cursorOnScreen(sx, sy)
        val b = overlay.cursorOnScreen(ex, ey)
        scrollInFlight = true
        actions.swipe(overlay.displayId, a.x, a.y, b.x, b.y, SCROLL_GESTURE_MS) { ok ->
            scrollInFlight = false
            if (!ok) KeyLog.note("rolagem falhou")
        }
    }
}
