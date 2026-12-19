package com.mflga.detector

import android.app.Activity
import android.app.Dialog
import android.app.LocaleManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.LocaleList
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

internal object DetectorDialogs {
    private fun Activity.dp(size: Int) = (size * resources.displayMetrics.density).roundToInt()

    private fun Activity.surface(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(getColor(color))
        cornerRadius = dp(radius).toFloat()
    }

    private fun Activity.action(color: Int, radius: Int) = RippleDrawable(
        ColorStateList.valueOf((getColor(R.color.ink) and 0x00FFFFFF) or 0x18000000),
        surface(color, radius), surface(android.R.color.white, radius)
    )

    private fun Activity.label(id: Int, size: Float, color: Int, medium: Boolean = false) = TextView(this).apply {
        setText(id)
        textSize = size
        setTextColor(getColor(color))
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
    }

    private fun Activity.panel(title: Int, content: (Dialog, LinearLayout) -> Unit): Dialog {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setTitle(title)
        dialog.setCanceledOnTouchOutside(true)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        content(dialog, column)
        dialog.setContentView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column, MATCH_PARENT, WRAP_CONTENT)
        })
        val window = requireNotNull(dialog.window)
        window.setBackgroundDrawable(surface(R.color.card, 24))
        window.setDimAmount(0.36f)
        window.decorView.clipToOutline = true
        window.setLayout(dp(minOf(364, resources.configuration.screenWidthDp - 40)), WRAP_CONTENT)
        dialog.show()
        return dialog
    }

    @JvmStatic
    fun language(activity: Activity): Dialog = with(activity) {
        panel(R.string.language_title) { dialog, column ->
            val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val title = label(R.string.language_title, 20f, R.color.ink, true).apply {
                setPaddingRelative(dp(10), 0, 0, 0)
                isAccessibilityHeading = true
            }
            header.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            header.addView(ImageButton(this).apply {
                background = action(R.color.card, 24)
                setImageResource(R.drawable.ic_close)
                contentDescription = getString(R.string.dialog_close)
                setOnClickListener { dialog.cancel() }
            }, dp(48), dp(48))
            column.addView(header, MATCH_PARENT, WRAP_CONTENT)
            val manager = requireNotNull(getSystemService(LocaleManager::class.java))
            val selected = manager.applicationLocales
            val choices = listOf(
                R.string.system_language to LocaleList.getEmptyLocaleList(),
                R.string.english to LocaleList.forLanguageTags("en"),
                R.string.simplified_chinese to LocaleList.forLanguageTags("zh-Hans-CN"),
                R.string.traditional_chinese to LocaleList.forLanguageTags("zh-Hant-TW"),
            )
            for ((id, languages) in choices) {
                val checked = if (selected.isEmpty || languages.isEmpty) {
                    selected.isEmpty && languages.isEmpty
                } else {
                    LocaleList.matchesLanguageAndScript(requireNotNull(selected[0]), requireNotNull(languages[0]))
                }
                val choice = label(id, 16f, if (checked) R.color.selection_ink else R.color.ink, checked).apply {
                    background = action(if (checked) R.color.selection else R.color.card, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = dp(54)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    isSelected = checked
                    if (checked) setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_selected, 0)
                    setOnClickListener {
                        dialog.dismiss()
                        if (!checked) manager.applicationLocales = languages
                    }
                }
                column.addView(choice, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
            }
        }
    }

    @JvmStatic
    fun clear(activity: Activity, confirm: Runnable): Dialog = with(activity) {
        panel(R.string.history_confirm) { dialog, column ->
            column.addView(label(R.string.history_confirm, 20f, R.color.ink, true).apply {
                isAccessibilityHeading = true
                setPadding(dp(8), dp(8), dp(8), dp(10))
            })
            column.addView(label(R.string.history_warning, 15f, R.color.muted).apply {
                setLineSpacing(dp(3).toFloat(), 1f)
                setPadding(dp(8), 0, dp(8), dp(24))
            })
            val buttons = LinearLayout(this)
            for (destructive in listOf(false, true)) {
                val button = label(if (destructive) R.string.dialog_clear else R.string.dialog_cancel,
                    15f, if (destructive) android.R.color.white else R.color.ink, true).apply {
                    background = action(if (destructive) R.color.destructive else R.color.paper, 16)
                    gravity = Gravity.CENTER
                    minHeight = dp(50)
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    setOnClickListener {
                        dialog.dismiss()
                        if (destructive) confirm.run()
                    }
                }
                buttons.addView(button, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                    if (destructive) marginStart = dp(12)
                })
            }
            column.addView(buttons, MATCH_PARENT, WRAP_CONTENT)
        }
    }
}
