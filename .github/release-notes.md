## What's new in 0.16.8

- The redesigned player puts play and pause in the center. The circular seek buttons show your chosen skip interval.
- Use the bottom row for episodes, audio, subtitles and playback speed. Tap the total duration to see how much time is left.
- Tap the gear for screen fit, rotation, volume boost, sources, chapters, the previous episode and external playback when available.
- On supported phones, tap the picture-in-picture button during playback to keep watching in a floating window.

### Earlier in 0.16.7

- Updated Settings and unified the player controls for library videos and add-on streams.

### Earlier in 0.16.6

- **Fixed remaining Library page UI glitches:** kept `BrowseViewModel.state` cached across tab switches so the filter bar no longer disappears and shifts the grid down when returning, delivered cached paging data immediately with `Dispatchers.Main.immediate`, eliminated skeleton flickering on empty/loading states and background Room invalidations, replaced nested `BoxWithConstraints` wrappers with zero-subcomposition `PosterGridCells`, reserved caption height evenly in grids, and matched unselected `MenuChip` icon colors to label colors in Classic mode.
- **Adaptive Floating Ink Dock with jelly physics:** upgraded `FloatingInkDock` to share Nuvio's adaptive scroll folding (`48.dp` → `64.dp` height, `58.dp` → `28.dp` side margins, `4.dp` inset, clipped label collapse with `2.dp` icon shift), RTL-aware indexing, and draggable spring-driven jelly capsule physics while preserving the Manga ink outline, hard offset shadow, solid-ink active block, and Manga Red top notch. Now also adapts in the **Settings → Layout → Navigation bar** preview.
- **Removed Panel Grid navigation bar:** removed `Panel Grid` from **Settings → Layout → Navigation bar** and migrated any existing `PANELS` preference automatically to **Adaptive**.

### Earlier in 0.16.5

- **Exact Nuvio Classic alignment, spacing & hero:** edge-to-edge full-bleed hero behind the status bar with a subtle top scrim, compact hero height so Continue Watching peeks into the first screen, tighter row rhythm (`10.dp` card gap, single-line poster titles, no dead vertical gaps), circular `32.dp` `( > )` section chevron buttons, subtle translucent `FROM TELEGRAM` pills, and refined Continue Watching wide cards with a top-right caption pill and crisp white progress bar.
- **Nuvio liquid-glass floating navigation bar:** enabled AGSL chromatic-dispersion rim refraction and radial touch glow by default (with automatic migration from `0.16.4`), removed the muddy drop shadow behind the glass surface, matched Nuvio's `48.dp` → `64.dp` heights with `4.dp` inset and full-height touch targets, smoothed clipped label collapse with a `2.dp` icon shift, and added auto-expand when scrolling back to the top of a list.
- **Removed the "For you" row** from Home and from **Settings → Layout → Home layout**.
- **Fixed Library page glitches & 3-column grid:** stopped the filter bar from flashing before resolving to empty, made grids and empty/error states fill the viewport cleanly with bottom clearance above the floating nav bar, unified filter chip styling, and switched poster grids to Nuvio's responsive 3-column phone layout.
- **Fixed Settings downward jump on navigation:** kept the floating shell's modifier chain and bottom clearance invariant during transitions and passed `WindowInsets(0)` with explicit `statusBarsPadding()` in `ScreenScaffold`.

### Earlier in 0.16.4

- **Nuvio-inspired Classic UI & Liquid-Glass navigation:** ported NuvioMobile's frosted liquid-glass floating navigation bar (powered by Haze 1.7.3 with optional AGSL chromatic-dispersion rim refraction on API 33+), spring-driven draggable jelly capsule physics, RTL-aware tab indexing, live glass `NavPreview`, flat divider Classic bar, obsidian `#0D0D0D` palette, card depth sheen, pill `See all` buttons, circular back/hero action buttons, and refined Search/Settings/Add-on/Stream cards.
- **Minimal Manga editorial theme:** refined Paper (`#F4EFE4`) and Ink (`#111111`) palettes, crisp `1–1.5 dp` hairline borders without heavy comic shadows, clean sans-serif editorial typography, restrained Manga Red focal points, subtle dot-grid missing-poster placeholders, tabular episode numbers, vertical synopsis accent rules, and hairline-framed Search/Player/Settings sheets.

### Earlier in 0.16.3

- **Fixed crash when starting movie playback:** replaced Kotlin interface delegation on Media3's `AudioSink` with `ForwardingAudioSink` to fix an infinite recursion `StackOverflowError` in `AudioSink.configure(...)`, and forwarded `MediaCodecAdapter` default methods (`useBuffer`, `registerOnBufferAvailableListener`) while only wrapping HEVC/DV codecs when HDR10+ stripping is enabled.
- Added Robolectric regression tests covering `ControllableAudioSink`, `Hdr10PlusMaskingCodecAdapter`, and MP4 playback with both audio and video enabled.

### Earlier in 0.16.2

- **Floating Ink Dock (Manga UI):** new default navigation bar for the Manga look with a crisp `2.5 dp` ink outline, hard offset ink shadow, sliding solid-ink active block with inverted paper icon/label, Manga Red top notch, Paper/Ink light & dark modes, and adaptive scroll-to-compact sizing. Also selectable explicitly under **Settings → Layout → Navigation bar → Ink Dock** (`Panel Grid` remains available).
- **Signed release builds:** now signed with the repository's release keystore and bundled Telegram API credentials so future releases install cleanly as updates over `0.16.2`.

### Earlier in 0.16.1

- **Faster startup & seeking:** stream warm-up (head + container index tail prefetch on Details and Continue Watching honoring Data Saver and Wi-Fi), in-memory hot-slice cache, 64 KiB read-ahead buffering, and container MIME hints to skip unnecessary extractor probing.
- **Automatic codec recovery & external player:** multi-step audio/video decoder recovery ladder (PCM fallback, FFmpeg audio, Dolby Vision base layer, tunneling disable, HDR10+ SEI stripping, codec exclusion, software video fallback) plus one-tap **Open in external player** (with a loopback HTTP Range proxy for single and split Telegram files) from both player controls and error overlays.
- **Display & HDR controls:** seamless display frame-rate matching, Dolby Vision base-layer fallback, and HDR10+ metadata stripping toggles in Settings → Playback.
- **Volume boost & Chapters / Skip Intro:** `LoudnessEnhancer` audio boost (`+25%` to `+100%`) in both Telegram and add-on stream players, MKV/MP4 chapter parsing with timeline markers and a Chapters panel, and automatic **Skip Intro / Recap / Credits** pills.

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
