package com.nsun5.app.ui.screens

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.nsun5.app.localization.AppLanguage
import com.nsun5.app.localization.AppStrings
import com.nsun5.app.ui.components.BumperButtonView
import com.nsun5.app.ui.components.ChevronView
import com.nsun5.app.ui.components.ControllerGlyph
import com.nsun5.app.ui.components.ControllerHintView
import com.nsun5.app.ui.components.FocusHighlightView
import com.nsun5.app.ui.components.HeaderActionIconView
import com.nsun5.app.ui.components.HeaderGlyph
import com.nsun5.app.ui.theme.AppTheme
import com.nsun5.app.ui.theme.Colors
import com.nsun5.app.ui.theme.dp
import com.nsun5.app.ui.theme.dpF
import com.nsun5.app.ui.theme.styleText

enum class SettingsTab {
    DISPLAY,
    GRAPHICS,
    DRIVER,
    CONTROLS,
    ONLINE,
    ADVANCED,
}

enum class AdvancedRow {
    LANGUAGE,
    THEME,
}

class SettingsScreenView(
    context: Context,
    private val onSelectTab: (SettingsTab) -> Unit,
    private val onSelectAdvancedRow: (AdvancedRow) -> Unit,
    private val onLanguageChange: (AppLanguage) -> Unit,
    private val onThemeChange: (AppTheme) -> Unit,
    private val onBack: () -> Unit,
    private val onPlaceholderAction: () -> Unit,
) : LinearLayout(context) {

    private val titleView: TextView
    private val tabViews = linkedMapOf<SettingsTab, Pair<TextView, View>>()
    private val advancedContent: LinearLayout
    private val emptyContent: LinearLayout

    private val languageRow: FocusHighlightView
    private val languageLabelView: TextView
    private val languageValueView: TextView
    private val languageLeftArrow: ChevronView
    private val languageRightArrow: ChevronView

    private val themeRow: FocusHighlightView
    private val themeLabelView: TextView
    private val themeValueView: TextView
    private val themeLeftArrow: ChevronView
    private val themeRightArrow: ChevronView

    private val advancedEmptyHintView: TextView
    private val otherEmptyTitleView: TextView
    private val otherEmptyHintView: TextView
    private val changeHint: ControllerHintView
    private val backHint: ControllerHintView
    private val selectHint: ControllerHintView

    private var currentTab: SettingsTab = SettingsTab.DISPLAY
    private var currentLanguage: AppLanguage = AppLanguage.INDONESIAN
    private var currentTheme: AppTheme = AppTheme.BLUE
    private var currentFocusedRow: AdvancedRow = AdvancedRow.LANGUAGE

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
        val resetBtn = HeaderActionIconView(context, HeaderGlyph.RESET, onPlaceholderAction)
        val searchBtn = HeaderActionIconView(context, HeaderGlyph.SEARCH, onPlaceholderAction)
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
                setOnClickListener { onSelectTab(tab) }
            }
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
        tabBar.addView(nextBumper, LayoutParams(context.dp(21), context.dp(21)).apply {
            marginStart = context.dp(12)
        })

        addView(tabBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(10)
            bottomMargin = context.dp(10)
        })

        // Framed panel
        val panel = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Colors.MidnightPanel)
                setStroke(context.dp(1), Colors.PanelBorder)
            }
        }

        // ADVANCED tab content: Language & Theme/Icon selector
        advancedContent = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
        }

        // Row 1: Language
        val langBuilt = buildSelectorRow(
            onRowClick = {
                if (currentFocusedRow == AdvancedRow.LANGUAGE) {
                    onLanguageChange(currentLanguage.next())
                } else {
                    onSelectAdvancedRow(AdvancedRow.LANGUAGE)
                }
            },
            onPrevClick = {
                onSelectAdvancedRow(AdvancedRow.LANGUAGE)
                onLanguageChange(currentLanguage.previous())
            },
            onNextClick = {
                onSelectAdvancedRow(AdvancedRow.LANGUAGE)
                onLanguageChange(currentLanguage.next())
            },
        )
        languageRow = langBuilt.row
        languageLabelView = langBuilt.label
        languageValueView = langBuilt.value
        languageLeftArrow = langBuilt.leftArrow
        languageRightArrow = langBuilt.rightArrow
        advancedContent.addView(languageRow, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(58)))

        val divider1 = View(context).apply {
            setBackgroundColor(Colors.RowDivider)
        }
        advancedContent.addView(divider1, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))

        // Row 2: Theme & App Icon
        val themeBuilt = buildSelectorRow(
            onRowClick = {
                if (currentFocusedRow == AdvancedRow.THEME) {
                    onThemeChange(currentTheme.next())
                } else {
                    onSelectAdvancedRow(AdvancedRow.THEME)
                }
            },
            onPrevClick = {
                onSelectAdvancedRow(AdvancedRow.THEME)
                onThemeChange(currentTheme.previous())
            },
            onNextClick = {
                onSelectAdvancedRow(AdvancedRow.THEME)
                onThemeChange(currentTheme.next())
            },
        )
        themeRow = themeBuilt.row
        themeLabelView = themeBuilt.label
        themeValueView = themeBuilt.value
        themeLeftArrow = themeBuilt.leftArrow
        themeRightArrow = themeBuilt.rightArrow
        advancedContent.addView(themeRow, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(58)))

        val divider2 = View(context).apply {
            setBackgroundColor(Colors.RowDivider)
        }
        advancedContent.addView(divider2, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))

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

        // Empty content for all other tabs (including Display)
        emptyContent = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            visibility = View.VISIBLE
        }
        otherEmptyTitleView = TextView(context).apply {
            styleText(sizeSp = 15f, color = Colors.TextMuted, bold = true, letterSpacingEm = 0.025f)
            gravity = Gravity.CENTER
        }
        otherEmptyHintView = TextView(context).apply {
            styleText(sizeSp = 12f, color = Colors.TextSubtle, bold = false)
            gravity = Gravity.CENTER
        }
        emptyContent.addView(otherEmptyTitleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        emptyContent.addView(otherEmptyHintView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(6)
        })
        panel.addView(emptyContent, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        addView(
            panel,
            LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                bottomMargin = context.dp(14)
            },
        )

        // Footer bar: gamepad hints on right
        val footer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        changeHint = ControllerHintView(context, ControllerGlyph.DPAD, "")
        backHint = ControllerHintView(context, ControllerGlyph.CIRCLE, "", onBack)
        selectHint = ControllerHintView(context, ControllerGlyph.CROSS, "") {
            if (currentTab == SettingsTab.ADVANCED) {
                when (currentFocusedRow) {
                    AdvancedRow.LANGUAGE -> onLanguageChange(currentLanguage.next())
                    AdvancedRow.THEME -> onThemeChange(currentTheme.next())
                }
            }
        }
        footer.addView(changeHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        footer.addView(backHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(14) })
        footer.addView(selectHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(14) })
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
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
        val leftArrowGlyph = ChevronView(context, isRight = false, color = Colors.AccentValueCyan)
        val leftArrow = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { onPrevClick() }
            addView(leftArrowGlyph, FrameLayout.LayoutParams(context.dp(10), context.dp(10), Gravity.CENTER))
        }
        val valueView = TextView(context).apply {
            styleText(sizeSp = 14f, color = Colors.AccentValueCyan, bold = true, letterSpacingEm = 0.02f)
        }
        val rightArrowGlyph = ChevronView(context, isRight = true, color = Colors.AccentValueCyan)
        val rightArrow = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { onNextClick() }
            addView(rightArrowGlyph, FrameLayout.LayoutParams(context.dp(10), context.dp(10), Gravity.CENTER))
        }
        valueSelector.addView(leftArrow, LayoutParams(context.dp(26), context.dp(26)))
        valueSelector.addView(valueView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = context.dp(12)
            marginEnd = context.dp(12)
        })
        valueSelector.addView(rightArrow, LayoutParams(context.dp(26), context.dp(26)))

        rowInner.addView(
            valueSelector,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END),
        )
        row.addView(rowInner, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        return BuiltSelectorRow(row, labelView, valueView, leftArrowGlyph, rightArrowGlyph)
    }

    fun bind(
        strings: AppStrings,
        language: AppLanguage,
        theme: AppTheme,
        activeTab: SettingsTab,
        focusedAdvancedRow: AdvancedRow,
    ) {
        currentLanguage = language
        currentTheme = theme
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
                SettingsTab.ONLINE -> strings.tabOnline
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

        if (activeTab == SettingsTab.ADVANCED) {
            advancedContent.visibility = View.VISIBLE
            emptyContent.visibility = View.GONE

            val langFocused = focusedAdvancedRow == AdvancedRow.LANGUAGE
            val themeFocused = focusedAdvancedRow == AdvancedRow.THEME

            languageLabelView.text = strings.settingLanguage
            languageValueView.text = language.displayName
            languageValueView.setTextColor(Colors.AccentValueCyan)
            languageLeftArrow.setColor(Colors.AccentValueCyan)
            languageRightArrow.setColor(Colors.AccentValueCyan)
            languageRow.setFocusedHighlight(langFocused, animate = true)
            languageRow.refreshTheme()

            themeLabelView.text = strings.settingTheme
            themeValueView.text = when (theme) {
                AppTheme.BLUE -> strings.themeBlue
                AppTheme.ORANGE -> strings.themeOrange
            }
            themeValueView.setTextColor(Colors.AccentValueCyan)
            themeLeftArrow.setColor(Colors.AccentValueCyan)
            themeRightArrow.setColor(Colors.AccentValueCyan)
            themeRow.setFocusedHighlight(themeFocused, animate = true)
            themeRow.refreshTheme()

            advancedEmptyHintView.text = strings.settingsEmptyHint
        } else {
            advancedContent.visibility = View.GONE
            emptyContent.visibility = View.VISIBLE
            otherEmptyTitleView.text = strings.settingsEmptyMessage
            otherEmptyHintView.text = strings.settingsEmptyHint
        }

        changeHint.setLabel(strings.hintChange)
        backHint.setLabel(strings.hintBack)
        selectHint.setLabel(strings.hintSelect)
    }
}
