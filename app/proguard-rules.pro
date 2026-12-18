-keep class com.rxlabs.app.** { *; }
-keep class top.niunaijun.** { *; }
-keep class black.** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class me.weishu.reflection.** { *; }
-dontwarn com.moandjiezana.toml.**
-dontwarn top.niunaijun.**
-dontwarn rikka.shizuku.**

# WebUI modul: jembatan JS (dipanggil dari halaman, jangan di-rename/dibuang)
-keepclassmembers class com.rxlabs.app.ModWebUi$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
