package com.neogamelab.neostation.builtin

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.neogamelab.neostation.R
import java.io.File
import org.json.JSONObject

/** NeoStation's current theme and scale, as `BuiltInTheme` in Dart writes them. */
internal class NeoTheme(
    val surface: Int,
    val onSurface: Int,
    val primary: Int,
    val outline: Int,
    val radiusExternal: Float,
    val radiusInternal: Float,
    /** NeoStation's `1.r`, in dp: its screens are sized in these. */
    val unit: Float,
    val textScale: Float,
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
            fun number(name: String, fallback: Double) = json.optDouble(name, fallback).toFloat()
            // NeoStation's font, once the app has downloaded it.
            val font = activity.filesDir.listFiles()
                ?.firstOrNull { it.name.startsWith("Anta") && it.name.endsWith(".ttf") }
                ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
            val screen = activity.resources.configuration
            val unit = minOf(screen.screenWidthDp / 640f, screen.screenHeightDp / 480f)
            return NeoTheme(
                surface = color("surface", 0xFF24252D),
                onSurface = color("onSurface", 0xFFF1EDE4),
                primary = color("primary", 0xFFF1EDE4),
                outline = color("outline", 0xFF2E3039),
                radiusExternal = number("radiusExternal", 14.0 * unit),
                radiusInternal = number("radiusInternal", 10.0 * unit),
                unit = number("unit", unit.toDouble()),
                textScale = number("textScale", 1.0),
                font = font,
            )
        }
    }
}

/**
 * The in-game menu, laid out like NeoStation's game Options panel
 * (`game_options_dialog.dart`), whose sizes are used here. Touch, or a
 * controller: the d-pad moves, A picks and B closes (Android turns them into
 * select and back).
 */
internal class NeoDialog(private val activity: Activity, section: String) {
    private val theme = NeoTheme.load(activity)
    private val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
    private val rows = column().apply { setPadding(r(12), r(6), r(12), r(10)) }
    private var first: View? = null

    init {
        rows.addView(
            label(section.uppercase(), 9f, faded(theme.onSurface, 0.4f), bold = true).apply {
                letterSpacing = 0.11f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(r(4), r(8), r(4), r(3))
            },
        )
    }

