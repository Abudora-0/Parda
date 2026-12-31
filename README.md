<div align="center">

<img src="site/img/icon.png" width="96" alt="">

# Parda

Cast your Windows laptop or Android phone to an Android TV, and run the TV from there.

[Website](https://pardacast.vercel.app) · [Download](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe) · [Protocol](docs/protocol.md)

English · [اردو](docs/i18n/README.ur.md) · [हिन्दी](docs/i18n/README.hi.md) · [Español](docs/i18n/README.es.md) · [简体中文](docs/i18n/README.zh-CN.md) · [العربية](docs/i18n/README.ar.md) · [Français](docs/i18n/README.fr.md) · [Português](docs/i18n/README.pt-BR.md)

[![Release](https://img.shields.io/github/v/release/Abudora-0/Parda?style=flat-square&labelColor=1c1216&color=f2a93b)](https://github.com/Abudora-0/Parda/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Abudora-0/Parda/total?style=flat-square&labelColor=1c1216&color=8e2339)](https://github.com/Abudora-0/Parda/releases)
[![Windows 10 and 11](https://img.shields.io/badge/Windows-10%20%7C%2011-8e2339?style=flat-square&labelColor=1c1216)](#download)
[![Android TV](https://img.shields.io/badge/Android%20TV-supported-8e2339?style=flat-square&labelColor=1c1216)](#download)
[![C++ and Java](https://img.shields.io/badge/C%2B%2B%20%2B%20Java-no%20third--party%20libraries-8e2339?style=flat-square&labelColor=1c1216)](#build)
[![PolyForm Noncommercial licence](https://img.shields.io/badge/licence-PolyForm%20Noncommercial-8e2339?style=flat-square&labelColor=1c1216)](LICENSE)

<img src="site/img/remote.jpg" width="820" alt="Parda's Remote page: an on-screen remote beside a live picture of the TV">

</div>

Parda means curtain. It puts your laptop's or phone's screen and sound on the TV, and gives you the TV's remote and keyboard. There are no ads and no account, and it was written for a TV with very little memory, so nothing stays running there when you are not using it.

## What it does

- Casts the screen and sound at 720p, 60 or 30 frames a second. Start it from the app, the tray, or Ctrl+Alt+T in any program.
- Works as the remote, by mouse or keyboard. Just start typing and the words appear on the TV.
- Shows what the TV is showing, and saves a screenshot of it to Pictures.
- Opens the TV's apps and web links, and installs an APK you drop on the window.
- Finds TVs by itself and remembers several.
- Updates itself from GitHub releases after checking the download's SHA-256.

## Download

| For | File | Size |
|---|---|---|
| Windows 10 or 11 | [PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe) | 9 MB |
| Android TV | [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk) | 45 KB |
| Android phone, 8 or newer | [parda-phone.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-phone.apk) | 135 KB |

### On a laptop

Get [PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe) and run it. It installs for your user only, so it needs no administrator rights, and it can be removed from Settings > Apps. The installer is not signed, so Windows may say it protected your PC. Choose More info, then Run anyway.

### On the TV

The [setup guide](https://pardacast.vercel.app/setup) walks through it. The laptop and phone apps can install the TV app over Wi-Fi with **Put Parda on TV** once ADB debugging is on. Without that:

Open `pardacast.vercel.app/tv` in a browser on the TV and install the file it downloads, or copy the APK over on a USB stick. Android asks you to allow installs from that browser or file manager.

### On a phone

Open `pardacast.vercel.app/phone` on the phone and install the file. The phone app has the same remote, casting and apps pages as the laptop. Screen casting works on the one real phone it has been tried on; phone sound has not been checked there. Its [notes](android/README.md) say what was tested.

### Connecting

Pick how your TV connects. Everything needs to be on the same Wi-Fi.

| | Parda TV app | ADB debugging |
|---|---|---|
| Set up | Install [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk) and open it | Turn on ADB debugging and press Allow once |
| Casting | Yes, while the app is open | Yes, over whatever is on the TV |
| Volume and playback | Yes | Yes |
| Arrows, OK, Back, typing | No | Yes |
| Apps, links, TV picture | No | Yes |

With ADB debugging on, the "Put Parda on TV" button in Settings installs the TV app for you. The first time a laptop connects to the TV app, the TV shows a four digit code to type on the laptop.

## Casting from devices without Parda

With the TV app open, other people on your Wi-Fi can send things to the TV without installing anything of ours:

- Videos, photos and music, from apps that can send to a DLNA device (BubbleUPnP and Web Video Caster are two). The TV shows up as "Parda" followed by its name.
- The whole screen, on TVs that ship their own screen mirroring app: press OK on Parda's waiting screen and Parda opens it. Then use Win+K on Windows or the screen cast button on the phone. The TV may leave the Wi-Fi while that app is open.

Parda cannot put itself behind the built-in screen cast button. Android keeps Miracast receiving for system apps, and Google only gives Chromecast certificates to its partners, so the Cast button in apps such as YouTube will not list it. Anyone on the Wi-Fi can send to the TV over DLNA while Parda is open, with no code asked.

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
| Sizes | installer 9 MB (most of it is adb), TV app 45 KB, phone app 135 KB, helper 12 KB |

## Status

Tested on one TV, a HiSilicon set on Android 9, from a Windows 11 laptop. Checked there with 1.1: the remote, the app list, screenshots, installing the TV app, pairing with it, and playing a test clip on it. Screen casting with 1.1 was checked over ADB in a short run: about 60 fps with a median delay of 23 to 27 ms, and Stop casting ended it. Sound was not checked in that run.

With the 1.2 TV app: videos (with pause, seek and stop), photos and songs sent over DLNA by a test script, volume, and Back on the TV remote. OK opened the TV's own mirroring app and Windows then listed it as a wireless display. No mirroring session was started, no other DLNA app was tried, and Windows' "Cast to device" did not list Parda on a network set to Public.

Not tested: other TVs, choosing a second monitor, casting for hours, lip sync, a TV restart while Parda is open, and the update from one release to the next.

Known limits:

- Protected video such as Netflix can show as black.
- Sound keeps playing on the laptop too.
- Windows does not let the screen be captured during a UAC prompt or on the lock screen.
- Parda itself is not listed under Win+K. Start casting from the app, or use the TV's own mirroring app as above.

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
