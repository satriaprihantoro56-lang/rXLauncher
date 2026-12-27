package nsun5.port.launcher.ui.screens

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import nsun5.port.launcher.localization.AppStrings
import nsun5.port.launcher.ui.components.HeaderActionIconView
import nsun5.port.launcher.ui.components.HeaderGlyph
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.styleText

/** The Manager screen: one line per action on the game's data. */
class ManagerScreenView(
    context: Context,
    private val onBack: () -> Unit,
    private val actions: () -> List<Pair<String, () -> Unit>>,
) : LinearLayout(context) {

    private val titleView: TextView
    private val list = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        setPadding(context.dp(36), context.dp(22), context.dp(36), context.dp(22))
        val header = FrameLayout(context)
        titleView = TextView(context).apply {
            styleText(sizeSp = 27f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.04f)
        }
        header.addView(titleView, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.START))
        val back = HeaderActionIconView(context, HeaderGlyph.BACK_ARROW, onBack)
        Motion.attachPressFeedback(back, 0.88f)
        header.addView(back, FrameLayout.LayoutParams(context.dp(36), context.dp(36), Gravity.CENTER_VERTICAL or Gravity.END))
        addView(header, LayoutParams(-1, -2))

        addView(ScrollView(context).apply { addView(list) }, LayoutParams(-1, 0, 1f).apply { topMargin = context.dp(16) })
    }

    /** Lists the actions again: the packs and mods among them change. */
    fun refresh() {
        list.removeAllViews()
        for ((label, run) in actions()) {
            val row = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(24), 0, context.dp(24), 0)
                styleText(sizeSp = 14f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.055f)
                setBackgroundColor(Colors.MidnightPanel)
                isClickable = true
                isFocusable = true
                setOnClickListener { run() }
            }
            Motion.attachPressFeedback(row, 0.975f)
            list.addView(row, LayoutParams(-1, context.dp(56)).apply { bottomMargin = context.dp(8) })
        }
    }

    fun bind(strings: AppStrings) {
        titleView.text = strings.managerTitle
        refresh()
    }
}
