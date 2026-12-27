package nsun5.port.launcher.ui.screens

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import nsun5.port.R
import nsun5.port.launcher.localization.AppStrings
import nsun5.port.launcher.ui.components.ControllerGlyph
import nsun5.port.launcher.ui.components.ControllerHintView
import nsun5.port.launcher.ui.components.FocusHighlightView
import nsun5.port.launcher.ui.components.SocialGlyph
import nsun5.port.launcher.ui.components.SocialIconView
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF
import nsun5.port.launcher.ui.theme.styleText

enum class HomeMenuItem {
    PLAY,
    MANAGER,
    SETTINGS,
}

class HomeScreenView(
    context: Context,
    private val onFocusItem: (HomeMenuItem) -> Unit,
    private val onActivateItem: (HomeMenuItem) -> Unit,
    private val onSocialClick: (SocialGlyph) -> Unit,
) : FrameLayout(context) {

    private val menuWrapper: FrameLayout
    private val glidingHighlight: FocusHighlightView
    private val menuRows = linkedMapOf<HomeMenuItem, Pair<FrameLayout, TextView>>()
    private val descriptionText: TextView
    private val navHint: ControllerHintView
    private val selectHint: ControllerHintView
    private var currentFocused: HomeMenuItem = HomeMenuItem.PLAY
    private var currentStrings: AppStrings? = null
    private var highlightPlaced = false

    init {
        setPadding(0, context.dp(22), 0, context.dp(22))

        // Top bar: game logo (left) + music & social icons (right)
        val topBar = FrameLayout(context).apply {
            setPadding(context.dp(34), 0, context.dp(34), 0)
        }

        val logo = ImageView(context).apply {
            setImageResource(R.drawable.game_logo)
            scaleType = ImageView.ScaleType.FIT_START
            adjustViewBounds = true
            contentDescription = "Naruto Shippuden: Ultimate Ninja 5"
        }
        topBar.addView(
            logo,
            LayoutParams(context.dp(265), context.dp(114), Gravity.TOP or Gravity.START),
        )

        val socialsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(6), 0, 0)
        }
        SocialGlyph.entries.forEachIndexed { index, glyph ->
            val icon = SocialIconView(context, glyph) { onSocialClick(glyph) }
            Motion.attachPressFeedback(icon, 0.86f)
            socialsRow.addView(
                icon,
                LinearLayout.LayoutParams(context.dp(34), context.dp(34)).apply {
                    if (index > 0) marginStart = context.dp(10)
                },
            )
        }
        topBar.addView(
            socialsRow,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END),
        )
        addView(
            topBar,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP),
        )

        // Left vertical menu wrapped with a single physically gliding FocusHighlightView bar
        menuWrapper = FrameLayout(context)

        glidingHighlight = FocusHighlightView(context, gradientEndFraction = 0.96f).apply {
            setFocusedHighlight(true, animate = false)
        }
        menuWrapper.addView(
            glidingHighlight,
            LayoutParams(LayoutParams.MATCH_PARENT, context.dp(50), Gravity.TOP),
        )

        val menuList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        HomeMenuItem.entries.forEachIndexed { index, item ->
            val row = FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    // 1st click glides highlight here; 2nd click enters the selected menu
                    if (currentFocused == item) {
                        onActivateItem(item)
                    } else {
                        onFocusItem(item)
                    }
                }
            }
            Motion.attachPressFeedback(row, 0.96f)
            val label = TextView(context).apply {
                setPadding(context.dp(20), 0, context.dp(16), 0)
                gravity = Gravity.CENTER_VERTICAL
                styleText(sizeSp = 18f, color = Colors.TextSecondary, bold = true, letterSpacingEm = 0.055f)
            }
            row.addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            menuRows[item] = row to label
            menuList.addView(
                row,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(50)).apply {
                    if (index > 0) topMargin = context.dp(2)
                },
            )
        }
        menuWrapper.addView(menuList, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        addView(
            menuWrapper,
            LayoutParams(context.dp(520), LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START).apply {
                marginStart = context.dp(26)
                topMargin = context.dp(26)
            },
        )

        // Bottom bar: dynamic description (left) + gamepad button hints (right)
        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(36), 0, context.dp(36), 0)
        }

        descriptionText = TextView(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            styleText(
                sizeSp = 12f,
                color = Colors.withAlpha(Colors.TextSecondary, 0.78f),
                bold = false,
                letterSpacingEm = 0.015f,
            )
        }
        bottomBar.addView(
            descriptionText,
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(16)
            },
        )

        navHint = ControllerHintView(context, ControllerGlyph.DPAD, "") {
            val items = HomeMenuItem.entries
            val next = items[(items.indexOf(currentFocused) + 1) % items.size]
            onFocusItem(next)
        }
        Motion.attachPressFeedback(navHint, 0.92f)
        selectHint = ControllerHintView(context, ControllerGlyph.CROSS, "") {
            onActivateItem(currentFocused)
        }
        Motion.attachPressFeedback(selectHint, 0.92f)
        bottomBar.addView(
            navHint,
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = context.dp(14)
            },
        )
        bottomBar.addView(
            selectHint,
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )

        addView(
            bottomBar,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val targetMenuWidth = (w * 0.72f).toInt().coerceAtLeast(context.dp(280))
        val lp = menuWrapper.layoutParams
        if (lp.width != targetMenuWidth) {
            lp.width = targetMenuWidth
            menuWrapper.layoutParams = lp
        }
        post { moveHighlightTo(currentFocused, animate = false) }
    }

    fun refreshTheme() {
        glidingHighlight.refreshTheme()
    }

    private fun moveHighlightTo(item: HomeMenuItem, animate: Boolean) {
        val targetRow = menuRows[item]?.first ?: return
        val targetY = targetRow.top.toFloat()
        if (!animate || !highlightPlaced) {
            glidingHighlight.animate().cancel()
            glidingHighlight.translationY = targetY
            highlightPlaced = targetRow.height > 0
            return
        }
        glidingHighlight.animate().cancel()
        glidingHighlight.animate()
            .translationY(targetY)
            .setDuration(Motion.DURATION_GLIDE)
            .setInterpolator(Motion.SoftSpring)
            .withLayer()
            .start()
    }

    fun bind(strings: AppStrings, focusedItem: HomeMenuItem, animate: Boolean = true) {
        val changed = focusedItem != currentFocused
        currentStrings = strings
        currentFocused = focusedItem

        menuRows.forEach { (item, pair) ->
            val (_, label) = pair
            val isFocused = item == focusedItem
            label.text = when (item) {
                HomeMenuItem.PLAY -> strings.menuPlay
                HomeMenuItem.MANAGER -> strings.menuManager
                HomeMenuItem.SETTINGS -> strings.menuSettings
            }
            label.styleText(
                sizeSp = 18f,
                color = if (isFocused) Colors.TextPrimary else Colors.withAlpha(Colors.TextSecondary, 0.85f),
                bold = true,
                letterSpacingEm = 0.055f,
            )
            val targetTx = if (isFocused) context.dpF(6f) else 0f
            if (animate) {
                label.animate()
                    .translationX(targetTx)
                    .setDuration(Motion.DURATION_FOCUS)
                    .setInterpolator(Motion.FluidEaseOut)
                    .start()
            } else {
                label.translationX = targetTx
            }
        }

        post { moveHighlightTo(focusedItem, animate = animate && changed) }

        descriptionText.text = when (focusedItem) {
            HomeMenuItem.PLAY -> strings.descPlay
            HomeMenuItem.MANAGER -> strings.descManager
            HomeMenuItem.SETTINGS -> strings.descSettings
        }
        if (animate && changed) {
            descriptionText.animate().cancel()
            descriptionText.alpha = 0f
            descriptionText.translationY = context.dpF(4f)
            descriptionText.postOnAnimation {
                descriptionText.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(240L)
                    .setInterpolator(Motion.FluidEaseOut)
                    .start()
            }
        }
        navHint.setLabel(strings.hintNavigate)
        selectHint.setLabel(strings.hintSelect)
    }
}
