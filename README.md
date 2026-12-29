<div align="center">

<img src="site/img/icon.png" width="96" alt="">

# Parda

Cast your Windows laptop to an Android TV, and run the TV from the laptop.

[Website](https://parda-black.vercel.app) · [Download](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe) · [Protocol](docs/protocol.md)

English · [اردو](docs/i18n/README.ur.md) · [हिन्दी](docs/i18n/README.hi.md) · [Español](docs/i18n/README.es.md) · [简体中文](docs/i18n/README.zh-CN.md) · [العربية](docs/i18n/README.ar.md) · [Français](docs/i18n/README.fr.md) · [Português](docs/i18n/README.pt-BR.md)

[![Release](https://img.shields.io/github/v/release/Abudora-0/Parda?style=flat-square&labelColor=1c1216&color=f2a93b)](https://github.com/Abudora-0/Parda/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Abudora-0/Parda/total?style=flat-square&labelColor=1c1216&color=8e2339)](https://github.com/Abudora-0/Parda/releases)
[![Windows 10 and 11](https://img.shields.io/badge/Windows-10%20%7C%2011-8e2339?style=flat-square&labelColor=1c1216)](#download)
[![Android TV](https://img.shields.io/badge/Android%20TV-supported-8e2339?style=flat-square&labelColor=1c1216)](#download)
[![C++ and Java](https://img.shields.io/badge/C%2B%2B%20%2B%20Java-no%20third--party%20libraries-8e2339?style=flat-square&labelColor=1c1216)](#build)
[![PolyForm Noncommercial licence](https://img.shields.io/badge/licence-PolyForm%20Noncommercial-8e2339?style=flat-square&labelColor=1c1216)](LICENSE)

<img src="site/img/remote.jpg" width="820" alt="Parda's Remote page: an on-screen remote beside a live picture of the TV">

</div>

Parda means curtain. It puts your laptop's screen and sound on the TV, and gives you the TV's remote and keyboard on the laptop. There are no ads and no account, and it was written for a TV with very little memory, so nothing stays running there when you are not using it.

## What it does

- Casts the screen and sound at 720p, 60 or 30 frames a second. Start it from the app, the tray, or Ctrl+Alt+T in any program.
- Works as the remote, by mouse or keyboard, and types on the TV.
- Shows what the TV is showing, and saves a screenshot of it to Pictures.
- Opens the TV's apps and web links, and installs an APK you drop on the window.
- Finds TVs by itself and remembers several.
- Updates itself from GitHub releases after checking the download's SHA-256.

## Download

Get [PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe) and run it. It installs for your user only, so it needs no administrator rights, and it can be removed from Settings > Apps. The installer is not signed, so Windows may say it protected your PC. Choose More info, then Run anyway.

Then pick how your TV connects. The laptop and the TV need to be on the same Wi-Fi.

| | Parda TV app | ADB debugging |
|---|---|---|
| Set up | Install [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk) and open it | Turn on ADB debugging and press Allow once |
| Casting | Yes, while the app is open | Yes, over whatever is on the TV |
| Volume and playback | Yes | Yes |
| Arrows, OK, Back, typing | No | Yes |
| Apps, links, TV picture | No | Yes |

With ADB debugging on, the "Put Parda on TV" button in Settings installs the TV app for you. The first time a laptop connects to the TV app, the TV shows a four digit code to type on the laptop.

## Android phone app

[android/](android/) holds a phone version with the same remote, casting and apps pages. It builds and has been run on the TV as a stand-in device, but screen capture and sound have not been tried on a real phone, so there is no download for it yet. Its [notes](android/README.md) say what was tested.

## How it works

<img src="assets/how-it-works.svg" alt="The laptop captures, encodes and sends each frame over Wi-Fi; the TV decodes it and reports when it has been shown">

The laptop takes frames with Desktop Duplication only when the screen changes, scales and converts them on the graphics chip, and encodes H.264 with the hardware encoder through Media Foundation. Sound comes from WASAPI loopback. The TV decodes on its own video chip and answers each frame, and the laptop holds back once three are unanswered, so a slow moment does not turn into growing delay.

Without the TV app, the laptop uses ADB to copy a 12 KB helper to the TV and start it with `app_process`. It runs as the shell user, which lets it press keys and draw above other apps without root. It accepts one client holding a random token and exits when that connection ends. On HiSilicon TVs the decoder setting `fast-output-mode` is needed: without it the decoder holds four frames back and cannot keep up with 60 fps.

The messages are described in [docs/protocol.md](docs/protocol.md). Traffic is not encrypted beyond what the Wi-Fi does, the same as ADB.

## Measured

Taken on one laptop (i5-8265U) and one TV (HiSilicon, Android 9) over Wi-Fi. Unless noted under Status, the casting figures are from version 1.0.

| | |
|---|---|
| Screen capture to decoded on the TV | median 26 to 28 ms, 95% under 45 ms. The TV's own display delay comes on top and was not measured. |
| Laptop CPU | about 2% while casting, 0.3% with the Remote page open, 0.01% on other pages |
| Laptop memory | about 50 MB idle, 120 MB while casting |
| TV helper | about 50 MB while connected, gone when you disconnect |
| Sizes | installer 9 MB (most of it is adb), TV app 29 KB, helper 12 KB |

## Status

Tested on one TV, a HiSilicon set on Android 9, from a Windows 11 laptop. Checked there with 1.1: the remote, the app list, screenshots, installing the TV app, pairing with it, and playing a test clip on it. Screen casting with 1.1 was checked over ADB in a short run: about 60 fps with a median delay of 23 to 27 ms, and Stop casting ended it. Sound was not checked in that run.

Not tested: other TVs, choosing a second monitor, casting for hours, lip sync, a TV restart while Parda is open, and the update from one release to the next.

Known limits:

- Protected video such as Netflix can show as black.
- Sound keeps playing on the laptop too.
- Windows does not let the screen be captured during a UAC prompt or on the lock screen.
- Parda is not listed under Win+K. Start casting from the app.

## Build

The Windows app needs g++ from [MSYS2](https://www.msys2.org/) (UCRT64). The TV parts need the Android SDK (a platform and build tools) and a JDK, or a JRE with the Eclipse compiler `ecj`. If the SDK is not in the usual place, set `ANDROID_HOME` or write a `tools\local.ps1` as described in [tools/sdk.ps1](tools/sdk.ps1). Build the TV parts first, since the installer carries them:

```powershell
powershell -ExecutionPolicy Bypass -File .\tv\build.ps1
```

```powershell
powershell -ExecutionPolicy Bypass -File .\tv-app\build.ps1
```

```powershell
powershell -ExecutionPolicy Bypass -File .\windows\build.ps1
```

| Folder | Contents |
|---|---|
| `windows` | The laptop app in C++, drawn with Direct2D |
| `tv` | The ADB helper (Java) |
| `tv-app` | The Android TV app |
| `android` | The Android phone app |
| `tools` | SDK lookup, icon generator and a test client |
| `site` | The website |
| `docs` | The protocol |

## Credits

The installer includes `adb` from Google's [Android SDK Platform Tools](https://developer.android.com/tools/releases/platform-tools). See [NOTICE](NOTICE).

## Licence

[PolyForm Noncommercial License 1.0.0](LICENSE). You can use, change and share it for free for noncommercial purposes. Selling it or using it commercially is not allowed.
