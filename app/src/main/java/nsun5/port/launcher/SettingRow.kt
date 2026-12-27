package nsun5.port.launcher

/** One settings line: [value] is what is shown, [step] moves to the previous (-1) or next (+1) choice. */
class SettingRow(val label: String, val value: () -> String, val step: (Int) -> Unit)
