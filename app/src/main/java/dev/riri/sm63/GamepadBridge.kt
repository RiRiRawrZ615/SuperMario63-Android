package dev.riri.sm63

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Watches for gamepads and maps them onto the same key surface the touch
 * overlay uses, so the game sees one consistent input layer.
 *
 * Platform facts this relies on:
 *  - Gamepad face buttons and d-pads arrive as KeyEvents (KEYCODE_BUTTON_*,
 *    KEYCODE_DPAD_*); axes and hats arrive as generic MotionEvents.
 *  - Any connected device reporting isGamepadDevice flips the touch overlay
 *    off (callback), and back on when it leaves.
 *
 * Mapping (standard gamepad):
 *  left stick / hat / d-pad -> arrow keys
 *  A/L1 -> Z, B -> X (spin), X/R1/R2 -> C (action/fludd), Y -> DPAD_UP (jump)
 *  START/SELECT -> P (pause), L2 -> MINUS (zoom out), L3/R3 -> zoom out/in
 *  (SM63 jumps on UP, not Z; R1/R2 join X so fludd works whichever code
 *   a controller reports for that button.)
 */
class GamepadBridge(
    private val context: Context,
    private val onGamepadPresenceChanged: (connected: Boolean) -> Unit
) {

    private val handler = Handler(Looper.getMainLooper())

    /** KeyInjector is created after the WebView exists; set via attachInjector. */
    @Volatile
    private var injector: KeyInjector? = null

    /** Arrow keycodes currently held from stick/hat, so we release exactly once. */
    private val axisKeys = mutableSetOf<Int>()

    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshPresence()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshPresence()
        override fun onInputDeviceChanged(deviceId: Int) = Unit
    }

    private val inputManager: InputManager? =
        context.getSystemService(Context.INPUT_SERVICE) as? InputManager

    fun attachInjector(injector: KeyInjector) {
        this.injector = injector
    }

    fun resume() {
        inputManager?.registerInputDeviceListener(listener, handler)
        refreshPresence()
    }

    fun pause() {
        runCatching { inputManager?.unregisterInputDeviceListener(listener) }
        releaseAll()
    }

    fun shutdown() = pause()

    @Volatile
    private var lastPresence = false

    private fun refreshPresence() {
        val ids = InputDevice.getDeviceIds().toList()
        val pads = ids.filter { isGamepad(it) }
        lastPresence = pads.isNotEmpty()
        android.util.Log.i(
            "SM63IN",
            "presence: devices=$ids gamepads=$pads sources=" +
                ids.joinToString { id ->
                    val d = InputDevice.getDevice(id)
                    "${d?.name}:${d?.sources}:virt=${d?.isVirtual}"
                }
        )
        onGamepadPresenceChanged(pads.isNotEmpty())
        if (pads.isEmpty()) releaseAll()
    }

    /** Gamepad keys (d-pad, face buttons). Consumed here; the WebView never sees them. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!isFromGamepad(event.deviceId)) return false
        val inj = injector ?: return false
        val mapped = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> KeyEvent.KEYCODE_DPAD_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_Z
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_X
            KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_C
            KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_DPAD_UP
            KeyEvent.KEYCODE_BUTTON_START -> KeyEvent.KEYCODE_P
            KeyEvent.KEYCODE_BUTTON_L1 -> KeyEvent.KEYCODE_Z
            KeyEvent.KEYCODE_BUTTON_THUMBL -> KeyEvent.KEYCODE_MINUS
            KeyEvent.KEYCODE_BUTTON_THUMBR -> KeyEvent.KEYCODE_EQUALS
            KeyEvent.KEYCODE_BUTTON_R1 -> KeyEvent.KEYCODE_C
            KeyEvent.KEYCODE_BUTTON_L2 -> KeyEvent.KEYCODE_MINUS
            KeyEvent.KEYCODE_BUTTON_R2 -> KeyEvent.KEYCODE_C
            KeyEvent.KEYCODE_BUTTON_SELECT -> KeyEvent.KEYCODE_P
            else -> return false
        }
        // Belt-and-braces hide: any event from a pad while we still think
        // none is connected means the presence callback missed something.
        if (!lastPresence) refreshPresence()
        when (event.action) {
            KeyEvent.ACTION_DOWN -> inj.inject(mapped, true)
            KeyEvent.ACTION_UP -> inj.inject(mapped, false)
            else -> return true // swallow repeats
        }
        return true
    }

    /** Sticks and hats. Digital 4-way: the game only reads key-held states anyway. */
    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_CLASS_JOYSTICK == 0) return false
        if (!isFromGamepad(event.deviceId)) return false
        if (!lastPresence) refreshPresence()
        val inj = injector ?: return false
        val dead = 0.35f

        val dx = safeAxis(event, MotionEvent.AXIS_X)
        val dy = safeAxis(event, MotionEvent.AXIS_Y)
        hold(inj, KeyEvent.KEYCODE_DPAD_LEFT, dx < -dead)
        hold(inj, KeyEvent.KEYCODE_DPAD_RIGHT, dx > dead)
        hold(inj, KeyEvent.KEYCODE_DPAD_UP, dy < -dead)
        hold(inj, KeyEvent.KEYCODE_DPAD_DOWN, dy > dead)

        val hatX = safeAxis(event, MotionEvent.AXIS_HAT_X)
        val hatY = safeAxis(event, MotionEvent.AXIS_HAT_Y)
        if (hatX != 0f || hatY != 0f) {
            hold(inj, KeyEvent.KEYCODE_DPAD_LEFT, hatX < -dead)
            hold(inj, KeyEvent.KEYCODE_DPAD_RIGHT, hatX > dead)
            hold(inj, KeyEvent.KEYCODE_DPAD_UP, hatY < -dead)
            hold(inj, KeyEvent.KEYCODE_DPAD_DOWN, hatY > dead)
        }
        return true
    }

    private fun safeAxis(event: MotionEvent, axis: Int): Float =
        if (event.getAxisValue(axis, 0).let { it.isFinite() }) event.getAxisValue(axis, 0) else 0f

    private fun hold(inj: KeyInjector, keyCode: Int, shouldHold: Boolean) {
        val held = keyCode in axisKeys
        when {
            shouldHold && !held -> {
                axisKeys += keyCode
                inj.inject(keyCode, true)
            }
            !shouldHold && held -> {
                axisKeys -= keyCode
                inj.inject(keyCode, false)
            }
        }
    }

    private fun releaseAll() {
        val inj = injector ?: return
        for (code in axisKeys.toList()) inj.inject(code, false)
        axisKeys.clear()
    }

    /**
     * Source-bit sniffing is unreliable: SOURCE_GAMEPAD (1025) shares bit 0
     * with keyboard/dpad sources, so virtual and wayland keyboard devices
     * false-positive. The framework's own isGamepadDevice() is @hide but
     * present since API 31; reflect on it, and only fall back to source bits
     * (joystick bit only, virtual devices excluded) on older systems.
     */
    private fun isGamepad(deviceId: Int): Boolean {
        if (deviceId < 0) return false
        val device = InputDevice.getDevice(deviceId) ?: return false
        return try {
            val m = device.javaClass.getMethod("isGamepadDevice")
            m.invoke(device) as? Boolean ?: fallbackGamepadBits(device)
        } catch (_: Exception) {
            fallbackGamepadBits(device)
        }
    }

    private fun fallbackGamepadBits(device: InputDevice): Boolean {
        if (device.isVirtual) return false
        return device.sources and InputDevice.SOURCE_JOYSTICK != 0
    }

    private fun isFromGamepad(deviceId: Int): Boolean = isGamepad(deviceId)
}