    /** A row that closes the dialog, then runs [action]. [checked] draws it as a toggle. */
    fun item(text: String, icon: Int, checked: Boolean? = null, action: () -> Unit = {}) = apply {
        val idle = faded(theme.onSurface, 0.6f)
        val trailing = faded(theme.onSurface, 0.35f)
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(r(10), r(7), r(10), r(7))
            background = rowBackground()
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                action()
            }
        }
        row.addView(icon(icon, states(theme.primary, idle)), LinearLayout.LayoutParams(r(17), r(17)))
        row.addView(
            label(text, 11f, theme.onSurface).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = r(9)
                marginEnd = r(4)
            },
        )
        val mark = when (checked) {
            null -> icon(R.drawable.builtin_ic_chevron, states(theme.primary, trailing))
            true -> icon(R.drawable.builtin_ic_checked, ColorStateList.valueOf(theme.primary))
            false -> icon(R.drawable.builtin_ic_unchecked, ColorStateList.valueOf(trailing))
        }
        row.addView(mark, LinearLayout.LayoutParams(r(16), r(16)))
        rows.addView(row, matchWidth().apply {
            topMargin = r(2)
            bottomMargin = r(2)
        })
        if (first == null) first = row
    }

    /** A line of small print under the rows. */
    fun note(text: String) = apply {
        rows.addView(
            label(text, 9f, faded(theme.onSurface, 0.5f)).apply {
                setPadding(r(4), r(6), r(4), 0)
            },
        )
    }

    fun show(onDismiss: () -> Unit): Dialog {
        val panel = column().apply {
            background = GradientDrawable().apply {
                setColor(theme.surface)
                cornerRadius = dp(theme.radiusExternal)
                setStroke(dp(1f).toInt(), faded(theme.outline, 0.5f))
            }
            clipToOutline = true
            elevation = dp(12f)
            // Touches on the panel must not fall through to "outside".
            isClickable = true
            isFocusable = false
        }
        panel.addView(header())
        panel.addView(divider())
        panel.addView(
            ScrollView(activity).apply { addView(rows) },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            ),
        )
        panel.addView(divider())
        panel.addView(footer())

        // The left edge, a third of the screen wide and at most 82% of it high.
        val root = object : FrameLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = View.MeasureSpec.getSize(widthMeasureSpec)
                val height = View.MeasureSpec.getSize(heightMeasureSpec)
                setMeasuredDimension(width, height)
                panel.measure(
                    View.MeasureSpec.makeMeasureSpec(
                        (width * 0.34f).toInt(), View.MeasureSpec.EXACTLY,
                    ),
                    View.MeasureSpec.makeMeasureSpec(
                        (height * 0.82f).toInt(), View.MeasureSpec.AT_MOST,
                    ),
                )
            }
        }
        root.addView(
            panel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL,
            ).apply { marginStart = r(16) },
        )
        root.setOnClickListener { dialog.dismiss() }
        root.isFocusable = false

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setOnDismissListener { onDismiss() }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(faded(Color.BLACK, 0.35f)))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        dialog.show()
        // Slides in from the left, as NeoStation's does.
        panel.translationX = -activity.resources.displayMetrics.widthPixels * 0.36f
        panel.alpha = 0f
        panel.animate().translationX(0f).alpha(1f).setDuration(220)
            .setInterpolator(DecelerateInterpolator(1.5f)).start()
        first?.requestFocus()
        return dialog
    }

    private fun header(): View {
        val close = icon(
            R.drawable.builtin_ic_close,
            ColorStateList.valueOf(faded(theme.onSurface, 0.6f)),
        ).apply {
            setPadding(r(4), r(4), r(4), r(4))
            isDuplicateParentStateEnabled = false
            background = rowBackground()
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        }
        return LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(r(8), r(2), r(8), r(2))
            // The empty view balances the button, so the title stays centred.
            addView(View(activity), LinearLayout.LayoutParams(r(26), r(24)))
            addView(
                label(
                    activity.getString(R.string.builtin_options), 13f, theme.onSurface, bold = true,
                ).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(close, LinearLayout.LayoutParams(r(26), r(24)))
        }
    }

    private fun footer() = LinearLayout(activity).apply {
        gravity = Gravity.CENTER
        setPadding(0, r(8), 0, r(8))
        val color = faded(theme.onSurface, 0.6f)
        listOf(
            "Xbox_A_button.png" to R.string.builtin_select,
            "Xbox_D-pad_ALL.png" to R.string.builtin_navigate,
            "Xbox_B_button.png" to R.string.builtin_close,
        ).forEachIndexed { index, (asset, text) ->
            val glyph = ImageView(activity).apply {
                // The same pictures NeoStation draws, from the app's own assets.
                runCatching {
                    context.assets.open("flutter_assets/assets/images/gamepad/$asset").use {
                        setImageBitmap(BitmapFactory.decodeStream(it))
                    }
                }
                setColorFilter(color, PorterDuff.Mode.SRC_IN)
            }
            addView(
                glyph,
                LinearLayout.LayoutParams(r(15), r(15)).apply {
                    marginStart = if (index == 0) 0 else r(18)
                    marginEnd = r(5)
                },
            )
            addView(label(activity.getString(text), 9f, color, bold = true))
        }
    }

    private fun divider() = View(activity).apply {
        setBackgroundColor(faded(theme.outline, 0.25f))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1f).toInt(),
        )
    }

    private fun column(context: Context = activity) =
        LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    private fun icon(drawable: Int, tint: ColorStateList) = ImageView(activity).apply {
        setImageResource(drawable)
        imageTintList = tint
        isDuplicateParentStateEnabled = true
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            // NeoStation's own text size, not the system's font size setting.
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, size * theme.unit * theme.textScale)
            setTextColor(color)
            typeface = Typeface.create(
                theme.font ?: Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL,
            )
        }

    /** [active] while the row is focused or pressed, else [idle]. */
    private fun states(active: Int, idle: Int) = ColorStateList(
        arrayOf(
            intArrayOf(android.R.attr.state_focused),
            intArrayOf(android.R.attr.state_pressed),
            intArrayOf(),
        ),
        intArrayOf(active, active, idle),
    )

    /** Tinted and edged in the accent color while focused or pressed. */
    private fun rowBackground(): StateListDrawable {
        fun shape(fill: Int, edge: Int) = GradientDrawable().apply {
            setColor(fill)
            setStroke(dp(1f).toInt(), edge)
            cornerRadius = dp(theme.radiusInternal)
        }
        val active = { shape(faded(theme.primary, 0.14f), faded(theme.primary, 0.45f)) }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), active())
            addState(intArrayOf(android.R.attr.state_pressed), active())
            addState(intArrayOf(), shape(Color.TRANSPARENT, Color.TRANSPARENT))
        }
    }

    private fun faded(color: Int, alpha: Float) =
        Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Float) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, activity.resources.displayMetrics,
    )

    /** [value] of NeoStation's `.r` units, in pixels. */
    private fun r(value: Int) = dp(value * theme.unit).toInt()
}
