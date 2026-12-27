# IDAC Companion

A companion app for SEGA's Initial D The Arcade (IDAC). One Compose Multiplatform 1.13.0 codebase builds an Android app and a Linux desktop app.

- **Rankings** browses SEGA's live time attack and event leaderboards.
- **Catalog** searches every course, route, car, maker, driver and soundtrack offline, in Japanese and English. A course page has SEGA's course map and photos, its live leaderboard and a weather and route switcher. A car page has SEGA's photos in every paint colour.
- **Garage** is a local logbook of your cars, best times and unlocks, with each time compared against the live leaderboard.

## Rankings

The Rankings screen reads the same public JSON files SEGA's own ranking page loads. The app sends plain `GET` requests with no login, cookie or token, and it identifies itself with a `User-Agent` of `IDACCompanion/1.0`.

| File under `https://initiald.sega.jp/inidac/json/ranking/v1/` | Used for |
|---|---|
| `const.json` | Courses, cars, car classes, areas, seasons and event lists |
| `timeTrial/ta_course-{course}_area-{area\|all}_car-{style\|all}.json` | Time attack boards |
| `timetrialEvent/{timetrial\|point}/ttevent_no-{event}.json` | Event boards: a lap time or a point score |

SEGA documents none of this. The paths follow the `datapathAux` function in the page's own `ranking/ranking.js`, and each shape was checked against the live files on 2026-12-20 (`data/fixtures/` holds trimmed copies with invented players).

- A board lists 1,000 records for all areas and all cars, and 100 for one area or one car. Players, shops and car names are in Japanese as SEGA publishes them.
- A style id is `(class index shl 16) or car id`, with class index 0 for DH, 1 for AR and 2 for HC. The tests check this against all 136 styles.
- SEGA answers HTTP 404 for a filter combination that has no file. The app shows that as "SEGA has no leaderboard for this combination".
- Weather and direction are part of SEGA's course names (`秋名（雪）／下り`). The app splits them so you pick a course, a weather and a route separately. The Car and Class filters take a car, a class, or both.
- Boards are kept in a memory LRU (96 files) and in `cache/` next to `garage.json`. A saved board younger than 5 minutes is the answer. An older one (up to 14 days) is shown at once while a newer copy loads behind it, with a thin progress bar instead of a blank screen. Once a board is on screen, the other weathers and routes of its course load quietly, so the next chip tap is instant. A 404 is remembered for 5 minutes. The reload button fetches again. `https://initiald.sega.jp/robots.txt` returned 404 on 2026-12-21. I did not find a terms page covering these files, so whether SEGA allows third-party use is unconfirmed.

The first view of a board needs a network connection. A board seen before opens from the saved copy and says so when the refresh fails. A board never seen and unreachable shows the error and a retry button instead of guessing.

## Catalog

`data/const.json` is a snapshot of SEGA's `const.json` (game version 39, captured 2026-12-20). `scripts/pack_catalog.py` combines it with `data/names.json` into `shared/src/commonMain/composeResources/files/catalog.bin`: 52 courses, 61 cars and 29 soundtrack entries.

`names.json` holds the English and romanized names. SEGA publishes none, so I wrote them by hand: 19 course locations, 8 directions, 35 characters, 62 areas and the maker names. The names follow common fan romanization and are not official. The English class names (Downhill, Around, Hill climb) are my reading of the `DH`, `AR` and `HC` codes in SEGA's data. They match how the courses are laid out but SEGA does not spell them out.

Search covers every text field a detail screen shows: the Japanese and romanized names, maker, drive, transmission, class, route, direction, weather, characters, paint colors, soundtrack credits and descriptions. The packer writes one pre-normalized haystack per entry from those fields, so a text match cannot be dropped for lack of a field. Course length, difficulty and section lengths appear on the detail screen but are not searchable.

Normalization is NFKC, lower case, katakana folded to hiragana, and whitespace collapsed. The Python packer and the Kotlin reader both apply it, and `data/normalize-golden.tsv` pins the two to the same output. A query matches an entry when every word is in its haystack, so word order does not matter. Facet filters for kind, class and maker narrow the scan, and title matches rank first. The catalog is a linear scan over 142 pre-normalized strings. I made no timing claim.

To refresh the catalog after SEGA adds content:

```
curl -s https://initiald.sega.jp/inidac/json/ranking/v1/const.json -o data/const.json
python3 scripts/pack_catalog.py
```

The packer stops on a course whose location, direction, weather, class or base style has no entry in `names.json`, or a car whose maker, drive system, transmission, base style, class or character has no entry. Course and car names, and soundtrack titles and credits, come straight from SEGA's files.

