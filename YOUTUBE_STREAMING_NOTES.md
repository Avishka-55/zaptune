# YouTube Streaming & Startup Performance Notes

Field notes and verified findings from real-device testing (off-VPN, mobile VPN, and laptop-shared VPN hotspot). Keep these invariants in mind before changing client order, caching, or startup code.

---

## 1. V8 Client Order: `TV_SAMSUNG` / `TV_API` First (Even on VPN)

### What happened
- **Signed out (guest):** Used `TV_SAMSUNG → TV_API` — no BotGuard PO token (`&pot=...`), just one `/player` call + parallel probe → **fast startup, up to 4K**.
- **Signed in:** Originally used `WEB_CREATOR → MWEB → TV_SAMSUNG → TV_API → WEB_REMIX` because `WEB_CREATOR` rescued heavily flagged VPN exits where `TV_SAMSUNG` failed or capped at 360p.
- **The surprise:** Because `WEB_CREATOR` was first, signed-in users paid **BotGuard Waa PO-token overhead** on *every* video even off-VPN.

### The Mobile VPN vs. Laptop-Hotspot A/B Test
- **Phone VPN ON (`TRANSPORT_VPN == true`):** App ran `WEB_CREATOR` first → slower start.
- **Laptop VPN shared via Wi-Fi hotspot (`TRANSPORT_VPN == false`):** App ran `TV_SAMSUNG` first → **`TV_SAMSUNG` worked right through that VPN exit in HD/4K with fast startup and zero PO token.**

This proved `NetworkCapabilities.TRANSPORT_VPN` is **not** a reliable signal for whether `TV_SAMSUNG` is blocked.

### Final Rule (`YouTubeInnerTube.resolveViaV8`)
Always try fast no-PO-token TV clients first when signed in, both off-VPN and on VPN:

```text
TV_SAMSUNG → TV_API → WEB_CREATOR → MWEB → WEB_REMIX
```

Protected by three safeguards:
1. **`≥ 720p` HD Guard:** A signed-in `TV_SAMSUNG` / `TV_API` response is accepted immediately only if `maxHeight >= 720`. If it returns only `< 720p` (e.g. a 360p cap), it is saved as `lowResTvFallback` and `WEB_CREATOR` / `MWEB` / `WEB_REMIX` get a chance to return HD.
2. **Low-Res Fallback Preserved:** If no later client beats `lowResTvFallback` (e.g. a legitimately old 360p/480p video), `lowResTvFallback` is returned cleanly before HLS fallback.
3. **Per-Network Stickiness (`preferredV8Client`):** On a strict/flagged VPN exit where `TV_SAMSUNG` fails or caps `< 720p` and `WEB_CREATOR` wins, `preferredV8Client` promotes `WEB_CREATOR` to #1 for the rest of that `networkGeneration`.

> Note: `config/yt-runtime.json` stays backward-compatible — `resolveViaV8()` promotes `TV_SAMSUNG` / `TV_API` ahead of the remaining entries in `signedInV8Order` so older cached configs also benefit immediately.

---

## 2. Cold-Start First-Video Optimizations

Eliminated cold-start stalls between opening `YouTubeActivity` and playing video #1:

- **Silent post-first-frame pre-warming (`YouTubeActivity.onCreate`):**
  - `YouTubeJsSolver.prewarmInBackground()` (native V8 `base.js` cipher/`n` solver)
  - `YouTubePlaybackService.prewarmMediaCacheAsync()` (opens SQLite-backed `SimpleCache` off the main thread)
  - `YouTubePlaybackService.prewarmService()` (initializes idle `ExoPlayer` + `MediaSession` with no notification / no audio focus)
  - `YouTubeSessionConfig.prewarmInBackground()` (daemon thread `ytcfg` fetch when signed in)
  - `YouTubePoTokenProvider.prewarmInBackground()` (only when `ZapTuneApp.isVpnActive` is `true`, keeping BotGuard WebView RAM free off-VPN)
- **Lazy auth headers (`YouTubeInnerTube.resolveStreams`):** `authHeaders` is `by lazy`, so anonymous Step 1 (`VISIONOS` / `ANDROID_VR`) avoids WebView `CookieManager` IPC and `cookies.txt` disk reads.
- **No main-thread watch-history I/O (`YouTubePlaybackService`):** `getSavedPosition()` runs inside `ioExecutor`, and `recordHistory()` runs asynchronously *after* `prepareStream()` begins.
- **Snappier first frame:** `bufferForPlaybackMs = 300 ms` (`bufferForPlaybackAfterRebufferMs` remains `1500 ms`).

---

## 3. Live Stream Invariants (Do Not Regress)

- **Never wrap `HlsMediaSource` in `CacheDataSource` / `SimpleCache`:** `SimpleCache` keys by URI and ignores HTTP `no-cache` headers, freezing live `.m3u8` playlists on disk after the first poll and causing `PlaylistStuckException` loops every ~15–20 seconds (even off-VPN). Both `HLS_VARIANT` and `HLS_MASTER` must pass `chunkedFactory` directly.
- **Never feed live DASH URLs into `ProgressiveMediaSource`:** Formats containing `source=yt_live_broadcast`, `source=yt_premiere_broadcast`, `live=1`, or `noclen=1` hang until `BUFFER_TIMEOUT` (e.g. `TV_SAMSUNG/ADAPTIVE_MERGE: BUFFER_TIMEOUT`). Route live streams straight to HLS at the live edge (`setMediaSource(src)` at `1.0x`), and handle `ERROR_CODE_BEHIND_LIVE_WINDOW` with `seekToDefaultPosition()` + `prepare()`.
