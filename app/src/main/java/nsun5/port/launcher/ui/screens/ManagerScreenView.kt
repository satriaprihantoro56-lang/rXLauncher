package nsun5.port.launcher.ui.screens

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import nsun5.port.launcher.localization.AppStrings
import nsun5.port.launcher.ui.components.FocusHighlightView
import nsun5.port.launcher.ui.components.HeaderActionIconView
import nsun5.port.launcher.ui.components.HeaderGlyph
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.styleText

/** The Manager screen: the imported texture packs and mods, and nothing else. */
class ManagerScreenView(
    context: Context,
    private val onBack: () -> Unit,
    private val onRefresh: () -> Unit,
    private val onSearch: () -> Unit,
    private val actions: () -> List<Pair<String, () -> Unit>>,
) : LinearLayout(context) {

    private val titleView: TextView
    private val list = LinearLayout(context).apply { orientation = VERTICAL }
    private var focused: String? = null

    init {
        orientation = VERTICAL
        setPadding(context.dp(36), context.dp(22), context.dp(36), context.dp(22))
        val header = FrameLayout(context)
        titleView = TextView(context).apply {
            styleText(sizeSp = 27f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.04f)
        }
        header.addView(titleView, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.START))
        val buttons = LinearLayout(context).apply { orientation = HORIZONTAL }
        listOf(
            HeaderGlyph.BACK_ARROW to onBack,
            HeaderGlyph.RESET to onRefresh,
            HeaderGlyph.SEARCH to onSearch,
        ).forEachIndexed { i, (glyph, run) ->
            val button = HeaderActionIconView(context, glyph, run)
            Motion.attachPressFeedback(button, 0.88f)
            buttons.addView(button, LayoutParams(context.dp(36), context.dp(36)).apply { if (i > 0) marginStart = context.dp(8) })
        }
        header.addView(buttons, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END))
        addView(header, LayoutParams(-1, -2))

        addView(ScrollView(context).apply { addView(list) }, LayoutParams(-1, 0, 1f).apply { topMargin = context.dp(16) })
    }

    /** Lists the packs and mods again. */
    fun refresh() {
        list.removeAllViews()
        val items = actions()
        if (items.none { it.first == focused }) focused = items.firstOrNull()?.first
        for ((label, run) in items) {
            val row = FocusHighlightView(context, gradientEndFraction = 1.0f).apply {
                setBackgroundColor(Colors.MidnightPanel)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    focus(label)
                    run()
                }
                tag = label
            }
            val text = TextView(context).apply {
                this.text = label
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(24), 0, context.dp(24), 0)
                styleText(sizeSp = 14f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.055f)
            }
            row.addView(text, FrameLayout.LayoutParams(-1, -1))
            row.setFocusedHighlight(label == focused, animate = false)
            Motion.attachPressFeedback(row, 0.975f)
            list.addView(row, LayoutParams(-1, context.dp(56)).apply { bottomMargin = context.dp(8) })
        }
    }

    /** Puts the highlight on one entry and scrolls to it. */
    fun focus(label: String) {
        focused = label
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i) as FocusHighlightView
            row.setFocusedHighlight(row.tag == label)
            if (row.tag == label) row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height))
        }
    }

    fun bind(strings: AppStrings) {
        titleView.text = strings.managerTitle
        refresh()
    }
}
