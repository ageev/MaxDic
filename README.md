# MaxDic

Offline popup dictionary for reading on Android. Long-press a word in any app, tap MaxDic, and the translation opens over the page.

## Status

Early probe. There is no dictionary data yet. This build only checks how the text selection menu behaves on a real phone:

- where the MaxDic item lands among other apps
- whether the system Translate button can open MaxDic
- how long the popup takes to appear

Target devices: Android 16 and newer, mainly Samsung One UI 8 and 9.

## Install

Download the APK from Releases and open it on the phone. Probe builds are signed with a throwaway key, so uninstall the old build before installing a new one.

## Build

```
./gradlew :app:assembleDebug
```

Needs JDK 17 and Android SDK 37.

## License

The code is under the [MIT license](LICENSE).

Dictionary files will be released separately. They are derived from Wiktionary and stay under CC BY-SA 4.0.
