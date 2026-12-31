# NSUN5 Android

Native ARM64 port of Naruto Shippuden: Ultimate Ninja 5 (PS2), made with static recompilation (PS2Recomp).
No game is included: you need your own copy.

| Folder | Contents |
|---|---|
| `app/` | Android launcher and menus |
| `android/` | Game host, Vulkan renderer, audio, `native/` layer |
| `games/nsun5/` | Game-specific: overlays, NTSC, 60 fps, VU1 native |
| `ps2xRecomp/`, `ps2xAnalyzer/` | PS2 code to C++ |
| `ps2xRuntime/`, `ps2xIOP/` | Runtime and IOP |
| `tools/` | Build and analysis tools (`tools/build.sh`) |
| `online/` | Online relay server |
| `docs/` | Project notes and history |

## Before a public release

- `tools/disc/*.zip` holds game files: remove them and give the build your own disc files.
- `keystore/` holds the signing key and its password: move them to CI secrets.
- `games/nsun5/vu1_native/` is generated from the game's microcode.
- Git history keeps removed files: publish from a new, clean repository.

Licence: GPL-3.0 (`LICENSE`), see `THIRD-PARTY-NOTICES.md`.
