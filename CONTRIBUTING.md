# Contributing to Parda

Thanks for wanting to help. Bug reports are as useful as code.

## Report a bug

[Open an issue](https://github.com/Abudora-0/Parda/issues/new) and include:

- the version of Parda and of Windows, and your TV model and Android version
- what you did, what you expected and what happened
- the exact error text or a screenshot, with personal details removed

## Suggest a change

Open an issue first for anything bigger than a small fix, so nobody spends a weekend on something that does not fit.

## Set up the project

The Windows app needs g++ from MSYS2 (UCRT64). The TV parts need the Android SDK and a JDK. The [README](README.md#build) lists the folders and the details.

Build the TV parts first, then the Windows app:

```powershell
powershell -ExecutionPolicy Bypass -File .\tv\build.ps1
```

```powershell
powershell -ExecutionPolicy Bypass -File .\tv-app\build.ps1
```

```powershell
powershell -ExecutionPolicy Bypass -File .\windows\build.ps1
```

## Send a pull request

1. Fork the repo and make a branch.
2. Keep to one topic per pull request, and match the style of the code around your change.
3. Say what changed and how you tested it. Add a screenshot if it can be seen.

Fixes to the translations in `docs/i18n` are welcome too, especially from native speakers.

By sending a change you agree that it is released under the [PolyForm Noncommercial License 1.0.0](LICENSE). Everyone taking part follows the [code of conduct](CODE_OF_CONDUCT.md).
