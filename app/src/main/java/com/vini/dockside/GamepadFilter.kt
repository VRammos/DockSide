package com.vini.dockside

import android.view.InputDevice
import android.view.KeyEvent

object GamepadFilter {
    private const val VENDOR_MICROSOFT = 0x045e

    /** Códigos com que o Guide pode chegar (BUTTON_MODE ou, em alguns casos, HOME). */
    fun isGuideCode(code: Int) =
        code == KeyEvent.KEYCODE_BUTTON_MODE || code == KeyEvent.KEYCODE_HOME

    fun isGamepadKey(code: Int): Boolean {
        return when (code) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ENTER -> true
            else -> false
        }
    }

    fun isGamepad(ev: KeyEvent): Boolean {
        val d = ev.device
        val source = ev.source or (d?.sources ?: 0)
        return (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD ||
            isGamepadKey(ev.keyCode)
    }

    /**
     * Controle Xbox: vendor da Microsoft OU nome que o identifica. Por Bluetooth
     * alguns controles Xbox reportam outro vendor (ex.: 0x2020) mas mantêm o nome
     * "Xbox Wireless Controller".
     */
    private fun isXboxController(d: InputDevice): Boolean =
        d.vendorId == VENDOR_MICROSOFT ||
            d.name.contains("xbox", ignoreCase = true) ||
            d.name.contains("microsoft", ignoreCase = true)

    private fun isMicrosoftGuide(ev: KeyEvent): Boolean {
        val d = ev.device ?: return false
        return isXboxController(d) && isGuideCode(ev.keyCode)
    }

    /**
     * Vale a pena olhar/registrar? Gamepads, ou um Guide vindo de dispositivo
     * Microsoft que não se declara gamepad. Teclado comum nunca entra.
     */
    fun relevant(ev: KeyEvent): Boolean = isGamepad(ev) || isMicrosoftGuide(ev) || isGamepadKey(ev.keyCode)

    /** Aceita o evento (por padrão só controle Xbox, ignorando os botões do Thor). */
    fun accept(ev: KeyEvent, anyGamepad: Boolean): Boolean {
        if (isMicrosoftGuide(ev)) return true
        val dev = ev.device
        if (dev == null) return isGamepadKey(ev.keyCode)
        if (!isGamepad(ev) && !isGamepadKey(ev.keyCode)) return false
        return anyGamepad || isXboxController(dev)
    }

    /** Mesmo critério, para eventos de movimento (direcional/analógico). */
    fun acceptDevice(d: InputDevice?, anyGamepad: Boolean): Boolean {
        d ?: return false
        val s = d.sources
        val gamepad = (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (s and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
        if (!gamepad) return false
        return anyGamepad || isXboxController(d)
    }
}
