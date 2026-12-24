## What's new in 0.16.0

- **Playback & streaming reliability:** fixed low-RAM / high-bitrate buffering crashes, network-switch bandwidth drops, prefetch races, split/local next-episode prefetching, offline download deletion, Hindi (`.hi.srt`) & Arabic/Cyrillic subtitle detection, and torrent piece leaks / mutex stalls.
- **Player & UI fixes:** fixed swipe-to-seek and hold-for-2x-speed gestures, torrent stream playback navigation, episode-switch fullscreen/orientation/PiP transitions, player retry recovery, 30 s Home "For You" cold-start delay, Android TV controls and tablet/nav insets, and TalkBack switch accessibility.
- **Telegram, indexing & library:** prevented live updates from stalling TDLib streaming, added global `FLOOD_WAIT` backoff, fixed premature backfill stops, fixed `DD`/`AAC` title corruption and FTS combining-mark crashes, preserved user/metadata titles during library sync, and hardened local folder & database recovery.
- **Security, privacy & updater:** complete sign-out data wipe across all caches and search history, redacted add-on/debrid tokens in logs, blocked LAN/tokenized poster proxy leaks, hardened add-on manifest and URL validation, prevented silent progress-sync overwrites, moved APK install I/O off the main thread, and added `POST_NOTIFICATIONS` for Android 13+ media controls.

## YourStream

Your Telegram videos and the files on your device, as one private movie and series library, for
**Android** (phones, tablets, Android TV). Videos stream straight from Telegram while
they download; nothing is uploaded, no analytics, no ads.

### Download
- **Android 8.0+:** `YourStream-…-arm64-v8a.apk` for almost every recent phone,
  `…-armeabi-v7a.apk` for older phones and many TV boxes, `…-universal.apk` if unsure.
- The app updates itself from this page, checking every download against `SHA256SUMS.txt`.

### What it does
- **Your Telegram library:** sign in with your own account (code or QR), pick the channels and
  groups that hold your videos, and they become movies and series with seasons, episodes and
  every version of a title (4K first). Fast indexing, even for channels with 100,000+ files.
- **Posters and title pages** from TMDB or Cinemeta: artwork, plot, ratings, cast, episodes.
- **Streaming while downloading:** play and seek anywhere at once; 4K, HEVC and HDR where the device
  can decode them; movies split into pieces (`.mkv.001`, `.002`…) play as one.
- **Audio and subtitle tracks** by language, remembered; background play, picture-in-picture,
  next episode, offline downloads.
- **Stremio / Nuvio add-ons** for catalogs and streams, with your Telegram files listed first.
- **Data saver:** plays the smallest version of a title, downloads only ~45 s ahead, fetches nothing
  in advance and keeps 500 MB of streamed video (off / on mobile data / always).
- **Clear cache:** one button frees streamed videos, posters and other caches; your library,
  history, settings and sign-in are kept.
- **Manga** or **Classic** style, dark or light; Android TV layouts with remote control.

Plays files you already have access to; hosts no content.
