# LeibnizPhone

An Android phone and contacts app where you call people by typing their **name as digits**, using the Leibniz phonetic system read with Italian pronunciation. The interface follows Samsung's One UI phone app and is available in English, Italian, Spanish, French and German.

## How it works

Each consonant sound is a digit; vowels don't count, and double letters count once.

| Digit | Sounds | Digit | Sounds |
|---|---|---|---|
| 1 | T, D | 6 | soft C, G (*ciao, gelo*) |
| 2 | N, GN | 7 | hard C, G (*casa, gatto*) |
| 3 | M | 8 | F, V |
| 4 | R | 9 | P, B |
| 5 | L, GL | 0 | S, Z, SC |

Typing `347` finds *Marco* and *Mirko*. Matching starts from any word of the name.

By default, numbers saved in the contacts can **only** be called this way, so you learn the system by using it. The one exception is swiping a row to call. A switch in the settings turns this off. Numbers that aren't saved are dialed normally.

## Features

- Keypad with copy and paste, pauses, speed dial, voicemail and tags for unsaved numbers
- Call log with filters, blocked calls and total duration
- Contacts with favourites, groups, duplicate merging, a trash, QR codes and vCard import/export
- Search by name, number, voice or phonetic code
- Incoming and ongoing call screens, number blocking and quick decline messages, once set as the default phone app

## Install

Needs Android 10 or later. Download the APK from the [latest release](https://github.com/cosfederico/LeibnizPhone/releases/latest) and open it on the phone.

To get the call screens: ⋮ → Settings → Default phone app.

## Build

With the Android SDK and a JDK 17 or later:

```
./gradlew testDebugUnitTest assembleRelease
```

Without the release key, the build is signed with your local debug key, so an APK you build yourself can't update one downloaded from here.

## License

[GPL-3.0](LICENSE)
