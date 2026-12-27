# MaxDic

Offline popup dictionary for reading on Android. Select a word in any app and the translation opens over the page.

## What works now

- Look up a word from the selection menu: long-press the word and tap MaxDic.
- Look up a word from the system Translate button or from Share, if you choose MaxDic there.
- Optional popup right after the selection, with no menu tap.
- Tap the popup or swipe it up to open the word in the app, swipe it down to close it.
- Search in the app by any form of a word.
- Interface in English and Russian. It follows the system language, and you can pick another one in the app.

MaxDic has no internet permission and does not store what you look up.

The app comes without dictionary data. You add dictionary files yourself.

Target devices: Android 16 and newer, mainly Samsung One UI 8 and 9.

## Popup on selection

This part uses an accessibility service, which you turn on yourself in system settings. The service receives only the event that the text selection changed. That event carries the text of the block with the selected word. The service cannot read the rest of the screen or press anything, and it skips input fields and passwords. For an APK installed by hand, Android may first ask you to allow restricted settings on the app info page.

Some screens built with Jetpack Compose, such as the subject line in Proton Mail, do not send this event. Use the MaxDic item in the selection menu there.

## Install

There are no releases yet. Open the latest successful run on the [Actions page](https://github.com/ageev/MaxDic/actions), download the `MaxDic` artifact (this needs a GitHub account), unpack it and open `MaxDic.apk` on the phone. Builds before 0.5 used throwaway keys, so uninstall them once. Later builds update in place.

## Add a dictionary

Copy a dictionary file, for example `maxdic-de-ru.db`, to the phone. In MaxDic tap "Add dictionary" and choose the file. A newer file for the same language pair replaces the old one.

## Build a dictionary

```
python3 tools/build_db.py path/to/kindle-dict-de-ru out
```

Needs Python 3 and nothing else. The folder must hold a finished dictionary project: `build_full.py`, the lexicon and the translations. These projects are not part of this repository.

## Build the app

```
./gradlew :app:assembleDebug
```

Needs JDK 17 and Android SDK 37.

## License

The code is under the [MIT license](LICENSE).

Dictionary files are separate. They are derived from Wiktionary and stay under CC BY-SA 4.0.
