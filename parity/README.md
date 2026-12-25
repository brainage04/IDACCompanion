# Cross-platform parity check

Renders fixed scenes (13 screens: phone 411x891 dp at 2x and wide 1000x700 dp at 1x, light and dark, data in SEGA's format, empty garage) and writes
`<platform>/<scene>.png` plus `<platform>/<scene>.json` (semantics nodes with bounds in px relative to the frame). The frame excludes native window chrome and system insets.

| Platform | Command |
|---|---|
| Linux, Windows, macOS desktop JVM | `parity/run-desktop.sh PLATFORM OUT` |
| Android emulator | `PARITY_AVD=NAME parity/run-android.sh OUT` (needs a writable SDK with `platforms/android-37.1`, see README "Build and test") |
| macOS VM | `VM_DIR=DIR VM_USER=NAME parity/run-macos-vm.sh OUT [PLATFORM]` |
| iOS simulator (Mac only) | `./gradlew :shared:iosSimulatorArm64Test -Pparity.out=DIR` |
| All, on GitHub Actions | `.github/workflows/parity.yml` |

Compare: `java parity/Compare.java OUT --ref linux`. It writes `OUT/report/report.md`, structural diff images and side-by-side strips.