## Pictures

The pictures are SEGA's public files on `https://initiald.sega.jp`. The paths come from the page scripts that build them (`components.js`, `ranking.js`, `event.js`). The app downloads one on first use and keeps it in `cache/images/` for good. That is this app's choice to save downloads, and SEGA gives no promise that a path keeps its picture. A 404 shows the kind's icon in the slot and is not asked for again in the same session.

| Picture | Path under `https://initiald.sega.jp` | Count | Used in |
|---|---|---|---|
| Car photo, front, one per paint colour | `/inidac/images/car/{car}/front_{colour:02}.jpg` (600×450) | 353 | car rows, car page, Garage |
| Car photo, rear | `/inidac/images/car/{car}/rear_{colour:02}.jpg` | 353 | car page |
| Course map with checkpoints and sections | `/inidac/$site/images/course/{key}_0.jpg` (533×400) | 26 | course rows, course page |
| Course photos 1 to 3 | `/inidac/$site/images/course/{key}_{1..3}.jpg` (800×600) | 78 | course page gallery |
| Manga picture | `/inidac/images/manga/{key}.jpg` | 13 | course page gallery, where SEGA has one |
| Title banner of a player | `/inidac/ranking-images/title/{mytitleId}.png` (540×92) | one per title hash in a board | leaderboard rows |

A course's `key` is the lower course id of its route pair (down and up, left and right). The tests check this against `view_course` in `const.json`.

Other public pictures exist and are not used. The Customize guide (`/inidac/guide/customize/assets/image01.jpg` and following) shows arcade menu screenshots, not one picture per aero part, wheel, meter, aura, sticker or avatar item, so there is nothing to show per item. League icons (`/inidac/ranking-images/league/large/league_01..06.png`), the official event banners (`/inidac/event/assets/{event_img}.jpg`, the names in `/inidac/event/assets/event_list.json`) and the home page slider (`https://initiald-share.sega.jp/dac-sheet.json`, then `/inidac/images/slider/{BannerId}.jpg`, 0.9 MB each) are team, event and news art that no screen here needs. SEGA publishes no manufacturer logo, soundtrack jacket, driver portrait or per-item customization picture. Those exist only on the arcade cabinet.

## Display language

Settings (the gear in every header) picks the language of game text: English and Japanese side by side (default), English only, or Japanese only. It applies to course, location, weather and direction names (lists, chips, pickers, titles and the Garage), car makers, drive, transmission, driving style, class names, drivers, paint colours and course descriptions. The saved setting is `settings.json` next to `garage.json`.

SEGA publishes only some text in both languages. Where one half does not exist, one text shows in every mode:

- Car model names and soundtrack titles and credits are Latin in SEGA's data.
- Paint colours are Japanese only. English-only mode shows `Colour 3`.
- The English halves of everything else, including the 13 course descriptions, are my own words (`data/names.json`), not SEGA's. The Japanese halves are SEGA's strings, apart from the weather `晴れ`, the class names `ダウンヒル`, `アラウンド` and `ヒルクライム`, the maker names and the drive-system names, which I wrote.

## Navigation and zoom

The app keeps a browser-style history of the tab, the open catalog entry, the Rankings filters and the Garage section. Back and Forward are the chevrons in every header, `Alt+Left` and `Alt+Right`, the mouse's Back and Forward buttons, and Android's system Back. A new stop drops everything forward of the current one.

On desktop the interface zooms from 75% to 200% with `Ctrl +`, `Ctrl -`, `Ctrl 0`, `Ctrl` and the mouse wheel, or the Settings dialog. The zoom is saved. Android leaves scaling to the system.

## Garage

Times are entered by hand or scanned from a cabinet result photo, and cars and checklists are typed in by hand. Everything is stored in one file, `garage.json`:

- **Android:** the app's private files directory.
- **Linux:** `$XDG_DATA_HOME/idac-companion/garage.json`, or `~/.local/share/idac-companion/garage.json`. `--data-dir DIR` picks another folder.

On a window 840 dp wide or more the Garage puts the profile and four totals in a full-width header and lays the times, cars and unlock lists out in columns. Narrower windows keep one column.

The Garage holds a player name and Aime card note, your cars (with class, nickname and notes), one best time per course and car, and unlock checklists. Car styles (136) and paint colors (353) come from the catalog. Avatar and decor items are free text, because SEGA publishes no list of them.

