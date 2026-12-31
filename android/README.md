# Parda for Android phones

Remote control and screen casting for an Android TV, from a phone. Android 8 or newer; sending the
phone's sound needs Android 10. It reaches a TV both ways described in `..\docs\protocol.md`: the
Parda TV app, or ADB debugging with nothing installed on the TV.

## Build

```powershell
powershell -ExecutionPolicy Bypass -File .\android\build.ps1
```

This makes `android\out\parda.apk`, with the TV helper from `tv\src` built into it. It needs what
`tools\sdk.ps1` finds (aapt, a compiler, dx, apksigner) and no third-party libraries. The first
build makes `android\parda-phone.keystore`. Keep that file: Android only updates an app signed with
the same key.

Copy the APK to the phone and open it, or with USB debugging on:

```powershell
adb install -r .\android\out\parda.apk
```

## Use it

Both devices have to be on the same Wi-Fi. The app opens on Settings and looks for TVs by itself.

- A TV with **Parda** open shows up as "Parda app". The first time, type the 4 digit code from the TV.
- A TV with **ADB debugging** on shows up as "ADB debugging". The first time, tap Allow on the TV.

| Page | What is there |
|---|---|
| Remote | Round pad and OK, Back, Home, Menu, playback, volume, mute, and typing on the TV. Holding a key holds it on the TV. The phone's volume buttons change the TV volume here. |
| Cast | Start and stop, 60 or 30 fps, phone sound on or off, delay and bit rate while casting. |
| Apps | The TV's apps with their pictures. Tap to open. |
| Settings | Saved TVs, finding new ones, typing an address, how long before the TV is let go, and **Put Parda on TV** for an ADB TV. |

A Parda app TV takes casting, playback and volume only, so the rest is hidden for it.

While casting, the notification stops it from any app. Turning the phone sideways fills the TV.
The connection is dropped 10 seconds after leaving the app (unless casting), so another phone or
laptop can use the TV.

## Limits

- DRM video (Netflix and similar) and apps that forbid screen capture show black.
- Phone sound keeps playing on the phone too, and only apps that allow capture are heard.
- The picture is 1280x720, so a phone held upright is a narrow strip in the middle of the TV.
- Traffic is not encrypted beyond the Wi-Fi's own encryption.
- The app targets API 28, the newest SDK on the build machine. Android 10 and later allow screen
  capture for such an app without the newer service declarations; raising the target means a newer
  `android.jar` and adding `foregroundServiceType` to `CastService`.

## Size and speed

The APK is about 90 KB. These figures come from running it on an Android 9 TV with 476 MB of RAM,
so a phone will differ.

| State | Memory (PSS) | CPU, share of one core |
|---|---|---|
| Open and connected | 30 MB | under 2% |
| Casting | 48 MB | 23% |
| In the background, connection released | 12 MB | 0% |

The casting figures are from a test build that drew its own moving picture in place of the screen,
on a TV with only a software encoder: 24 fps at 1280x720, Baseline profile, no B-frames. Frame rate
and delay on a phone with a hardware encoder have not been measured.

## Tried on a phone

Screen casting works on one real phone.

## Not yet tried on a phone

Phone sound, and finding a TV app from a separate device. The test TV cannot show
Android's screen capture prompt and runs Android 9, so these need a real phone.

## Files

| File | What it does |
|---|---|
| `src\...\Link.java` | The connection: joining, keeping it alive, letting go |
| `src\...\Adb.java`, `AdbKey.java` | A small ADB client: sign in, copy the helper, run it |
| `src\...\Discovery.java` | Finds TV apps by UDP and ADB TVs on port 5555 |
| `src\...\Caster.java`, `CastService.java` | Screen to H.264 to the TV, and the sound |
| `src\...\MainActivity.java`, `*Page.java`, `Controls.java` | The interface; `Theme.java` has the palette |
| `test\` | `PcTest.java`, which runs the network code on a PC |

## Testing on a PC

The network code has no Android classes in it, so it runs on a plain Java runtime. From `android\`,
with the Eclipse compiler or `javac`:

```powershell
javac -d out\pc src\app\parda\phone\Protocol.java src\app\parda\phone\AdbKey.java src\app\parda\phone\Adb.java src\app\parda\phone\Tv.java src\app\parda\phone\Discovery.java src\app\parda\phone\Link.java test\app\parda\phone\PcTest.java
```

```powershell
java -cp out\pc app.parda.phone.PcTest app
```

`app` joins a pretend TV app on the PC, `find` searches the network, `key DIR` checks the ADB key
code and `tv HOST JAR KEYFILE` drives a real TV. `serve PORT BITS FILE` stands in for a TV app:
connect the phone app to it with code 4271, and it saves the video to `FILE`. `BITS` is the
features byte from the protocol.
