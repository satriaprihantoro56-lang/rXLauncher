package nsun5.port.launcher

/**
 * One settings line: [value] is what is shown, [step] moves to the previous (-1) or next (+1) choice.
 * An [action] row runs [step] when picked and has no arrows.
 */
class SettingRow(val label: String, val value: () -> String, val step: (Int) -> Unit, val action: Boolean = false)
