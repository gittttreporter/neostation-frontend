package com.neogamelab.neostation.builtin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * A plain on-screen pad. [send] takes the Android key code the engine understands,
 * [stick] an analog position, on systems that have one, and [touch] a place on the
 * screen from 0 to 1, on systems with a touch screen.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class TouchControls(
    context: Context,
    profile: SystemProfile,
    private val send: (action: Int, keyCode: Int) -> Unit,
    stick: (right: Boolean, x: Float, y: Float) -> Unit,
    touch: (x: Float, y: Float, pressed: Boolean) -> Unit,
    onMenu: () -> Unit,
    rewind: ((Boolean) -> Unit)?,
    onFastForward: () -> Unit,
) : FrameLayout(context) {
    private val pad = FrameLayout(context)

    init {
        val psp = profile.psp
        if (profile.touch) {
            // Only touches that no button took arrive here.
            setOnTouchListener { v, event ->
                val released = event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                touch(event.x / v.width, event.y / v.height, !released)
                true
            }
        }
        addView(pad, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val left = Gravity.BOTTOM or Gravity.START
        val right = Gravity.BOTTOM or Gravity.END
        key("▲", KeyEvent.KEYCODE_DPAD_UP, left, 72, 136)
        key("▼", KeyEvent.KEYCODE_DPAD_DOWN, left, 72, 24)
        key("◀", KeyEvent.KEYCODE_DPAD_LEFT, left, 16, 80)
        key("▶", KeyEvent.KEYCODE_DPAD_RIGHT, left, 128, 80)
        // Libretro's layout: A on the right, B at the bottom.
        key(if (psp) "○" else "A", KeyEvent.KEYCODE_BUTTON_A, right, 16, 80)
        key(if (psp) "✕" else "B", KeyEvent.KEYCODE_BUTTON_B, right, 72, 24)
        key(if (psp) "△" else "X", KeyEvent.KEYCODE_BUTTON_X, right, 72, 136)
        key(if (psp) "□" else "Y", KeyEvent.KEYCODE_BUTTON_Y, right, 128, 80)
        key("L", KeyEvent.KEYCODE_BUTTON_L1, Gravity.TOP or Gravity.START, 16, 16)
        key("R", KeyEvent.KEYCODE_BUTTON_R1, Gravity.TOP or Gravity.END, 16, 16)
        if (!profile.hotkeys) {
            key("L2", KeyEvent.KEYCODE_BUTTON_L2, Gravity.TOP or Gravity.START, 80, 16)
            key("R2", KeyEvent.KEYCODE_BUTTON_R2, Gravity.TOP or Gravity.END, 80, 16)
        }
        val middle = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        key("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, middle, -48, 16)
        key("START", KeyEvent.KEYCODE_BUTTON_START, middle, 48, 16)

        if (profile.sticks) addStick(left) { x, y -> stick(false, x, y) }
        if (profile.rightStick) addStick(right) { x, y -> stick(true, x, y) }

        // Held to rewind; tapped to switch fast forward on and off.
        if (rewind != null) {
            val back = button("◀◀")
            back.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        rewind(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        rewind(false)
                    }
                }
                true
            }
            pad.addView(back, params(Gravity.TOP or Gravity.CENTER_HORIZONTAL, -40, 8))
        }
        val fast = button("▶▶").apply { setOnClickListener { onFastForward() } }
        pad.addView(fast, params(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 40, 8))

        val menu = button("≡").apply { setOnClickListener { onMenu() } }
        addView(menu, params(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, 8))
    }

    /** Hides the pad when a controller is connected; the menu button stays. */
    fun showPad(visible: Boolean) {
        pad.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun key(label: String, keyCode: Int, gravity: Int, x: Int, y: Int) {
        val view = button(label)
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    send(KeyEvent.ACTION_DOWN, keyCode)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    send(KeyEvent.ACTION_UP, keyCode)
                }
            }
            true
        }
        pad.addView(view, params(gravity, x, y))
    }

    private fun addStick(side: Int, stick: (x: Float, y: Float) -> Unit) {
        val view = button("●")
        view.setOnTouchListener { v, event ->
            val released = event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            val x = if (released) 0f else (event.x / v.width * 2 - 1).coerceIn(-1f, 1f)
            val y = if (released) 0f else (event.y / v.height * 2 - 1).coerceIn(-1f, 1f)
            stick(x, y)
            true
        }
        val size = (96 * resources.displayMetrics.density).toInt()
        val place = params(side, 196, 88)
        place.width = size
        place.height = size
        pad.addView(view, place)
    }

    private fun button(label: String) = TextView(context).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = if (label.length > 1) 10f else 18f
        gravity = Gravity.CENTER
        alpha = 0.6f
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(120, 80, 80, 80))
        }
    }

    private fun params(gravity: Int, x: Int, y: Int): LayoutParams {
        val density = resources.displayMetrics.density
        val size = (56 * density).toInt()
        return LayoutParams(size, size, gravity).apply {
            val dx = (x * density).toInt()
            val dy = (y * density).toInt()
            if (gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.CENTER_HORIZONTAL) {
                leftMargin = dx * 2
            } else {
                marginStart = dx
                marginEnd = dx
            }
            topMargin = dy
            bottomMargin = dy
        }
    }
}
