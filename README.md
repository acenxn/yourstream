<div align="center">

# YourStream

Stream your Telegram videos, local files, and Stremio / Nuvio add-ons on Android & Android TV.

[![Release](https://img.shields.io/github/v/release/acenxn/yourstream?style=flat-square&label=release&color=e8e2d4&labelColor=161310)](https://github.com/acenxn/yourstream/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/acenxn/yourstream/ci.yml?style=flat-square&label=CI&labelColor=161310)](https://github.com/acenxn/yourstream/actions/workflows/ci.yml)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-e8e2d4?style=flat-square&labelColor=161310)](LICENSE)

[Download](https://github.com/acenxn/yourstream/releases/latest) · [Install](#install) · [Build](#build) · [Docs](docs/ARCHITECTURE.md)

</div>

---

## Screenshots

| Home | Discover | Settings | Title |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/home-classic-dark.jpg" width="190" alt="Home"/> | <img src="docs/screenshots/search-classic-dark.jpg" width="190" alt="Discover"/> | <img src="docs/screenshots/settings-classic-dark.jpg" width="190" alt="Settings"/> | <img src="docs/screenshots/title-page.jpg" width="190" alt="Title page"/> |

## Highlights

- **Telegram & local library** — Sign in via phone or QR, index chosen channels and device folders into movies & series with TMDB / Cinemeta metadata.
- **Unified player** — Single Liquid Glass Split-Islands player for Telegram, local, add-on, and torrent streams with Media3, FFmpeg audio, 4K/HEVC, and resume.
- **Add-ons & Discover** — Stremio / Nuvio catalogs and streams, plus optional torrent playback (off by default).
- **Classic & Manga styles** — Adaptive floating nav bar, Bento Control Deck Settings, dark/light/AMOLED themes, and Android TV support.
- **Private & offline-ready** — No uploads, no tracking, data saver, offline downloads, and optional encrypted progress sync in Saved Messages.

## Install

Download from the **[latest release](https://github.com/acenxn/yourstream/releases/latest)** (Android 8.0+):

| APK | Device |
|---|---|
| `YourStream-…-arm64-v8a.apk` | Most modern phones & tablets |
| `YourStream-…-armeabi-v7a.apk` | Older phones & TV boxes |
| `YourStream-…-universal.apk` | Any device |

The app checks for updates automatically and verifies checksums before installing.

## Build

```bash
git clone https://github.com/acenxn/yourstream.git
cd yourstream
cp secrets.properties.example secrets.properties
./gradlew test :app:assembleDebug
```

See [docs/TELEGRAM_SETUP.md](docs/TELEGRAM_SETUP.md) for API credentials and [docs/RELEASE.md](docs/RELEASE.md) for releases.

## License

[GNU General Public License v3.0](LICENSE). YourStream hosts no content and plays only files you already have access to.
