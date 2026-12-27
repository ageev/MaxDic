# MaxDic

Offline popup dictionary for reading on Android. Long-press a word in any app, tap MaxDic, and the translation opens over the page.

## Status

Early probe. There is no dictionary data yet. This build only checks how the text selection menu behaves on a real phone:

- where the MaxDic item lands among other apps
- whether the system Translate button can open MaxDic
- how long the popup takes to appear
- whether the popup can open right after the long press, with no menu tap

The last check is optional and uses an accessibility service, which you turn on yourself in system settings. The service receives only the event that the text selection changed. That event carries the text of the block with the selected word. The service cannot read the rest of the screen or press anything, skips input fields and passwords, and stores nothing. The app has no internet permission. For an APK installed by hand, Android may first ask you to allow restricted settings on the app info page.

The interface is in English and Russian. It follows the system language, and you can pick another one in the app.

Some screens built with Jetpack Compose, such as the subject line in Proton Mail, do not send this event. The popup cannot open by itself there: use the MaxDic item in the selection menu.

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
