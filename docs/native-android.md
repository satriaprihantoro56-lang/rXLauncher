# Full native Android (tanpa SDL3)

Build dengan `HL_NO_SDL3=1 recomp/android/build.sh` (CMake: `-DHL_NO_SDL3=ON`). `libSDL3.so` (11,39 MB) dan
`android/app/src/main/java/org/libsdl/app/` tidak dipakai lagi.

| Dulu (SDL3) | Sekarang |
|---|---|
| `SDLActivity` + `SDLSurface` | `GameActivity : Activity` + `GameSurfaceView` (SurfaceView) |
| `SDL_main` dipanggil SDL | `NativePlatformBridge.nativeStart` → thread `un5-main` → `hl_un5_main` |
| `SDL_CreateWindow` / pointer ANativeWindow | `Surface` → `nativeSurfaceChanged` → `State::window()` |
| `WILL_ENTER_BACKGROUND` / `DID_ENTER_FOREGROUND` | `nativeLifecycle(2/3)` + handshake `surfaceDestroyed` (UI thread menunggu engine melepas surface) |
| `SDL_Gamepad` di `updatePad` | `GameActivity` → `PadTranslator` (peta default = `PadMap.DEFAULT_KEYS`) → `TouchBridge.setPhysical` → `nativeSetPad` |
| `SDL_GetTicks` / `SDL_Delay` | `hl::native_platform::ticksMs()` / `delayMs()` |
| `SDL_ShowSimpleMessageBox` | `showError()` → log + `NativePlatformBridge.showFatal` (AlertDialog) |
| SDL audio (`SDL_AudioStream`) | AAudio (`native/audio/aaudio_backend.cpp`), drift ±1% lewat `setRateRatio`, reconnect saat perangkat putus |

Syarat build: `HL_NO_SDL3=ON` otomatis memaksa `HL_USE_NATIVE_SEAMS=ON` dan `HL_NATIVE_USE_AAUDIO=ON`. Dengan
`libhlgs.so` (diganti nama jadi `libbt4gsx.so`) tidak ada lagi dependensi SDL di APK (`readelf -d` libhlgs: hanya
liblog, libandroid, libdl, libm, libc). `libbt4gsx.so` lama (ARMSX2) masih menautkan SDL3 statis miliknya sendiri.

Tes di PC: `sh tests/run_native_android.sh` (state machine surface + TSan, resampler AAudio).
