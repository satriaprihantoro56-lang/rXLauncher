package nsun5.port.launcher.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import nsun5.port.launcher.SettingRow
import android.widget.TextView
import nsun5.port.launcher.localization.AppLanguage
import nsun5.port.launcher.localization.AppStrings
import nsun5.port.launcher.ui.components.BumperButtonView
import nsun5.port.launcher.ui.components.ChevronView
import nsun5.port.launcher.ui.components.ControllerGlyph
import nsun5.port.launcher.ui.components.ControllerHintView
import nsun5.port.launcher.ui.components.FocusHighlightView
import nsun5.port.launcher.ui.components.HeaderActionIconView
import nsun5.port.launcher.ui.components.HeaderGlyph
import nsun5.port.launcher.ui.theme.AppTheme
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.Motion
import nsun5.port.launcher.ui.theme.dp
import nsun5.port.launcher.ui.theme.dpF
import nsun5.port.launcher.ui.theme.styleText
import kotlin.math.abs

enum class SettingsTab {
    DISPLAY,
    GRAPHICS,
    DRIVER,
    CONTROLS,
    ADVANCED,
}

enum class AdvancedRow {
    LANGUAGE,
    THEME,
    AMBIENT,
}

@SuppressLint("ClickableViewAccessibility")
class SettingsScreenView(
    context: Context,
    private val onSelectTab: (SettingsTab) -> Unit,
    private val onSelectAdvancedRow: (AdvancedRow) -> Unit,
    private val onLanguageChange: (AppLanguage) -> Unit,
    private val onThemeChange: (AppTheme) -> Unit,
    private val onAmbientToggle: () -> Unit,
    private val onResetDefaults: () -> Unit,
    private val onBack: () -> Unit,
    private val rowsFor: (SettingsTab) -> List<SettingRow>,
) : LinearLayout(context) {

    private val titleView: TextView
    private val tabViews = linkedMapOf<SettingsTab, Pair<TextView, View>>()
    private val panel: FrameLayout
    private val advancedContent: LinearLayout
    private val emptyContent: LinearLayout

    private val languageRow: BuiltSelectorRow
    private val themeRow: BuiltSelectorRow
    private val ambientRow: BuiltSelectorRow

    private val advancedEmptyHintView: TextView
    private val engineList: LinearLayout
    private val engineNote: TextView
    private val changeHint: ControllerHintView
    private val backHint: ControllerHintView
    private val selectHint: ControllerHintView

    private var currentTab: SettingsTab = SettingsTab.ADVANCED
    private var currentLanguage: AppLanguage = AppLanguage.INDONESIAN
    private var currentTheme: AppTheme = AppTheme.BLUE
    private var currentAmbientEnabled: Boolean = true
    private var currentFocusedRow: AdvancedRow = AdvancedRow.LANGUAGE

    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var isSwiping = false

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
        val backBtn = HeaderActionIconView(context, HeaderGlyph.BACK_ARROW, onBack)
        val resetBtn = HeaderActionIconView(context, HeaderGlyph.RESET, onResetDefaults)
        val searchBtn = HeaderActionIconView(context, HeaderGlyph.SEARCH) {
            onSelectTab(SettingsTab.ADVANCED)
        }
        Motion.attachPressFeedback(backBtn, 0.88f)
        Motion.attachPressFeedback(resetBtn, 0.88f)
        Motion.attachPressFeedback(searchBtn, 0.88f)

        actionsRow.addView(backBtn, LayoutParams(context.dp(36), context.dp(36)))
        actionsRow.addView(resetBtn, LayoutParams(context.dp(36), context.dp(36)).apply { marginStart = context.dp(8) })
        actionsRow.addView(searchBtn, LayoutParams(context.dp(36), context.dp(36)).apply { marginStart = context.dp(8) })

        header.addView(
            actionsRow,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END),
        )
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Centered tab bar flanked by bumper buttons
        val tabBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        val prevBumper = BumperButtonView(context, isRight = false) {
            val tabs = SettingsTab.entries
            val prevIdx = (tabs.indexOf(currentTab) - 1 + tabs.size) % tabs.size
            onSelectTab(tabs[prevIdx])
        }
        Motion.attachPressFeedback(prevBumper, 0.86f)
        tabBar.addView(prevBumper, LayoutParams(context.dp(21), context.dp(21)).apply {
            marginEnd = context.dp(12)
        })

        val scrollView = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val tabsContainer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        SettingsTab.entries.forEachIndexed { index, tab ->
            val col = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(context.dp(4), 0, context.dp(4), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    onSelectTab(tab)
                    Motion.popValue(this)
                }
            }
            Motion.attachPressFeedback(col, 0.92f)
            val label = TextView(context).apply {
                setPadding(0, context.dp(6), 0, context.dp(6))
                styleText(sizeSp = 13f, color = Colors.TextSecondary, bold = true, letterSpacingEm = 0.06f)
            }
            val underline = View(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
            }
            col.addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            col.addView(underline, LayoutParams(context.dp(56), context.dpF(2.5f).toInt().coerceAtLeast(2)))
            tabViews[tab] = label to underline
            tabsContainer.addView(col, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) marginStart = context.dp(18)
            })
        }
        scrollView.addView(tabsContainer)
        tabBar.addView(scrollView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        val nextBumper = BumperButtonView(context, isRight = true) {
            val tabs = SettingsTab.entries
            val nextIdx = (tabs.indexOf(currentTab) + 1) % tabs.size
            onSelectTab(tabs[nextIdx])
        }
        Motion.attachPressFeedback(nextBumper, 0.86f)
        tabBar.addView(nextBumper, LayoutParams(context.dp(21), context.dp(21)).apply {
            marginStart = context.dp(12)
        })

        addView(tabBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(10)
            bottomMargin = context.dp(10)
        })

        // Framed panel with smooth horizontal swipe/drag between tabs!
        panel = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(4f)
                setColor(Colors.MidnightPanel)
                setStroke(context.dp(1), Colors.PanelBorder)
            }
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        swipeStartX = ev.rawX
                        swipeStartY = ev.rawY
                        isSwiping = false
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.rawX - swipeStartX
                        val dy = ev.rawY - swipeStartY
                        if (!isSwiping && abs(dx) > context.dpF(18f) && abs(dx) > abs(dy) * 1.4f) {
                            isSwiping = true
                        }
                        if (isSwiping) {
                            val active = if (currentTab == SettingsTab.ADVANCED) advancedContent else emptyContent
                            active.translationX = (dx * 0.25f).coerceIn(-context.dpF(28f), context.dpF(28f))
                        }
                    }

                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> {
                        val dx = ev.rawX - swipeStartX
                        val active = if (currentTab == SettingsTab.ADVANCED) advancedContent else emptyContent
                        active.animate().translationX(0f).setDuration(190L).setInterpolator(Motion.SoftSpring).start()
                        if (isSwiping && abs(dx) > context.dpF(56f)) {
                            val tabs = SettingsTab.entries
                            val idx = tabs.indexOf(currentTab)
                            val nextIdx = if (dx < 0) (idx + 1) % tabs.size else (idx - 1 + tabs.size) % tabs.size
                            onSelectTab(tabs[nextIdx])
                            isSwiping = false
                            return@setOnTouchListener true
                        }
                        isSwiping = false
                    }
                }
                false
            }
        }

        // ADVANCED tab content: Language, Theme & Icon, and Ambient Sound
        advancedContent = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.VISIBLE
        }

        languageRow = buildSelectorRow(
            onRowClick = {
                if (currentFocusedRow == AdvancedRow.LANGUAGE) {
                    onLanguageChange(currentLanguage.next())
                    Motion.popValue(languageRow.value)
                } else {
                    onSelectAdvancedRow(AdvancedRow.LANGUAGE)
                }
            },
            onPrevClick = {
                onSelectAdvancedRow(AdvancedRow.LANGUAGE)
                onLanguageChange(currentLanguage.previous())
                Motion.popValue(languageRow.value)
            },
            onNextClick = {
                onSelectAdvancedRow(AdvancedRow.LANGUAGE)
                onLanguageChange(currentLanguage.next())
                Motion.popValue(languageRow.value)
            },
        )
        advancedContent.addView(languageRow.row, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(58)))
        advancedContent.addView(buildDivider(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))

        themeRow = buildSelectorRow(
            onRowClick = {
                if (currentFocusedRow == AdvancedRow.THEME) {
                    onThemeChange(currentTheme.next())
                    Motion.popValue(themeRow.value)
                } else {
                    onSelectAdvancedRow(AdvancedRow.THEME)
                }
            },
            onPrevClick = {
                onSelectAdvancedRow(AdvancedRow.THEME)
                onThemeChange(currentTheme.previous())
                Motion.popValue(themeRow.value)
            },
            onNextClick = {
                onSelectAdvancedRow(AdvancedRow.THEME)
                onThemeChange(currentTheme.next())
                Motion.popValue(themeRow.value)
            },
        )
        advancedContent.addView(themeRow.row, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(58)))
        advancedContent.addView(buildDivider(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))

        ambientRow = buildSelectorRow(
            onRowClick = {
                if (currentFocusedRow == AdvancedRow.AMBIENT) {
                    onAmbientToggle()
                    Motion.popValue(ambientRow.value)
                } else {
                    onSelectAdvancedRow(AdvancedRow.AMBIENT)
                }
            },
            onPrevClick = {
                onSelectAdvancedRow(AdvancedRow.AMBIENT)
                onAmbientToggle()
                Motion.popValue(ambientRow.value)
            },
            onNextClick = {
                onSelectAdvancedRow(AdvancedRow.AMBIENT)
                onAmbientToggle()
                Motion.popValue(ambientRow.value)
            },
        )
        advancedContent.addView(ambientRow.row, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(58)))
        advancedContent.addView(buildDivider(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))

        val advancedEmptyBox = FrameLayout(context)
        advancedEmptyHintView = TextView(context).apply {
            styleText(sizeSp = 12f, color = Colors.TextSubtle, bold = false)
            gravity = Gravity.CENTER
        }
        advancedEmptyBox.addView(
            advancedEmptyHintView,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        advancedContent.addView(advancedEmptyBox, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        panel.addView(advancedContent, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // All other tabs: the engine's settings, one row each
        emptyContent = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
        }
        engineList = LinearLayout(context).apply { orientation = VERTICAL }
        engineNote = TextView(context).apply {
            styleText(sizeSp = 11f, color = Colors.TextSubtle, bold = false)
            gravity = Gravity.CENTER
            setPadding(0, context.dp(4), 0, context.dp(4))
        }
        emptyContent.addView(ScrollView(context).apply { addView(engineList) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        emptyContent.addView(engineNote, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        panel.addView(emptyContent, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        addView(
            panel,
            LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                bottomMargin = context.dp(14)
            },
        )

        // Footer bar: functional gamepad hints on right
        val footer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        changeHint = ControllerHintView(context, ControllerGlyph.DPAD, "") {
            if (currentTab == SettingsTab.ADVANCED) {
                val rows = AdvancedRow.entries
                val nextRow = rows[(rows.indexOf(currentFocusedRow) + 1) % rows.size]
                onSelectAdvancedRow(nextRow)
            } else {
                onSelectTab(SettingsTab.ADVANCED)
            }
        }
        Motion.attachPressFeedback(changeHint, 0.92f)
        backHint = ControllerHintView(context, ControllerGlyph.CIRCLE, "", onBack)
        Motion.attachPressFeedback(backHint, 0.92f)
        selectHint = ControllerHintView(context, ControllerGlyph.CROSS, "") {
            if (currentTab == SettingsTab.ADVANCED) {
                when (currentFocusedRow) {
                    AdvancedRow.LANGUAGE -> onLanguageChange(currentLanguage.next())
                    AdvancedRow.THEME -> onThemeChange(currentTheme.next())
                    AdvancedRow.AMBIENT -> onAmbientToggle()
                }
            }
        }
        Motion.attachPressFeedback(selectHint, 0.92f)
        footer.addView(changeHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        footer.addView(backHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(14) })
        footer.addView(selectHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(14) })
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun buildDivider(): View = View(context).apply {
        setBackgroundColor(Colors.RowDivider)
    }

    private data class BuiltSelectorRow(
        val row: FocusHighlightView,
        val label: TextView,
        val value: TextView,
        val leftArrow: ChevronView,
        val rightArrow: ChevronView,
    )

    private fun buildSelectorRow(
        onRowClick: () -> Unit,
        onPrevClick: () -> Unit,
        onNextClick: () -> Unit,
    ): BuiltSelectorRow {
        val row = FocusHighlightView(context, gradientEndFraction = 1.0f).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { onRowClick() }
        }
        Motion.attachPressFeedback(row, 0.975f)
        val rowInner = FrameLayout(context).apply {
            setPadding(context.dp(24), 0, context.dp(24), 0)
        }
        val labelView = TextView(context).apply {
            styleText(sizeSp = 14f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.055f)
        }
        rowInner.addView(
            labelView,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START),
        )

        val valueSelector = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val leftArrowGlyph = ChevronView(context, isRight = false, color = Colors.TextPrimary)
        val leftArrow = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { onPrevClick() }
            addView(leftArrowGlyph, FrameLayout.LayoutParams(context.dp(10), context.dp(10), Gravity.CENTER))
        }
        Motion.attachPressFeedback(leftArrow, 0.80f)
        val valueView = TextView(context).apply {
            gravity = Gravity.CENTER
            styleText(sizeSp = 14f, color = Colors.TextPrimary, bold = true, letterSpacingEm = 0.02f)
        }
        val rightArrowGlyph = ChevronView(context, isRight = true, color = Colors.TextPrimary)
        val rightArrow = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { onNextClick() }
            addView(rightArrowGlyph, FrameLayout.LayoutParams(context.dp(10), context.dp(10), Gravity.CENTER))
        }
        Motion.attachPressFeedback(rightArrow, 0.80f)
        valueSelector.addView(leftArrow, LayoutParams(context.dp(26), context.dp(26)))
        valueSelector.addView(valueView, LayoutParams(context.dp(116), LayoutParams.WRAP_CONTENT))
        valueSelector.addView(rightArrow, LayoutParams(context.dp(26), context.dp(26)))

        rowInner.addView(
            valueSelector,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END),
        )
        row.addView(rowInner, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        return BuiltSelectorRow(row, labelView, valueView, leftArrowGlyph, rightArrowGlyph)
    }

    private fun bindSelectorRow(built: BuiltSelectorRow, label: String, value: String, focused: Boolean) {
        val valueColor = if (focused) Colors.AccentValueCyan else Colors.TextPrimary
        built.label.text = label
        built.value.text = value
        built.value.setTextColor(valueColor)
        built.leftArrow.setColor(valueColor)
        built.rightArrow.setColor(valueColor)
        built.row.setFocusedHighlight(focused, animate = true)
        built.row.refreshTheme()
    }

    /** Draws the rows of the current tab again; also called after a driver was imported. */
    fun renderRows() {
        engineList.removeAllViews()
        for (item in rowsFor(currentTab)) {
            fun change(by: Int) {
                item.step(by)
                post { renderRows() }
            }
            val built = buildSelectorRow({ change(1) }, { change(-1) }, { change(1) })
            bindSelectorRow(built, item.label, item.value(), false)
            engineList.addView(built.row, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(52)))
            engineList.addView(buildDivider(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))
        }
    }

    fun bind(
        strings: AppStrings,
        language: AppLanguage,
        theme: AppTheme,
        ambientEnabled: Boolean,
        activeTab: SettingsTab,
        focusedAdvancedRow: AdvancedRow,
    ) {
        val prevIdx = SettingsTab.entries.indexOf(currentTab)
        val nextIdx = SettingsTab.entries.indexOf(activeTab)
        val tabChanged = activeTab != currentTab
        currentLanguage = language
        currentTheme = theme
        currentAmbientEnabled = ambientEnabled
        currentTab = activeTab
        currentFocusedRow = focusedAdvancedRow

        titleView.text = strings.settingsTitle

        tabViews.forEach { (tab, pair) ->
            val (label, underline) = pair
            val isSelected = tab == activeTab
            label.text = when (tab) {
                SettingsTab.DISPLAY -> strings.tabDisplay
                SettingsTab.GRAPHICS -> strings.tabGraphics
                SettingsTab.DRIVER -> strings.tabDriver
                SettingsTab.CONTROLS -> strings.tabControls
                SettingsTab.ADVANCED -> strings.tabAdvanced
            }
            label.styleText(
                sizeSp = 13f,
                color = if (isSelected) Colors.TextPrimary else Colors.withAlpha(Colors.TextSecondary, 0.80f),
                bold = true,
                letterSpacingEm = 0.06f,
            )
            underline.setBackgroundColor(if (isSelected) Colors.AccentTabUnderline else Color.TRANSPARENT)
        }

        val targetContent = if (activeTab == SettingsTab.ADVANCED) advancedContent else emptyContent
        val otherContent = if (activeTab == SettingsTab.ADVANCED) emptyContent else advancedContent
        targetContent.visibility = View.VISIBLE
        otherContent.visibility = View.GONE
        if (tabChanged) {
            Motion.slideInHorizontal(targetContent, direction = if (nextIdx >= prevIdx) 1 else -1)
        }

        if (activeTab == SettingsTab.ADVANCED) {
            bindSelectorRow(languageRow, strings.settingLanguage, language.displayName, focusedAdvancedRow == AdvancedRow.LANGUAGE)
            bindSelectorRow(
                themeRow,
                strings.settingTheme,
                when (theme) {
                    AppTheme.BLUE -> strings.themeBlue
                    AppTheme.ORANGE -> strings.themeOrange
                },
                focusedAdvancedRow == AdvancedRow.THEME,
            )
            bindSelectorRow(
                ambientRow,
                strings.settingAmbient,
                if (ambientEnabled) strings.valueOn else strings.valueOff,
                focusedAdvancedRow == AdvancedRow.AMBIENT,
            )
            advancedEmptyHintView.text = strings.settingsEmptyHint
        } else {
            renderRows()
            engineNote.text = "Berlaku saat game dimulai ulang"
        }

        changeHint.setLabel(strings.hintChange)
        backHint.setLabel(strings.hintBack)
        selectHint.setLabel(strings.hintSelect)
    }
}
