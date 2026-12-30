package com.neogamelab.neostation.builtin

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import org.json.JSONObject

/** NeoStation's current theme, as `BuiltInTheme` in Dart writes it. */
internal class NeoTheme(
    val background: Int,
    val onSurface: Int,
    val primary: Int,
    val onPrimary: Int,
    val radius: Float,
    val font: Typeface?,
) {
    companion object {
        /** The dark theme stands in until NeoStation has written one. */
        fun load(activity: Activity): NeoTheme {
            val json = try {
                JSONObject(File(activity.filesDir, "builtin_theme.json").readText())
            } catch (e: Exception) {
                JSONObject()
            }
            fun color(name: String, fallback: Long) = json.optLong(name, fallback).toInt()
            // NeoStation's font, once the app has downloaded it.
            val font = activity.filesDir.listFiles()
                ?.firstOrNull { it.name.startsWith("Anta") && it.name.endsWith(".ttf") }
                ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
            return NeoTheme(
                background = color("background", 0xFF111216),
                onSurface = color("onSurface", 0xFFF1EDE4),
                primary = color("primary", 0xFFF1EDE4),
                onPrimary = color("onPrimary", 0xFF111216),
                radius = json.optDouble("radius", 12.0).toFloat(),
                font = font,
            )
        }
    }
}

/**
 * A dialog drawn like NeoStation's. Touch, or a controller: the d-pad moves,
 * A picks and B closes (Android turns them into select and back).
 */
internal class NeoDialog(private val activity: Activity, title: String) {
    private val theme = NeoTheme.load(activity)
    private val dialog = Dialog(activity)
    private val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private var first: View? = null

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        content.setPadding(dp(16), dp(14), dp(16), dp(14))
        content.addView(label(title, 16f, theme.primary).apply {
            setPadding(dp(4), 0, dp(4), dp(10))
        })
    }

    fun message(text: String) = apply {
        content.addView(label(text, 13f, faded(theme.onSurface, 0.7f)).apply {
            setPadding(dp(4), 0, dp(4), dp(10))
        })
    }

    fun field(hint: String, inputType: Int): EditText {
        val field = EditText(activity).apply {
            this.hint = hint
            this.inputType = inputType
            setSingleLine()
            textSize = 14f
            setTextColor(theme.onSurface)
            setHintTextColor(faded(theme.onSurface, 0.45f))
            typeface = theme.font ?: Typeface.DEFAULT
            background = states(faded(theme.onSurface, 0.06f), faded(theme.onSurface, 0.16f))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        add(field)
        return field
    }

    /** A row that closes the dialog, then runs [action]. */
    fun item(text: String, action: () -> Unit = {}) = apply {
        val view = label(text, 14f, theme.onSurface).apply {
            setTextColor(
                ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_focused),
                        intArrayOf(android.R.attr.state_pressed),
                        intArrayOf(),
                    ),
                    intArrayOf(theme.onPrimary, theme.onPrimary, theme.onSurface),
                ),
            )
            background = states(Color.TRANSPARENT, theme.primary)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                action()
            }
        }
        add(view)
    }

    fun show(onDismiss: () -> Unit): Dialog {
        val card = ScrollView(activity).apply {
            background = GradientDrawable().apply {
                setColor(theme.background)
                cornerRadius = dp(theme.radius.toInt()).toFloat()
                setStroke(dp(1), faded(theme.primary, 0.3f))
            }
            clipToOutline = true
            addView(content)
        }
        dialog.setContentView(card)
        dialog.setOnDismissListener { onDismiss() }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.6f)
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        dialog.show()
        dialog.window?.setLayout(dp(320), ViewGroup.LayoutParams.WRAP_CONTENT)
        first?.requestFocus()
        return dialog
    }

    private fun add(view: View) {
        if (first == null) first = view
        content.addView(
            view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(3) },
        )
    }

    private fun label(value: String, size: Float, color: Int) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = theme.font ?: Typeface.DEFAULT
        gravity = Gravity.CENTER_VERTICAL
    }

    /** [idle], or [active] while focused or pressed. */
    private fun states(idle: Int, active: Int): StateListDrawable {
        fun shape(color: Int) = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp((theme.radius * 0.7f).toInt()).toFloat()
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(active))
            addState(intArrayOf(android.R.attr.state_pressed), shape(active))
            addState(intArrayOf(), shape(idle))
        }
    }

    private fun faded(color: Int, alpha: Float) =
        Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), activity.resources.displayMetrics,
    ).toInt()
}
