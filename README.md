# MaxDic

Offline popup dictionary for reading on Android. Long-press a word in any app, tap MaxDic, and the translation opens over the page.

## Status

Early probe. There is no dictionary data yet. This build only checks how the text selection menu behaves on a real phone:

- where the MaxDic item lands among other apps
- whether the system Translate button can open MaxDic
- how long the popup takes to appear
- whether the popup can open right after the long press, with no menu tap

The last check is optional and uses an accessibility service, which you turn on yourself in system settings. It reads the selected word, skips input fields and passwords, and keeps the last 20 events in memory only. The app has no internet permission. For an APK installed by hand, Android may first ask you to allow restricted settings on the app info page.

The interface is in English and Russian. It follows the system language, and you can pick another one in the app.

Some screens built with Jetpack Compose, such as the subject line in Proton Mail, do not report the selected text to accessibility services. There the service presses the MaxDic item in the selection menu for you, and skips the menu when it offers Cut or Paste.

Target devices: Android 16 and newer, mainly Samsung One UI 8 and 9.

## Install

Download the APK from Releases and open it on the phone. Builds before 0.5 used throwaway keys, so uninstall them once. Later builds update in place.

## Build

```
./gradlew :app:assembleDebug
```

Needs JDK 17 and Android SDK 37.

## License

The code is under the [MIT license](LICENSE).

Dictionary files will be released separately. They are derived from Wiktionary and stay under CC BY-SA 4.0.
