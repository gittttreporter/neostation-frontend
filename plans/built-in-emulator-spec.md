# NeoStation built-in emulator: spec sheet

For an AI (or person) continuing this work with no other context. It covers what
the code does today, where it lives, how the app must look, and what is left.
Read `AGENTS.md` and `ARCHITECTURE.md` too; their rules win over this file.

## 1. What this is

NeoStation is a landscape, gamepad-driven Flutter frontend for Windows, Linux,
macOS and Android (GPL-3.0). This branch (`feature/built-in-libretro-emulator`)
adds an emulator **inside the Android app**, so RetroArch is not needed:

- 153 libretro cores over 108 systems, as 383 entries in `assets/systems/*.json`.
- No RetroArch entry is left on Android. Standalone apps (AetherSX2, Dolphin...) stay.
- Windows, Linux and macOS still use RetroArch: the built-in emulator is Android only.
- Save states, fast forward, rewind, zip/7z, CHD, RetroAchievements (using the
  app's own login), NeoSync cloud saves, touch controls and up to 4 gamepads.

## 2. Map of the code

| Part | Where |
|---|---|
| Player screen | `android/app/src/main/kotlin/com/neogamelab/neostation/builtin/BuiltInEmulatorActivity.kt` (own process, `:player`) |
| Per-system behaviour and core options | `builtin/SystemProfile.kt` |
| Core and data-file downloads | `builtin/BuiltInCores.kt` |
| Opening games and archives | `builtin/RomFiles.kt` |
| BIOS folder and missing-file check | `builtin/BiosFolder.kt` |
| On-screen buttons | `builtin/TouchControls.kt` |
| In-game menu and its theme | `builtin/NeoDialog.kt`, `lib/services/built_in_theme.dart` |
| Achievements | `builtin/AchievementsController.kt`, C++ `achievements.*`, `discreader.cpp` |
| Engine (fork of LibretroDroid) | `android/libretrodroid/`, C++ in `src/main/cpp/` |
| Starting a game | `lib/services/launcher_service.dart`, `lib/services/game/game_launch_service.dart` |
| Old RetroArch choices mapped to built-in cores | `LauncherService.builtInReplacement` |
| Save folders for NeoSync | `lib/services/built_in_save_folders.dart` |
| System files loaded into SQLite | `lib/data/datasources/sqlite_service.dart` (`_syncEmulators`) |
| Native strings, 12 languages | `android/app/src/main/res/values*/strings.xml` (`builtin_*`) |
| Tests | `test/built_in_systems_test.dart`, `test/built_in_replacement_test.dart` |

### How a game starts

1. Flutter picks the emulator entry and sends its `launch_arguments` as an intent.
2. The activity reads the extras, downloads the core (first use only), data files
   if the core needs them, and warns if a required BIOS is missing.
3. The game is opened, the save loaded, and the engine started.
4. Achievements start if `RA` is set and the player is logged in to the app.

### Intent extras

| Extra | Meaning |
|---|---|
| `ROM` | The game: `{file.path}` with `LOAD "direct"`, else `{file.localuri}` |
| `LOAD` | `direct` opens the real file in place, so cue/bin, m3u and arcade parent sets work. Without it the game is copied to the cache first |
| `CORE` | libretro core name, without `_libretro_android.so` |
| `SYSTEM` | System id; also the save folder name |
| `EXT` | File types to open, comma separated. List `zip`/`7z` only if the core reads them itself; otherwise they are unpacked |
| `BIOS` | Files to ask for, comma separated. The warning shows only if none is present |
| `RA` | RetroAchievements console id; leave out for no achievements |

### Adding a core: JSON only

Add an entry to the system's file and bump `latest_version` in
`assets/manifest.json`, or existing installs won't see it.

```json
{
  "name": "Built-in: Genesis Plus GX",
  "default_standalone": true,
  "unique_id": "scd.com.neogamelab.neostation",
  "description": "Plays inside NeoStation. ...",
  "is_retroachievements_compatible": true,
  "platforms": { "android": { "launch_arguments": "-n com.neogamelab.neostation/.builtin.BuiltInEmulatorActivity --es ROM \"{file.path}\" --es LOAD \"direct\" --es CORE \"genesis_plus_gx\" --es SYSTEM \"scd\" --es EXT \"chd,cue,iso\" --es RA \"9\" --activity-clear-task --activity-clear-top" } }
}
```

- The system's default core uses the id `<system>.com.neogamelab.neostation`;
  others add `.<core>`. Ids must stay stable: saved choices refer to them.
- Exactly one Android entry per system has `default_standalone`.
- `is_retroachievements_compatible` must match whether `RA` is set.
- Only add Kotlin when a core needs options or controls of its own: `SystemProfile.kt`.

### Downloads

- Cores from Lemuroid's set are pinned by SHA-256 (`pinned`). All others are
  libretro's latest nightly (`latest`, `buildbot.libretro.com`) with **no checksum**.
- Data packs (`ASSET_PACKS`) go into the BIOS folder once and never overwrite a
  file: blueMSX, Dolphin, MAME 2003, MAME 2003-Plus, ScummVM (about 80 MB), LRPS2.
- No BIOS or game is ever shipped or downloaded. Keep it that way.

### Folders on the device

- BIOS: `/storage/emulated/0/NeoStation/bios` (private folder if storage access is missing).
- Saves: `Android/data/com.neogamelab.neostation/files/builtin/saves/<system>`.
- PSP data and downloaded cores are private to the app.

### Engine rules learned the hard way

- Order: `retro_set_environment`, `retro_init`, then the video/audio/input
  callbacks. Mesen crashes if the callbacks are set before `retro_init`.
- Some cores send audio one sample at a time (Frodo, Meteor, SameDuck, Holani);
  samples are collected and written after each frame.
- Only OpenGL ES is accepted in `SET_HW_RENDER`. Vulkan and desktop GL are refused
  so that the core falls back. Accepting them crashes.
- Everything touching the core runs on the GL thread. Use `LibretroDroidSession`.
- `sendTouchEvent` takes -1 to 1 on both axes, y down. Outside the picture = released.
- Rewind keeps at most 64 MB, and only states up to 8 MB. Large systems turn it off.

### Controls

- L2 rewinds and R2 fast forwards, unless the system uses those buttons
  (`OWN_TRIGGERS`, `HEAVY`); then they go to the game and the menu still has fast forward.
- The left stick is analog on `STICKS` systems, and moves the d-pad elsewhere.
- DS and 3DS take touches anywhere off the buttons, with screens side by side.

## 3. Design language

The goal: native screens must look like the Flutter ones. Copy the **Options
panel** (`lib/screens/systems_screen/my_systems_section/widgets/system_options_dialog.dart`
and the game options panel); `NeoDialog.kt` is its native twin.

### Principles

- Landscape and couch first: readable from a distance, and used entirely with a pad.
- Calm, flat surfaces. Colour marks focus and state, not decoration.
- Never hardcode a colour or radius. There are over 20 themes plus custom ones.
- Every action is reachable by d-pad; **A** selects, **B** always goes back.

### Foundations

| Token | Value |
|---|---|
| Sizing | `flutter_screenutil`, 640 x 480 design size; write `12.r`, never raw pixels |
| Font | Anta (`lib/themes/anta_text_theme.dart`) |
| Icons | `Symbols.*_rounded` |
| Corners | `CornerRadii.of(context)`: external 14 (panels), internal 10 (rows). The user can change them |
| Transparency | `color.withValues(alpha: x)`, never `withOpacity` |
| Glass | `NeoGlass` for floating chrome such as headers and footers |

Default dark theme: background `#111216`, surface `#24252D`, text and primary
`#F1EDE4`, accent (tertiary) `#FF5A4A`, outline `#2E3039`, success `#33C27A`,
warning `#F5B83D`, info `#6E90FF`. Use the theme roles, not these values.

### Side panel (menus and options)

- Docked left, 34% of the screen width, at most 82% of its height, 16 from the edge.
- `surface` fill; 1 px `outline` border at 50%; shadow at 50%, blur 24.
- Behind it: black at 35%. Enters in 220 ms, sliding from the left and fading, `easeOutCubic`.
- Header: title 13, weight 800, centred; close icon 16 at 60%. Dividers: outline at 25%.
- Section label: 9, weight 700, uppercase, letter spacing 1, `onSurface` at 40%.
- Row: padding 10 x 7, icon 17, label 11 to 12 weight 500, chevron 16 at 35%.
- Focused row, game options and in-game menu: `primary` fill at 14%, border at 45%.
- Focused row, system options: filled `onSurface` with `surface` text.
- Footer: button glyphs (`assets/images/gamepad/`, 15, tinted `onSurface` at 60%)
  with 9 weight 600 labels: A Select, D-pad Navigate, B Close.

### Behaviour

- Full-screen Flutter routes register a `GamepadNavigationManager` layer, and remove it on dispose.
- Navigation, confirm and back play sounds through `SfxService`.
- Short results use a toast or notification; a dialog only when a choice is needed.
- Text is short, plain and in sentence case. Say what happened and what to do next.

### Text and languages

- Flutter: key in `lib/l10n/app_locale.dart`, then all 12 `app_locale_<lang>.dart` files.
- Native: all 12 `res/values*/strings.xml` files.

## 4. Build and check

```bash
flutter pub get
dart format .
flutter analyze        # must be clean
flutter test
flutter build apk --release --target-platform android-arm64
```

- NDK 28.2.13676358 and CMake are needed. CMake downloads oboe, libretro-common,
  rcheevos and libchdr, pinned by hash.
- Nine tests fail when run as root in a container, because root ignores file
  permissions or the container lacks a display. They are not caused by this work:
  `credential_file_store`, `neosync_remote_newer`, `replace_artwork_file`,
  `romm_keep_local_before_download` (2), `tv_directory_picker_keys`, `user_data_folder_probe` (3).
- Without `android/key.properties` the APK is debug-signed.

## 5. Rules

- Push to the fork only, never to the upstream `misobadev` repository.
- Don't open pull requests or add DCO sign-offs unless the owner asks.
- Keep personal details, keys and tokens out of code, commits and logs.
- Prefer JSON over Kotlin; keep `EmulatorLauncher.kt` free of per-emulator code.
- RetroAchievements uses the app's login. Don't add a second one.
- fixGB was removed on purpose (black screen on devices). Don't bring it back.
- Say what was tested and how. Compiling is not the same as working on a phone.

## 6. What was tested

- Real Android x86_64 builds of the cores were run under a small test program, not
  in the app: start, load a dummy file, draw, play audio, save a state.
- The arm64 builds were checked for missing functions, not run.
- **Not tested:** GPU cores' drawing, real games and BIOS files, touch layouts, and
  the new systems on a phone. Start there.

## 7. Known gaps

Cores that could not be added:

| Core | Why |
|---|---|
| azahar, citra_canary, duckstation, goosestation | libretro has no Android build |
| citra2018 | Needs desktop OpenGL 3.3, which phones don't have |

Likely trouble:

- `play` (PS2) crashed on start in the test program; the cause is unknown.
  AetherSX2 stays the PS2 default.
- `pcee2` (PS2) needs Vulkan for speed; it is set to its slow software renderer.
- Citra, Dolphin, MAME (mamemess) and `pcee2` have no 32-bit ARM build.

- The defaults for Saturn (`yabasanshiro`) and MAME (`mame2003_plus`) start without
  a BIOS or run on weaker phones, but have no `RA`. For achievements pick
  `mednafen_saturn`, or `fbneo` in the arcade systems.

To do, most useful first:

1. Test one game per system on a phone and fix what fails.
2. On-screen and physical keyboard, and mouse, for the computer systems. Most of
   them can't be used fully without one.
3. Disc swap in the menu (`getAvailableDisks` and `changeDisk` already exist).
4. A screen for core options (`updateVariables` exists; nothing shows them).
5. A BIOS screen: what each system needs and what is present.
6. Pinned checksums for the nightly cores.
7. Achievements for CHD discs whose data is not on track 1: PC Engine CD,
   Dreamcast, PC-FX, Jaguar CD. They are skipped today.
8. PS1 analog controller type, and Vulkan support.

**Decision for the owner:** app and system updates still come from upstream
(`update_service.dart`, `systems_update_service.dart`). If upstream's systems
version passes this fork's, its files replace these and the built-in entries go.

## 8. Every built-in entry

`LOAD`: direct = opened in place, copy = copied first
(PSP games are always opened in place). `RA`: achievements console
id. In the BIOS column one file is often enough: regions and models differ.

| System | Core | LOAD | RA | BIOS files | Test program result |
|---|---|---|---|---|---|
| 2600 | stella **(default)** | copy | 25 | – | starts |
| 2600 | stella2014 | copy | 25 | – | starts |
| 2600 | stella2023 | copy | 25 | – | starts |
| 32x | picodrive **(default)** | copy | 10 | – | starts |
| 32x | blastem | copy | 10 | – | x86 build fails on start; arm64 not run |
| 3do | opera **(default)** | direct | 43 | panafz10.bin, panafz1.bin, goldstar.bin | drew frames with a dummy file |
| 3ds | citra **(default)** | direct | – | – | starts; GPU drawing not tested |
| 5200 | a5200 **(default)** | direct | – | – | drew frames with a dummy file |
| 5200 | atari800 | direct | – | – | starts |
| 7800 | prosystem **(default)** | copy | 51 | – | starts |
| a2 | applewin **(default)** | direct | – | – | starts |
| a2 | mamemess | direct | – | – | not run (no x86_64 build) |
| a2001 | mamemess **(default)** | direct | – | – | not run (no x86_64 build) |
| amiga | puae **(default)** | direct | – | – | drew frames with a dummy file |
| amiga | puae2021 | direct | – | – | drew frames with a dummy file |
| arc | fbneo **(default)** | direct | 27 | – | drew frames with a dummy file |
| arc | fbalpha2012 | direct | – | – | starts |
| arc | mamearcade | direct | – | – | starts |
| arc | mame2003 | direct | – | – | starts |
| arc | mame2003_midway | direct | – | – | starts |
| arc | mame2003_plus | direct | – | – | starts |
| arc | mame2000 | direct | – | – | starts |
| arc | mame2010 | direct | – | – | starts |
| arc | mame2015 | direct | – | – | starts |
| arc | mame2016 | direct | – | – | starts |
| arc | daphne | direct | – | – | starts |
| arc | dice | direct | – | – | starts |
| arc | fbalpha | direct | – | – | starts |
| arc | hbmame | direct | – | – | starts |
| ard | ardens **(default)** | copy | 71 | – | starts |
| ard | arduous | copy | 71 | – | starts |
| ast | hatari **(default)** | direct | – | tos.img | drew frames with a dummy file |
| ast | hatarib | direct | – | – | drew frames with a dummy file |
| atari800 | atari800 **(default)** | direct | – | – | starts |
| aw | flycast **(default)** | direct | 27 | – | starts; GPU drawing not tested |
| bbcmicro | b2 **(default)** | direct | – | – | drew frames with a dummy file |
| c64 | vice_x64 **(default)** | direct | – | – | drew frames with a dummy file |
| c64 | vice_x64sc | direct | – | – | drew frames with a dummy file |
| c64 | frodo | direct | – | – | drew frames with a dummy file |
| c64 | vice_xscpu64 | direct | – | – | drew frames with a dummy file |
| cdi | same_cdi **(default)** | direct | – | same_cdi/bios/cdimono1.zip | starts |
| chf | freechaf **(default)** | direct | 57 | sl31253.bin, sl31254.bin, sl90025.bin | drew frames with a dummy file |
| cpc | cap32 **(default)** | direct | 37 | – | drew frames with a dummy file |
| cpc | crocods | direct | – | – | drew frames with a dummy file |
| cpc | ep128emu_core | direct | – | – | starts |
| cps1 | fbneo **(default)** | direct | 27 | – | drew frames with a dummy file |
| cps1 | fbalpha2012 | direct | – | – | starts |
| cps1 | fbalpha2012_cps1 | direct | – | – | starts |
| cps1 | fbalpha | direct | – | – | starts |
| cps2 | fbneo **(default)** | direct | 27 | – | drew frames with a dummy file |
| cps2 | fbalpha2012 | direct | – | – | starts |
| cps2 | fbalpha2012_cps2 | direct | – | – | starts |
| cps2 | fbalpha | direct | – | – | starts |
| cps3 | fbneo **(default)** | direct | 27 | – | drew frames with a dummy file |
| cps3 | fbalpha2012 | direct | – | – | starts |
| cps3 | fbalpha2012_cps3 | direct | – | – | starts |
| cps3 | fbalpha | direct | – | – | starts |
| cv | bluemsx **(default)** | direct | 44 | – | drew frames with a dummy file |
| cv | gearcoleco | direct | – | colecovision.rom | starts |
| cv | fbneo | direct | – | – | drew frames with a dummy file |
| cv | jollycv | direct | – | coleco.rom | starts |
| dc | flycast **(default)** | direct | 40 | – | starts; GPU drawing not tested |
| dos | dosbox_pure **(default)** | direct | – | – | starts; GPU drawing not tested |
| dos | dosbox_svn | direct | – | – | drew frames with a dummy file |
| dos | dosbox_core | direct | – | – | drew frames with a dummy file |
| dos | dosbox | direct | – | – | drew frames with a dummy file |
| dos | virtualxt | direct | – | – | drew frames with a dummy file |
| ds | melonds **(default)** | direct | 18 | – | starts; GPU drawing not tested |
| ds | melondsds | direct | 18 | – | starts; GPU drawing not tested |
| ds | desmume | direct | 18 | – | starts; GPU drawing not tested |
| ds | desmume2015 | direct | – | – | starts |
| duck | sameduck **(default)** | copy | 69 | – | starts |
| fbneo | fbneo **(default)** | direct | 27 | – | drew frames with a dummy file |
| fbneo | fbalpha2012 | direct | – | – | starts |
| fbneo | fbalpha | direct | – | – | starts |
| fc | fceumm **(default)** | copy | 7 | – | starts |
| fc | nestopia | copy | 7 | – | drew frames with a dummy file |
| fc | mesen | copy | 7 | – | starts |
| fc | quicknes | copy | 7 | – | drew frames with a dummy file |
| fc | fixnes | copy | 7 | – | starts |
| fds | fceumm **(default)** | direct | 81 | disksys.rom | starts |
| fds | nestopia | direct | – | disksys.rom | drew frames with a dummy file |
| fds | mesen | direct | 81 | disksys.rom | starts |
| fds | fixnes | direct | – | disksys.rom | starts |
| gb-hacks | gambatte **(default)** | copy | 4 | – | drew frames with a dummy file |
| gb-hacks | gearboy | copy | 4 | – | drew frames with a dummy file |
| gb-hacks | sameboy | copy | 4 | – | drew frames with a dummy file |
| gb-hacks | tgbdual | copy | 4 | – | starts |
| gb-hacks | DoubleCherryGB | copy | 4 | – | starts |
| gb-hacks | mesen-s | copy | 4 | – | starts |
| gb-hacks | vbam | copy | 4 | – | starts |
| gb-hacks | mgba | copy | 4 | – | starts |
| gb-hacks | bsnes-jg | copy | 4 | – | starts |
| gb | gambatte **(default)** | copy | 4 | – | drew frames with a dummy file |
| gb | mgba | copy | 4 | – | starts |
| gb | sameboy | copy | 4 | – | drew frames with a dummy file |
| gb | gearboy | copy | 4 | – | drew frames with a dummy file |
| gb | tgbdual | copy | 4 | – | starts |
| gb | DoubleCherryGB | copy | 4 | – | starts |
| gb | mesen-s | copy | 4 | – | starts |
| gb | vbam | copy | 4 | – | starts |
| gb | bsnes | copy | 4 | – | starts |
| gb | bsnes-jg | copy | 4 | – | starts |
| gba-hacks | mgba **(default)** | copy | 5 | – | starts |
| gba-hacks | vba_next | copy | 5 | – | drew frames with a dummy file |
| gba-hacks | vbam | copy | 5 | – | starts |
| gba-hacks | meteor | copy | 5 | – | starts |
| gba-hacks | gpsp | copy | 5 | – | starts |
| gba | mgba **(default)** | copy | 5 | – | starts |
| gba | vba_next | copy | 5 | – | drew frames with a dummy file |
| gba | vbam | copy | 5 | – | starts |
| gba | meteor | copy | 5 | – | starts |
| gba | gpsp | copy | 5 | – | starts |
| gbc-hacks | gambatte **(default)** | copy | 6 | – | drew frames with a dummy file |
| gbc-hacks | gearboy | copy | 6 | – | drew frames with a dummy file |
| gbc-hacks | sameboy | copy | 6 | – | drew frames with a dummy file |
| gbc-hacks | tgbdual | copy | 6 | – | starts |
| gbc-hacks | DoubleCherryGB | copy | 6 | – | starts |
| gbc-hacks | mesen-s | copy | 6 | – | starts |
| gbc-hacks | vbam | copy | 6 | – | starts |
| gbc-hacks | mgba | copy | 6 | – | starts |
| gbc | gambatte **(default)** | copy | 6 | – | drew frames with a dummy file |
| gbc | mgba | copy | 6 | – | starts |
| gbc | sameboy | copy | 6 | – | drew frames with a dummy file |
| gbc | gearboy | copy | 6 | – | drew frames with a dummy file |
| gbc | tgbdual | copy | 6 | – | starts |
| gbc | DoubleCherryGB | copy | 6 | – | starts |
| gbc | mesen-s | copy | 6 | – | starts |
| gbc | vbam | copy | 6 | – | starts |
| gbc | bsnes | copy | 6 | – | starts |
| gc | dolphin **(default)** | direct | – | – | starts; GPU drawing not tested |
| gen-hacks | genesis_plus_gx **(default)** | copy | 1 | – | starts |
| gen-hacks | genesis_plus_gx_wide | copy | 1 | – | starts |
| gen-hacks | picodrive | copy | 1 | – | starts |
| gen-hacks | blastem | copy | 1 | – | x86 build fails on start; arm64 not run |
| gen-hacks | clownmdemu | copy | 1 | – | starts |
| genesis | genesis_plus_gx **(default)** | copy | 1 | – | starts |
| genesis | picodrive | copy | 1 | – | starts |
| genesis | genesis_plus_gx_wide | copy | 1 | – | starts |
| genesis | blastem | copy | 1 | – | x86 build fails on start; arm64 not run |
| genesis | clownmdemu | copy | 1 | – | starts |
| gg-hacks | genesis_plus_gx **(default)** | copy | 15 | – | starts |
| gg-hacks | genesis_plus_gx_wide | copy | 15 | – | starts |
| gg-hacks | smsplus | copy | 15 | – | starts |
| gg-hacks | picodrive | copy | 15 | – | starts |
| gg-hacks | gearsystem | copy | 15 | – | starts |
| gg-hacks | blastem | copy | 15 | – | x86 build fails on start; arm64 not run |
| gg | genesis_plus_gx **(default)** | copy | 15 | – | starts |
| gg | genesis_plus_gx_wide | copy | 15 | – | starts |
| gg | smsplus | copy | 15 | – | starts |
| gg | picodrive | copy | 15 | – | starts |
| gg | gearsystem | copy | 15 | – | starts |
| gg | blastem | copy | 15 | – | x86 build fails on start; arm64 not run |
| gw | gw **(default)** | copy | 60 | – | starts |
| intv | freeintv **(default)** | direct | 45 | exec.bin, grom.bin | drew frames with a dummy file |
| jag | virtualjaguar **(default)** | direct | 17 | – | starts |
| jagcd | virtualjaguar **(default)** | direct | 77 | – | starts |
| lynx | handy **(default)** | direct | 13 | – | starts |
| lynx | mednafen_lynx | direct | 13 | lynxboot.img | starts |
| lynx | holani | direct | – | – | starts |
| lynx | gearlynx | direct | – | lynxboot.img | drew frames with a dummy file |
| mame | mame2003_plus **(default)** | direct | – | – | starts |
| mame | mame2003 | direct | – | – | starts |
| mame | mame2003_midway | direct | – | – | starts |
| mame | mamearcade | direct | – | – | starts |
| mame | mame2000 | direct | – | – | starts |
| mame | mame2010 | direct | – | – | starts |
| mame | mame2015 | direct | – | – | starts |
| mame | mame2016 | direct | – | – | starts |
| mame | daphne | direct | – | – | starts |
| mame | dice | direct | – | – | starts |
| mame | hbmame | direct | – | – | starts |
| mark3 | genesis_plus_gx **(default)** | copy | 11 | – | starts |
| mark3 | genesis_plus_gx_wide | copy | 11 | – | starts |
| mark3 | smsplus | copy | 11 | – | starts |
| mark3 | picodrive | copy | 11 | – | starts |
| mark3 | gearsystem | copy | 11 | – | starts |
| mark3 | blastem | copy | 11 | – | x86 build fails on start; arm64 not run |
| mcd | genesis_plus_gx **(default)** | direct | 9 | bios_CD_U.bin, bios_CD_E.bin, bios_CD_J.bin | starts |
| mcd | genesis_plus_gx_wide | direct | – | bios_CD_U.bin, bios_CD_E.bin, bios_CD_J.bin | starts |
| mcd | picodrive | direct | 9 | bios_CD_U.bin, bios_CD_E.bin, bios_CD_J.bin | starts |
| mcd | blastem | direct | – | – | x86 build fails on start; arm64 not run |
| mcd | clownmdemu | direct | – | – | starts |
| md-hacks | genesis_plus_gx **(default)** | copy | 1 | – | starts |
| md-hacks | genesis_plus_gx_wide | copy | 1 | – | starts |
| md-hacks | picodrive | copy | 1 | – | starts |
| md-hacks | blastem | copy | 1 | – | x86 build fails on start; arm64 not run |
| md-hacks | clownmdemu | copy | 1 | – | starts |
| md | genesis_plus_gx **(default)** | copy | 1 | – | starts |
| md | picodrive | copy | 1 | – | starts |
| md | genesis_plus_gx_wide | copy | 1 | – | starts |
| md | blastem | copy | 1 | – | x86 build fails on start; arm64 not run |
| md | clownmdemu | copy | 1 | – | starts |
| mini | pokemini **(default)** | copy | 24 | – | drew frames with a dummy file |
| mo2 | o2em **(default)** | direct | 23 | o2rom.bin, c52.bin, g7400.bin, jopac.bin | starts |
| model2 | mamearcade **(default)** | direct | – | – | starts |
| model2 | fbneo | direct | – | – | drew frames with a dummy file |
| model3 | supermodel **(default)** | direct | – | – | starts; GPU drawing not tested |
| msx | bluemsx **(default)** | direct | 29 | – | drew frames with a dummy file |
| msx | fmsx | direct | – | MSX.ROM, MSX2.ROM, MSX2EXT.ROM, MSX2P.ROM, MSX2PEXT.ROM | starts |
| msx | fbneo | direct | – | – | drew frames with a dummy file |
| n64 | mupen64plus_next_gles3 **(default)** | direct | 2 | – | starts; GPU drawing not tested |
| n64 | mupen64plus_next_gles2 | direct | 2 | – | starts; GPU drawing not tested |
| n64 | parallel_n64 | direct | 2 | – | starts; GPU drawing not tested |
| naomi | flycast **(default)** | direct | 27 | – | starts; GPU drawing not tested |
| naomi2 | flycast **(default)** | direct | 27 | – | starts; GPU drawing not tested |
| naomigd | flycast **(default)** | direct | 27 | – | starts; GPU drawing not tested |
| neogeo | fbneo **(default)** | direct | 27 | – | drew frames with a dummy file |
| neogeo | fbalpha2012 | direct | – | – | starts |
| neogeo | fbalpha2012_neogeo | direct | – | – | starts |
| neogeo | geolith | direct | – | aes.zip, neogeo.zip, neocd.zip, neocdz.zip | starts |
| neogeo | fbalpha | direct | – | – | starts |
| nes-hacks | fceumm **(default)** | copy | 7 | – | starts |
| nes-hacks | nestopia | copy | 7 | – | drew frames with a dummy file |
| nes-hacks | mesen | copy | 7 | – | starts |
| nes-hacks | quicknes | copy | 7 | – | drew frames with a dummy file |
| nes-hacks | fixnes | copy | 7 | – | starts |
| nes | fceumm **(default)** | copy | 7 | – | starts |
| nes | nestopia | copy | 7 | – | drew frames with a dummy file |
| nes | mesen | copy | 7 | – | starts |
| nes | quicknes | copy | 7 | – | drew frames with a dummy file |
| nes | fixnes | copy | 7 | – | starts |
| ngcd | neocd **(default)** | direct | 56 | neocd/neocd.bin, neocd/uni-bioscd.rom, neocd/front-sp1.bin, neocd/top-sp1.bin, neocd.bin | starts |
| ngcd | fbneo | direct | – | – | drew frames with a dummy file |
| ngcd | geolith | direct | – | aes.zip, neogeo.zip, neocd.zip, neocdz.zip | starts |
| ngp | mednafen_ngp **(default)** | copy | 14 | – | starts |
| ngp | race | copy | 14 | – | starts |
| ngpc | mednafen_ngp **(default)** | copy | 14 | – | starts |
| ngpc | race | copy | 14 | – | starts |
| palm | mu **(default)** | direct | – | palmos41-en-m515.rom | starts |
| pc88 | quasi88 **(default)** | direct | 47 | quasi88/n88.rom, quasi88/n88_0.rom | drew frames with a dummy file |
| pc98 | np2kai **(default)** | direct | – | – | drew frames with a dummy file |
| pc98 | nekop2 | direct | – | – | drew frames with a dummy file |
| pccd | mednafen_pce_fast **(default)** | direct | 76 | syscard3.pce | starts |
| pccd | mednafen_supergrafx | direct | 76 | syscard3.pce | starts |
| pccd | mednafen_pce | direct | – | syscard3.pce | starts |
| pccd | geargrafx | direct | – | syscard3.pce | starts |
| pce | mednafen_supergrafx **(default)** | copy | 8 | – | starts |
| pce | mednafen_pce_fast | copy | 8 | – | starts |
| pce | mednafen_pce | copy | 8 | – | starts |
| pce | geargrafx | copy | 8 | – | starts |
| pcfx | mednafen_pcfx **(default)** | direct | – | pcfx.rom | starts |
| pet | vice_xpet **(default)** | direct | – | – | drew frames with a dummy file |
| pico | picodrive **(default)** | direct | – | – | starts |
| pico | blastem | direct | – | – | x86 build fails on start; arm64 not run |
| pico8 | retro8 **(default)** | copy | – | – | starts |
| plus4 | vice_xplus4 **(default)** | direct | – | – | drew frames with a dummy file |
| ps1 | pcsx_rearmed **(default)** | direct | 12 | – | starts |
| ps1 | mednafen_psx_hw | direct | 12 | scph5500.bin, scph5501.bin, scph5502.bin | starts; GPU drawing not tested |
| ps1 | mednafen_psx | direct | 12 | scph5500.bin, scph5501.bin, scph5502.bin | drew frames with a dummy file |
| ps1 | swanstation | direct | 12 | – | starts; GPU drawing not tested |
| ps2 | play | direct | – | – | crashed on start in the test harness |
| ps2 | pcee2 | direct | – | pcsx2/bios | starts; out of memory on load in the sandbox |
| psp | ppsspp **(default)** | copy | 41 | – | starts; GPU drawing not tested |
| pspminis | ppsspp **(default)** | copy | 41 | – | starts; GPU drawing not tested |
| rpgmaker | easyrpg **(default)** | direct | – | – | starts |
| sat | yabasanshiro **(default)** | direct | – | – | starts; GPU drawing not tested |
| sat | mednafen_saturn | direct | 39 | sega_101.bin, mpr-17933.bin | starts |
| sat | yabause | direct | – | – | starts |
| satellaview | snes9x **(default)** | direct | – | BS-X.bin | starts |
| satellaview | mednafen_supafaust | direct | – | – | starts |
| satellaview | mednafen_snes | direct | – | – | starts |
| satellaview | snes9x2002 | direct | – | – | starts |
| satellaview | snes9x2005_plus | direct | – | – | starts |
| satellaview | snes9x2005 | direct | – | – | starts |
| satellaview | snes9x2010 | direct | – | – | starts |
| satellaview | bsnes | direct | – | – | starts |
| satellaview | mesen-s | direct | – | – | starts |
| satellaview | bsnes-jg | direct | – | – | starts |
| scd | genesis_plus_gx **(default)** | direct | 9 | bios_CD_U.bin, bios_CD_E.bin, bios_CD_J.bin | starts |
| scd | genesis_plus_gx_wide | direct | – | bios_CD_U.bin, bios_CD_E.bin, bios_CD_J.bin | starts |
| scd | picodrive | direct | 9 | bios_CD_U.bin, bios_CD_E.bin, bios_CD_J.bin | starts |
| scd | blastem | direct | – | – | x86 build fails on start; arm64 not run |
| scd | clownmdemu | direct | – | – | starts |
| scummvm | scummvm **(default)** | direct | – | – | starts |
| sfc-hacks | snes9x **(default)** | copy | 3 | – | starts |
| sfc-hacks | mednafen_supafaust | copy | 3 | – | starts |
| sfc-hacks | mednafen_snes | copy | 3 | – | starts |
| sfc-hacks | snes9x2002 | copy | 3 | – | starts |
| sfc-hacks | snes9x2005_plus | copy | 3 | – | starts |
| sfc-hacks | snes9x2005 | copy | 3 | – | starts |
| sfc-hacks | snes9x2010 | copy | 3 | – | starts |
| sfc-hacks | bsnes2014_accuracy | copy | 3 | – | starts |
| sfc-hacks | bsnes2014_balanced | copy | 3 | – | starts |
| sfc-hacks | bsnes2014_performance | copy | 3 | – | starts |
| sfc-hacks | bsnes_cplusplus98 | copy | 3 | – | starts |
| sfc-hacks | bsnes | copy | 3 | – | starts |
| sfc-hacks | bsnes_hd_beta | copy | 3 | – | starts |
| sfc-hacks | bsnes_mercury_accuracy | copy | 3 | – | starts |
| sfc-hacks | bsnes_mercury_balanced | copy | 3 | – | starts |
| sfc-hacks | bsnes_mercury_performance | copy | 3 | – | starts |
| sfc-hacks | mesen-s | copy | 3 | – | starts |
| sfc-hacks | bsnes-jg | copy | 3 | – | starts |
| sfc | snes9x **(default)** | copy | 3 | – | starts |
| sfc | mednafen_supafaust | copy | 3 | – | starts |
| sfc | mednafen_snes | copy | 3 | – | starts |
| sfc | snes9x2002 | copy | 3 | – | starts |
| sfc | snes9x2005_plus | copy | 3 | – | starts |
| sfc | snes9x2005 | copy | 3 | – | starts |
| sfc | snes9x2010 | copy | 3 | – | starts |
| sfc | bsnes2014_accuracy | copy | 3 | – | starts |
| sfc | bsnes2014_balanced | copy | 3 | – | starts |
| sfc | bsnes2014_performance | copy | 3 | – | starts |
| sfc | bsnes_cplusplus98 | copy | 3 | – | starts |
| sfc | bsnes | copy | 3 | – | starts |
| sfc | bsnes_hd_beta | copy | 3 | – | starts |
| sfc | bsnes_mercury_accuracy | copy | 3 | – | starts |
| sfc | bsnes_mercury_balanced | copy | 3 | – | starts |
| sfc | bsnes_mercury_performance | copy | 3 | – | starts |
| sfc | mesen-s | copy | 3 | – | starts |
| sfc | bsnes-jg | copy | 3 | – | starts |
| sg1k | genesis_plus_gx **(default)** | copy | 33 | – | starts |
| sg1k | genesis_plus_gx_wide | copy | 33 | – | starts |
| sg1k | gearsystem | copy | 33 | – | starts |
| sg1k | bluemsx | copy | 33 | – | drew frames with a dummy file |
| sg1k | blastem | copy | 33 | – | x86 build fails on start; arm64 not run |
| sharpx68000 | px68k **(default)** | direct | – | keropi/iplrom.dat, keropi/cgrom.dat | starts |
| sms | genesis_plus_gx **(default)** | copy | 11 | – | starts |
| sms | genesis_plus_gx_wide | copy | 11 | – | starts |
| sms | smsplus | copy | 11 | – | starts |
| sms | picodrive | copy | 11 | – | starts |
| sms | gearsystem | copy | 11 | – | starts |
| sms | blastem | copy | 11 | – | x86 build fails on start; arm64 not run |
| snes-hacks | snes9x **(default)** | copy | 3 | – | starts |
| snes-hacks | mednafen_supafaust | copy | 3 | – | starts |
| snes-hacks | mednafen_snes | copy | 3 | – | starts |
| snes-hacks | snes9x2002 | copy | 3 | – | starts |
| snes-hacks | snes9x2005_plus | copy | 3 | – | starts |
| snes-hacks | snes9x2005 | copy | 3 | – | starts |
| snes-hacks | snes9x2010 | copy | 3 | – | starts |
| snes-hacks | bsnes2014_accuracy | copy | 3 | – | starts |
| snes-hacks | bsnes2014_balanced | copy | 3 | – | starts |
| snes-hacks | bsnes2014_performance | copy | 3 | – | starts |
| snes-hacks | bsnes_cplusplus98 | copy | 3 | – | starts |
| snes-hacks | bsnes | copy | 3 | – | starts |
| snes-hacks | bsnes_hd_beta | copy | 3 | – | starts |
| snes-hacks | bsnes_mercury_accuracy | copy | 3 | – | starts |
| snes-hacks | bsnes_mercury_balanced | copy | 3 | – | starts |
| snes-hacks | bsnes_mercury_performance | copy | 3 | – | starts |
| snes-hacks | mesen-s | copy | 3 | – | starts |
| snes-hacks | bsnes-jg | copy | 3 | – | starts |
| snes | snes9x **(default)** | copy | 3 | – | starts |
| snes | snes9x2010 | copy | 3 | – | starts |
| snes | mesen-s | copy | 3 | – | starts |
| snes | bsnes | copy | 3 | – | starts |
| snes | mednafen_supafaust | copy | 3 | – | starts |
| snes | mednafen_snes | copy | 3 | – | starts |
| snes | snes9x2002 | copy | 3 | – | starts |
| snes | snes9x2005_plus | copy | 3 | – | starts |
| snes | snes9x2005 | copy | 3 | – | starts |
| snes | bsnes2014_accuracy | copy | 3 | – | starts |
| snes | bsnes2014_balanced | copy | 3 | – | starts |
| snes | bsnes2014_performance | copy | 3 | – | starts |
| snes | bsnes_cplusplus98 | copy | 3 | – | starts |
| snes | bsnes_hd_beta | copy | 3 | – | starts |
| snes | bsnes_mercury_accuracy | copy | 3 | – | starts |
| snes | bsnes_mercury_balanced | copy | 3 | – | starts |
| snes | bsnes_mercury_performance | copy | 3 | – | starts |
| snes | bsnes-jg | copy | 3 | – | starts |
| tg16 | mednafen_supergrafx **(default)** | copy | 8 | – | starts |
| tg16 | mednafen_pce_fast | copy | 8 | – | starts |
| tg16 | mednafen_pce | copy | 8 | – | starts |
| tg16 | geargrafx | copy | 8 | – | starts |
| tgcd | mednafen_pce_fast **(default)** | direct | 76 | syscard3.pce | starts |
| tgcd | mednafen_supergrafx | direct | 76 | syscard3.pce | starts |
| tgcd | mednafen_pce | direct | – | syscard3.pce | starts |
| tgcd | geargrafx | direct | – | syscard3.pce | starts |
| tic80 | tic80 **(default)** | copy | 65 | – | starts |
| uze | uzem **(default)** | copy | 80 | – | starts |
| vb | mednafen_vb **(default)** | copy | 28 | – | starts |
| vc4k | mamemess **(default)** | direct | – | – | not run (no x86_64 build) |
| vect | vecx **(default)** | copy | 46 | – | starts |
| vic20 | vice_xvic **(default)** | direct | – | – | drew frames with a dummy file |
| wasm4 | wasm4 **(default)** | copy | 72 | – | starts |
| wii | dolphin **(default)** | direct | – | – | starts; GPU drawing not tested |
| ws | mednafen_wswan **(default)** | copy | 53 | – | starts |
| wsc | mednafen_wswan **(default)** | copy | 53 | – | starts |
| wsv | potator **(default)** | copy | 63 | – | starts |
| x1 | x1 **(default)** | direct | – | xmil/IPLROM.X1, xmil/IPLROM.X1T | drew frames with a dummy file |
| zx81 | 81 **(default)** | direct | – | – | drew frames with a dummy file |
| zxspectrum | fuse **(default)** | direct | – | – | drew frames with a dummy file |
| zxspectrum | fbneo | direct | – | – | drew frames with a dummy file |
| zxspectrum | ep128emu_core | direct | – | – | starts |
