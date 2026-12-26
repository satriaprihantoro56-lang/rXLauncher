package com.nsun5.app.ui.screens

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.nsun5.app.localization.AppStrings
import com.nsun5.app.ui.components.ControllerGlyph
import com.nsun5.app.ui.components.ControllerHintView
import com.nsun5.app.ui.components.HeaderActionIconView
import com.nsun5.app.ui.components.HeaderGlyph
import com.nsun5.app.ui.theme.Colors
import com.nsun5.app.ui.theme.dp
import com.nsun5.app.ui.theme.styleText

class ManagerScreenView(
    context: Context,
    private val onBack: () -> Unit,
    private val onPlaceholderAction: () -> Unit,
) : LinearLayout(context) {

    private val titleView: TextView
    private val emptyTitleView: TextView
    private val emptySubtitleView: TextView
    private val countView: TextView
    private val deleteHint: ControllerHintView
    private val importHint: ControllerHintView
    private val backHint: ControllerHintView
    private val toggleHint: ControllerHintView

    init {
        orientation = VERTICAL
        setPadding(context.dp(36), context.dp(22), context.dp(36), context.dp(22))

        // Header row
        val header = FrameLayout(context)
        titleView = TextView(context).apply {
            styleText(sizeSp = 27f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.04f)
        }
        header.addView(
            titleView,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START),
        )

        val actionsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val importBtn = HeaderActionIconView(context, HeaderGlyph.IMPORT_FOLDER, onPlaceholderAction)
        val backBtn = HeaderActionIconView(context, HeaderGlyph.BACK_ARROW, onBack)
        val searchBtn = HeaderActionIconView(context, HeaderGlyph.SEARCH, onPlaceholderAction)
        actionsRow.addView(importBtn, LayoutParams(context.dp(36), context.dp(36)))
        actionsRow.addView(backBtn, LayoutParams(context.dp(36), context.dp(36)).apply { marginStart = context.dp(8) })
        actionsRow.addView(searchBtn, LayoutParams(context.dp(36), context.dp(36)).apply { marginStart = context.dp(8) })

        header.addView(
            actionsRow,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END),
        )
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Translucent framed empty panel
        val panel = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Colors.MidnightPanel)
                setStroke(context.dp(1), Colors.PanelBorder)
            }
        }
        val emptyBox = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
        }
        emptyTitleView = TextView(context).apply {
            styleText(sizeSp = 15f, color = Colors.TextMuted, bold = true, letterSpacingEm = 0.025f)
            gravity = Gravity.CENTER
        }
        emptySubtitleView = TextView(context).apply {
            styleText(sizeSp = 12f, color = Colors.TextSubtle, bold = false)
            gravity = Gravity.CENTER
        }
        emptyBox.addView(emptyTitleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        emptyBox.addView(emptySubtitleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(6)
        })
        panel.addView(
            emptyBox,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        addView(
            panel,
            LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = context.dp(16)
                bottomMargin = context.dp(14)
            },
        )

        // Footer row
        val footer = FrameLayout(context)
        countView = TextView(context).apply {
            styleText(sizeSp = 11f, color = Colors.TextSubtle, bold = true, letterSpacingEm = 0.06f)
        }
        footer.addView(
            countView,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START),
        )

        val hintsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        deleteHint = ControllerHintView(context, ControllerGlyph.SQUARE, "", onPlaceholderAction)
        importHint = ControllerHintView(context, ControllerGlyph.TRIANGLE, "", onPlaceholderAction)
        backHint = ControllerHintView(context, ControllerGlyph.CIRCLE, "", onBack)
        toggleHint = ControllerHintView(context, ControllerGlyph.CROSS, "", onPlaceholderAction)

        hintsRow.addView(deleteHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        hintsRow.addView(importHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(12) })
        hintsRow.addView(backHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(12) })
        hintsRow.addView(toggleHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(12) })

        footer.addView(
            hintsRow,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END),
        )
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun bind(strings: AppStrings) {
        titleView.text = strings.managerTitle
        emptyTitleView.text = strings.managerEmptyTitle
        emptySubtitleView.text = strings.managerEmptySubtitle
        countView.text = strings.modsInstalledZero
        deleteHint.setLabel(strings.hintDelete)
        importHint.setLabel(strings.hintImport)
        backHint.setLabel(strings.hintBack)
        toggleHint.setLabel(strings.hintToggle)
    }
}
