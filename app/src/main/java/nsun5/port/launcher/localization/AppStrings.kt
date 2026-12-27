package nsun5.port.launcher.localization

data class AppStrings(
    // Home menu items
    val menuPlay: String,
    val menuManager: String,
    val menuSettings: String,
    val descPlay: String,
    val descManager: String,
    val descSettings: String,

    // Screen headers
    val managerTitle: String,
    val settingsTitle: String,
    val musicTitle: String,

    // Manager strings
    val modsInstalledZero: String,
    val managerEmptyTitle: String,
    val managerEmptySubtitle: String,

    // Settings category tabs
    val tabDisplay: String,
    val tabGraphics: String,
    val tabDriver: String,
    val tabControls: String,
    val tabOnline: String,
    val tabAdvanced: String,

    // Settings rows (in Advanced tab: Language, Theme, Ambient Sound)
    val settingLanguage: String,
    val settingTheme: String,
    val settingAmbient: String,
    val themeBlue: String,
    val themeOrange: String,
    val valueOn: String,
    val valueOff: String,
    val settingsEmptyMessage: String,
    val settingsEmptyHint: String,

    // Music player strings
    val musicSearchHint: String,
    val musicSearchAction: String,
    val musicHomeTab: String,
    val musicResultsTab: String,
    val musicQueueTab: String,
    val musicLyricsTab: String,
    val musicEmptyResults: String,
    val musicEmptyQueue: String,
    val musicNoLyrics: String,
    val musicLoading: String,
    val musicNowPlayingIdle: String,
    val musicRepeatOne: String,
    val musicStop: String,

    // Gamepad / bottom bar hints
    val hintNavigate: String,
    val hintChange: String,
    val hintSelect: String,
    val hintBack: String,
    val hintImport: String,
    val hintDelete: String,
    val hintToggle: String,

    // Non-blocking UI notices
    val noticeUiOnlyPlay: String,
    val noticeUiOnlyFeature: String,
    val noticeLanguageChanged: String,
    val noticeThemeChangedBlue: String,
    val noticeThemeChangedOrange: String,
    val noticeAmbientOn: String,
    val noticeAmbientOff: String,
    val noticeSettingsReset: String,
    val noticeLinkUnavailable: String,
)

private val IndonesianStrings = AppStrings(
    menuPlay = "MAIN",
    menuManager = "MANAGER",
    menuSettings = "PENGATURAN",
    descPlay = "Mulai permainan Naruto Shippuden: Ultimate Ninja 5.",
    descManager = "Kelola mod, paket tekstur, dan data permainan.",
    descSettings = "Atur tampilan, grafis, kontrol, dan konfigurasi sistem permainan.",

    managerTitle = "MANAGER",
    settingsTitle = "PENGATURAN",
    musicTitle = "MUSIK",

    modsInstalledZero = "0 MOD TERPASANG",
    managerEmptyTitle = "Belum ada mod terpasang",
    managerEmptySubtitle = "Daftar mod masih kosong (khusus tampilan).",

    tabDisplay = "TAMPILAN",
    tabGraphics = "GRAFIS",
    tabDriver = "DRIVER",
    tabControls = "KONTROL",
    tabOnline = "ONLINE",
    tabAdvanced = "SISTEM",

    settingLanguage = "BAHASA APLIKASI",
    settingTheme = "TEMA & IKON",
    settingAmbient = "SUARA AMBIENT",
    themeBlue = "Biru",
    themeOrange = "Oranye",
    valueOn = "Aktif",
    valueOff = "Mati",
    settingsEmptyMessage = "Belum ada pengaturan",
    settingsEmptyHint = "Pengaturan tambahan dikosongkan untuk tahap tampilan awal.",

    musicSearchHint = "Cari lagu, artis, atau OST Naruto...",
    musicSearchAction = "CARI",
    musicHomeTab = "BERANDA",
    musicResultsTab = "HASIL",
    musicQueueTab = "ANTREAN",
    musicLyricsTab = "LIRIK",
    musicEmptyResults = "Ketik judul lagu lalu tekan CARI",
    musicEmptyQueue = "Antrean musik masih kosong",
    musicNoLyrics = "Lirik tidak tersedia untuk lagu ini",
    musicLoading = "Memuat...",
    musicNowPlayingIdle = "Pilih lagu untuk mulai memutar",
    musicRepeatOne = "Ulang 1",
    musicStop = "STOP",

    hintNavigate = "NAVIGASI",
    hintChange = "UBAH",
    hintSelect = "PILIH",
    hintBack = "KEMBALI",
    hintImport = "IMPOR",
    hintDelete = "HAPUS",
    hintToggle = "AKTIF",

    noticeUiOnlyPlay = "Khusus tampilan — engine game belum terhubung.",
    noticeUiOnlyFeature = "Belum tersedia — khusus tampilan.",
    noticeLanguageChanged = "Bahasa diubah ke Indonesia",
    noticeThemeChangedBlue = "Tema & ikon aplikasi diubah ke Biru",
    noticeThemeChangedOrange = "Tema & ikon aplikasi diubah ke Oranye (PS2)",
    noticeAmbientOn = "Suara ambient aktif",
    noticeAmbientOff = "Suara ambient dimatikan",
    noticeSettingsReset = "Pengaturan dikembalikan ke bawaan",
    noticeLinkUnavailable = "Tidak dapat membuka tautan di perangkat ini.",
)

