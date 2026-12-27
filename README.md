# TBxDM — TorBox Download Manager

An Android app for downloading from your [TorBox](https://torbox.app) library to your phone, tablet or SD card. It was built for a low-power, storage-constrained tablet with an on-and-off internet connection.

**Download:** [latest build (tbdm.apk)](https://github.com/koedx/tbdm/releases/download/latest/tbdm.apk) · [all builds](https://github.com/koedx/tbdm/releases)

## What it does
- **Library:** browse your TorBox torrents as a tree, even offline from the cache, and filter it with ranked fuzzy search (fzf syntax).
- **Queue:** add files or whole folders, then reorder, skip or remove them. Downloads run strictly one file at a time and resume where they stopped.
- **Storage:** checks free space before starting, writes to internal storage or an SD card, and optionally sorts downloads into `Shows`, `Movies`, `Audiobooks` and `Other` folders under `Download/torbox`.
- **Transfers, History, Saved:** what's downloading now, what was downloaded and how fast, and where every offline copy lives (on this device, on each SD card, or on other devices).
- **Updates:** the app updates itself from this repository's builds (⋮ → About), downloading only what changed.

## Install
1. On the device, open the **latest build** link above and download `tbdm.apk`.
2. Open it, and allow your browser or file manager to install apps when Android asks.
3. Start TBxDM and paste your TorBox API key. The key is stored only in the Android Keystore.

Runs on Android 10 (API 29) and later. Builds are development builds, made and signed by CI from each change to `main`. Developers can also install them with `apd upgrade tbdm` (koedx/apkdelta).

## Development
Kotlin, Jetpack Compose and Material 3. APKs are built only in GitHub Actions.
Design: [`spec/00-index.md`](spec/00-index.md) · decisions: [`spec/decisions/`](spec/decisions/) (older: [`spec/decisions.md`](spec/decisions.md)) · open items: [`spec/status.md`](spec/status.md) · changes: [`CHANGELOG.md`](CHANGELOG.md).
