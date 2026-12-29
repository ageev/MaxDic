# MaxDic

**English** | [Русский](README.ru.md)

Offline popup dictionary for reading on Android. Select a word in any app, and the translation opens over the page. Free, no ads, no analytics.

**[Download MaxDic.apk](https://github.com/ageev/MaxDic/releases/latest/download/MaxDic.apk)** (Android 16 or newer)

| Popup over a book | Search | Settings |
|---|---|---|
| ![Popup with a translation over a page in the browser](fastlane/metadata/android/en-US/images/phoneScreenshots/1_popup.png) | ![Search with the article of the best match](fastlane/metadata/android/en-US/images/phoneScreenshots/2_search.png) | ![Settings with the dictionaries and the popup switch](fastlane/metadata/android/en-US/images/phoneScreenshots/3_settings.png) |

## Install

1. Download [MaxDic.apk](https://github.com/ageev/MaxDic/releases/latest/download/MaxDic.apk) and open it on the phone. Android asks you to allow installation from this source.
2. In MaxDic, open the settings, tap "Show available" and download the dictionaries you need.
3. Select a word in any app and tap MaxDic in the selection menu.

Every version is on the [Releases page](https://github.com/ageev/MaxDic/releases). A new version installs over the old one. Only builds before 0.5 have to be uninstalled first.

## Dictionaries

| From | To |
|---|---|
| English | Russian, Polish, Turkish |
| German | Russian, Polish, Turkish |
| French, Italian, Spanish | Russian |

The files come from the [dictionaries release](https://github.com/ageev/MaxDic/releases/tag/dictionaries). MaxDic checks each one before it installs it. You can also add a `.db` file of your own with "Use a file" in the settings.

## What it can do

- Look a word up from the selection menu, from the system Translate button or from Share.
- Show the popup right after the selection, with no menu tap (optional, see below).
- Tap the popup or swipe it up to open the word in the app, swipe it down to close it.
- Find a word by any of its forms and show similar words if it is misspelled.
- Search in both directions: type a word of either language.
- Interface in English and Russian.

## Popup on selection

This part uses an accessibility service, which you turn on yourself: settings of MaxDic, "Popup on selection". For an APK installed by hand, Android may first ask you to allow restricted settings on the app info page.

The service receives only the event that the text selection changed. That event carries the text of the block with the selected word. The service cannot read the rest of the screen or press anything, and it skips input fields and passwords.

- Some banking apps refuse to work while such a service is on. Give MaxDic the volume key shortcut in the accessibility settings: holding both volume keys then turns the service off and on again.
- Some screens built with Jetpack Compose, such as the subject line in Proton Mail, do not send this event. Use the MaxDic item in the selection menu there.

## Privacy

MaxDic does not store or send what you look up. It goes online only when you open the list of dictionaries or download one, and then only to GitHub.

## For developers

Build the app with JDK 21 and Android SDK 37:

```
./gradlew :app:assembleDebug
```

Build a dictionary with Python 3, wordfreq and snowballstemmer:

```
python3 -m venv venv
venv/bin/pip install wordfreq snowballstemmer
venv/bin/python tools/build_db.py path/to/kindle-dict-de-ru out
```

Target languages: Russian, Polish and Turkish. The folder must hold a finished dictionary project: `build_full.py`, the lexicon and the translations. These projects are not part of this repository.

## License

The code is under the [MIT license](LICENSE). Dictionary files are separate: they are derived from Wiktionary, with word frequencies from wordfreq, and stay under CC BY-SA 4.0.