The Times section has a **Scan photo** button. On Android a photo shared or opened into the app also starts a scan. The app reads the result screen on the device with Japanese and English recognition, fills the confirmation sheet (course, car, weather, route, driver, grade, lap time and section splits), and saves the edited time to the Garage. A time also saves its section splits, grade and driver name. The selected photo is kept only while the scan is running or being restored. It is deleted when the scan finishes, fails or is cancelled, and abandoned pending photos are removed a day later.

A time you save is compared with the live board for the same course and car (the all-cars board when no car is set). The card shows the gap to the record, the gap to the 100th place, and the place it would take. A board with fewer than 100 records has no cut-off row, and a time slower than every listed record shows no place.

`GarageRepository` is the only thing that touches storage. If a SEGA profile source ever appears, it merges its records through `GarageRepository.update`. Nothing in the app is a stub for it. A garage file that cannot be read is reported and never overwritten.

## Launch options

For screenshots and deep links, both apps accept a start state.

- **Desktop:** `--tab`, `--theme dark|light`, `--query`, `--select car:0|course:12`, `--events`, `--course`, `--car`, `--class`, `--language both|en|ja`, `--zoom 0.75..2`, `--window WxH`, `--data-dir`. `--help` lists them. `--language` and `--zoom` apply to that run and are not saved.
- **Android:** intent extras `idac.tab`, `idac.dark`, `idac.query`, `idac.select`, `idac.events`, `idac.course`, `idac.car`, `idac.class` and `idac.language` (`Both`, `English` or `Japanese`).

## Build and test

```
./gradlew :shared:desktopTest :androidApp:assembleDebug :androidApp:assembleRelease :desktopApp:createReleaseDistributable
```

- Compose Multiplatform 1.13.0's own libraries need compileSdk 37.1.
- The release key lives in the git-ignored `.signing/`. `IDAC_SIGNING_DIR` names another folder for it.
- jlink needs `objcopy` on the PATH.
- The desktop build opens the app for the AOT training run, so it needs a display. `xvfb-run` gives it one on a server.

The desktop app has its own icon (`branding/idac-icon.svg`, drawn by `scripts/make_icons.py`, which also writes the Android adaptive layers, the window icon and the freedesktop sizes in `desktopApp/packaging/icons`). `scripts/install-desktop.sh [APP_DIR]` installs the app, the icons and a `.desktop` file (`--entry-only APP_DIR`, for a Linux without Nix, leaves the app where it is), whose `StartupWMClass` matches the window class `Main.kt` sets.

On NixOS the `createDistributable` and `createReleaseDistributable` tasks end with `scripts/nixos-patch-skiko.sh`, which gives `lib/app/libskiko-linux-x64.so` a RUNPATH to libGL, libX11, fontconfig and libstdc++ from nixpkgs, so the app starts without `LD_LIBRARY_PATH`. The script does nothing on other systems.

The desktop distribution is a jlink runtime plus an AOT cache (`-XX:AOTCache`, JEP 483). The same setup in [MaiDex](https://github.com/brainage04/MaiDex) measured a warm start to a drawn window of 0.33 s with the cache against 1.04 s for the plain runtime, under Xvfb and Mesa llvmpipe on a loaded host. I did not measure it for this app. `-Pidac.aot=none` builds a plain runtime. The AOT cache only loads with the JDK that built it, and the jlink runtime inside the distribution is that JDK.

The tests (`./gradlew :shared:desktopTest`) cover lap time parsing and formatting, gap math, SEGA JSON parsing against files in SEGA's format with invented players, course name parsing, catalog search and the packed-haystack completeness check, the garage store and the rankings state. `AppWindowTest` opens the whole app in a wide window and checks the zoom keys, the leaderboard on a course page and the width of the Garage.

## Known gaps

- There is no baseline profile for Android. Generating one needs an emulator run.
- The AOT cache does not apply to the Android build.
- `BackHandler` is deprecated in favor of `NavigationEventHandler` in Compose 1.13.0. It works, and the replacement is not wired in yet.

## Licence

The MIT licence in `LICENSE` covers the code. It does not cover these files:

- `data/const.json`, the course descriptions in `data/names.json`, and what is packed from them belong to SEGA.
- The fonts are Noto Sans CJK JP under the SIL Open Font License in `fonts/OFL.txt`.
- The OCR language models in `shared/src/desktopMain/resources/tessdata/` (`jpn.traineddata`, `eng.traineddata`) are Tesseract traineddata under the Apache License 2.0 in the LICENSE file beside them.
- The Gradle wrapper is under the Apache License 2.0.

SEGA has no part in this app. Initial D belongs to Shuichi Shigeno and Kodansha.
