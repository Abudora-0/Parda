# Protocol

A client (laptop or phone) can reach a TV in two ways. Both then speak the same messages.

| | Parda TV app | ADB helper |
|---|---|---|
| Needs on the TV | the Parda app, open | ADB debugging on |
| Installs anything | the app | nothing, only a helper file in `/data/local/tmp` |
| Casting | yes | yes, drawn over every app |
| Full remote, app list, screen preview | no | yes |
| Volume and media keys | yes | yes |

## Framing

Every message is `u8 type, u32 length, payload`, big-endian.

## Parda TV app

### Finding TVs

The client sends the 6 bytes `PARDA?` by UDP broadcast to port **47800** on each local network.
Each TV with the app open answers the sender with this UTF-8 text:

```
PARDA!
<id: 16 hex characters, stable for this TV>
<tcp port, normally 47801>
<name shown to people>
```

Save the id, not only the address: the address can change.

### Joining

Open TCP to the TV's port, then:

1. Send `0x07 Join`: 32 hex characters that identify this client (random, made once and kept),
   followed by the client's name in UTF-8.
2. The TV answers `0x81 Hello` if it already trusts the client. Otherwise it answers
   `0x87 NeedCode` and shows a 4 digit code on screen.
3. Send `0x08 Code`: the 4 digits as ASCII. The TV answers `Hello` (and remembers the client) or
   `NeedCode` again. It closes the connection after 3 wrong codes.

The TV serves one client at a time. A second one gets `0x85 Error` and is closed.

## ADB helper

1. Over ADB, copy `parda.jar` to `/data/local/tmp/` and run
   `exec:CLASSPATH=/data/local/tmp/parda.jar app_process /system/bin tvcast.Server <token>`,
   where `<token>` is 32 random hex characters.
2. Read the stream until `TVC1`, then a u16 port. Keep the ADB stream open.
3. Connect to that port on the TV and send the 32 token characters.
4. The TV sends `Hello`.

## Messages

| Type | Direction | Payload |
|---|---|---|
| 0x01 Key | to TV | u8 action (0 down, 1 up, 2 press), u16 Android key code |
| 0x02 Text | to TV | UTF-8 |
| 0x03 Launch | to TV | `package/activity` |
| 0x04 ListApps | to TV | empty |
| 0x05 Ping | to TV | anything, echoed back |
| 0x06 Icons | to TV | `package/activity` lines, one Icon comes back for each |
| 0x07 Join | to TV app | see above |
| 0x08 Code | to TV app | see above |
| 0x09 Screen | to TV | empty, one Picture comes back |
| 0x0A Open | to TV | a web address in UTF-8, opened with the TV's default app |
| 0x10 VideoStart | to TV | u16 width, u16 height |
| 0x11 VideoFrame | to TV | u64 pts in microseconds, one H.264 Annex B frame, no B-frames |
| 0x12 VideoStop | to TV | empty |
| 0x20 AudioStart | to TV | u32 sample rate, u8 channels |
| 0x21 AudioData | to TV | 16-bit little-endian PCM |
| 0x22 AudioStop | to TV | empty |
| 0x81 Hello | from TV | u16 version, u16 display width, u16 display height, u8 features |
| 0x82 Pong | from TV | the Ping payload |
| 0x83 Apps | from TV | UTF-8 lines of `package/activity TAB label` |
| 0x84 FrameDone | from TV | u64 pts of the frame just shown |
| 0x85 Error | from TV | UTF-8 |
| 0x86 Icon | from TV | u16 name length, `package/activity`, PNG (320x180 banner or 128x128 icon) |
| 0x87 NeedCode | from TV app | empty |
| 0x89 Picture | from TV | JPEG of what the TV shows now |

`features` bits: 1 = full remote and typing, 2 = app list and open, 4 = screen preview. A TV app
sends 0: it takes only casting and the volume and media keys.

## Rules

- Send something (a Ping) at least every few seconds: the TV drops a client after 10 s of silence.
- Keep at most 3 video frames unacknowledged and skip captures when that is reached.
- Video is 1280x720 H.264 High, constant bit rate (8 Mbit/s at 60 fps, 5 at 30 fps).
- Traffic is not encrypted beyond the Wi-Fi's own encryption.
