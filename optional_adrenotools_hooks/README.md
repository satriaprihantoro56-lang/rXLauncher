# Optional AdrenoTools Hook Libraries (Backup)

Folder ini menyimpan 4 library hook runtime **AdrenoTools** untuk memuat custom driver GPU Turnip/Adreno di perangkat Snapdragon non-root:

- `libfile_redirect_hook.so` (redirect path file driver)
- `libgsl_alloc_hook.so` (hook alokasi memori KGSL/Adreno)
- `libhook_impl.so` (inti interceptor/hook)
- `libmain_hook.so` (hook `dlopen` / loader driver)

Keempat file ini **sengaja tidak dimasukkan** ke `app/src/main/jniLibs/arm64-v8a/` agar APK tetap hanya memuat 1 library utama (`libnsun5port.so`) dengan driver Vulkan bawaan HP (seperti PotatoRecomp).

Jika suatu saat ingin mengaktifkan kembali custom driver Turnip/AdrenoTools:
1. Salin keempat file `.so` ini ke `app/src/main/jniLibs/arm64-v8a/`.
2. Hubungkan pemanggilan `adrenotools_open_libvulkan` menggunakan `driverDir`, `driverLib`, dan `hookDir` di `recomp/android/gsown/hlgs_export.cpp` / backend Vulkan DiligentCore.
