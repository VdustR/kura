# Kura System Architecture (`ARCHITECTURE.md`)

## 1. High-Level Principles
1. **Strict Source Isolation:** Core UI, prefetcher, cache, and downloader only depend on `:core:model` and `:source:api` (`SiteSource`). Site-specific HTML/API quirks stay inside `:source:<site>`.
2. **User-Driven Session Sharing:** `android.webkit.CookieManager` is the single source of truth for cookies and clearance tokens (`cf_clearance`, `over18`, member sessions). OkHttp reads/writes it via `AndroidCookieJar`. Sites requiring strict browser TLS fingerprints (e.g., Dcard) use a `WebViewFetcher` fallback.
3. **Zero Duplicate Downloads:** A 3-tier media pipeline ensures images fetched during browsing or prefetching are reused across Gallery, Viewer, and Offline Vault.

## 2. Module Dependency Graph

```text
app/                      # Navigation, Hilt DI graph, baseline profile
feature/
  ├── feed/               # Site/board switcher, post list (Paging 3), verification banner
  ├── reader/             # Gallery (waterfall/grid) + Fullscreen Viewer (Telephoto + Media3)
  ├── vault/              # Offline archive browser, download queue, SAF ZIP/CBZ & MediaStore export
  └── settings/           # Cache limits, prefetch policy (Wi-Fi/cellular), privacy lock
source/
  ├── api/                # SiteSource interface & capability descriptors
  ├── ptt/                # PTT Beauty HTML adapter (OkHttp + Jsoup)
  ├── jkf/                # JKF Nuxt/API adapter (boards 1140, 234 + WebView session)
  └── dcard/              # Dcard Sex adapter (WebView verification + WebViewFetcher)
core/
  ├── model/              # SiteId, Board, PostSummary, PostDetail, MediaItem, FetchFailure
  ├── media-resolver/     # Shared host normalization (Imgur Referer stripping, meee, mopix, twimg)
  ├── network/            # OkHttpClient, AndroidCookieJar, per-host RateLimiter, WebViewVerification
  ├── database/           # Room DB (bookmarks, read history, download tasks/items)
  ├── prefetch/           # Windowed SmartPrefetcher with scroll cancellation
  └── download/           # WorkManager per-item downloader + streaming ZIP/MediaStore exporter
```

## 3. Core Engines

### A. 3-Tier Media Storage
- **L1 Memory Cache (Coil 3):** ~20–25% of app heap for instant Gallery ↔ Viewer transitions.
- **L2 Disk Cache (Coil 3 LRU):** Configurable cap (e.g. 1–2 GB) in app `cacheDir`. Prefetcher writes here.
- **L3 Offline Vault:** Permanent user-archived posts in app-private `filesDir/vault/<site>/<postId>/` with `.nomedia`. Reader resolves L3 → L2 → Network.

### B. Smart Prefetcher
- **Feed Stage:** When list scrolling settles, prefetch `PostDetail` metadata + cover thumbnail for the next 2–3 items.
- **Reader Stage:** Prefetch `current + 1 .. current + 4` full-resolution media items into Coil Disk Cache.
- **Cancellation & Rate Limiting:** Scrolling past items cancels in-flight prefetch jobs immediately so the visible viewport gets full bandwidth. Per-host rate limiters prevent triggering 429/403 on image hosts.

### C. Per-Item Download & Streaming Export
- Room tracks `DownloadTaskEntity` (post-level) and `DownloadItemEntity` (media-level: `Queued | Downloading | Completed | Failed`).
- Failed items can be retried individually without re-downloading completed images.
- Exports stream directly through `ZipOutputStream` over Android SAF (`ACTION_CREATE_DOCUMENT`) for `.zip`/`.cbz`, or via `MediaStore` to Pictures/Kura.