private val EnglishStrings = AppStrings(
    menuPlay = "PLAY",
    menuManager = "MANAGER",
    menuSettings = "SETTINGS",
    descPlay = "Start Naruto Shippuden: Ultimate Ninja 5.",
    descManager = "Manage mods, texture packs, and game data.",
    descSettings = "Configure display, graphics, controls, and system settings.",

    managerTitle = "MANAGER",
    settingsTitle = "SETTINGS",
    musicTitle = "MUSIC",

    modsInstalledZero = "0 MODS INSTALLED",
    managerEmptyTitle = "No mods installed",
    managerEmptySubtitle = "Mod list is empty (UI preview only).",

    tabDisplay = "DISPLAY",
    tabGraphics = "GRAPHICS",
    tabDriver = "DRIVER",
    tabControls = "CONTROLS",
    tabOnline = "ONLINE",
    tabAdvanced = "SYSTEM",

    settingLanguage = "APP LANGUAGE",
    settingTheme = "THEME & ICON",
    settingAmbient = "AMBIENT SOUND",
    themeBlue = "Blue",
    themeOrange = "Orange",
    valueOn = "On",
    valueOff = "Off",
    settingsEmptyMessage = "No settings yet",
    settingsEmptyHint = "Additional settings are left empty for the initial UI stage.",

    musicSearchHint = "Search songs, artists, or Naruto OST...",
    musicSearchAction = "SEARCH",
    musicHomeTab = "HOME",
    musicResultsTab = "RESULTS",
    musicQueueTab = "QUEUE",
    musicLyricsTab = "LYRICS",
    musicEmptyResults = "Type a song title and tap SEARCH",
    musicEmptyQueue = "Music queue is empty",
    musicNoLyrics = "Lyrics are unavailable for this track",
    musicLoading = "Loading...",
    musicNowPlayingIdle = "Select a track to start playing",
    musicRepeatOne = "Repeat 1",
    musicStop = "STOP",

    hintNavigate = "NAVIGATE",
    hintChange = "CHANGE",
    hintSelect = "SELECT",
    hintBack = "BACK",
    hintImport = "IMPORT",
    hintDelete = "DELETE",
    hintToggle = "ON",

    noticeUiOnlyPlay = "UI preview only — game engine is not connected yet.",
    noticeUiOnlyFeature = "Not available yet — UI preview only.",
    noticeLanguageChanged = "Language switched to English",
    noticeThemeChangedBlue = "Theme & app icon switched to Blue",
    noticeThemeChangedOrange = "Theme & app icon switched to Orange (PS2)",
    noticeAmbientOn = "Ambient sound enabled",
    noticeAmbientOff = "Ambient sound muted",
    noticeSettingsReset = "Settings reset to defaults",
    noticeLinkUnavailable = "Unable to open this link on your device.",
)

fun AppLanguage.strings(): AppStrings = when (this) {
    AppLanguage.INDONESIAN -> IndonesianStrings
    AppLanguage.ENGLISH -> EnglishStrings
}
