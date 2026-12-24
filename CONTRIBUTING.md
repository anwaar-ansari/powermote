# Contributing to PowerMote

Thanks for taking a look! Issues and pull requests are welcome.

## Before you start

- **Security problems:** please use private reporting (see [SECURITY.md](SECURITY.md)), not a public issue.
- **Never commit** `pc_server_config.json`, tokens, logs, keystores, `local.properties` or signing files.
- Keep pull requests small and focused; one feature or fix per PR.

## Development setup

Requirements: JDK 17, Android SDK platform 36 + build-tools 37.0.0, Python 3.9+.

```powershell
# PC server (Windows, Linux, macOS; tests always run in dry-run mode)
cd pc
python -m unittest -v test_pc_server          # 93 tests

# Android app
cd ..\android
.\gradlew.bat assembleDebug                   # app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest               # 74 tests
.\gradlew.bat lintDebug

# Optional: rebuild the standalone server exe
cd ..\pc
.\build_exe.bat
```

On Linux/macOS use `./gradlew …` and `bash pc/install_linux.sh` / `pc/install_macos.sh` if you want a service.

## Design and copy

- `android/DESIGN.md` is the source of truth for colours, type, spacing and component rules. Use the tokens in `Theme.kt` instead of new hex values.
- Keep the voice calm, plain and technical (no exclamation marks).
- The UI strings live in Kotlin files right now; moving them to `strings.xml` and adding translations is a welcome PR.

## Testing checklist for UI changes

- Android 8–16, light / dark / pure black, small and tall screens.
- Physical phone + real PC on LAN (Wi-Fi and Ethernet), plus Tailscale if you can.
- WorkManager uploads (leave the app while uploading), notifications permission granted/denied, tiles and both widgets.

## License

By contributing you agree your changes are released under the repository's [MIT License](LICENSE).
