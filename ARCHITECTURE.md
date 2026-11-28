# Kura architecture

## Source registration and verification

`KuraApplication` owns the shared HTTP client, Coil image loader, Room database and prefetcher. The app's `KuraSources.kt` registers the adapters in default display order. Two JKF registrations use separate board IDs. `:source:api` owns the ordered registry, its caching wrapper, and the browser fetch interfaces. Duplicate site IDs are rejected at registration. The feed and reader use the registry to select a source.

Each adapter owns its site's pagination, parsing and verification detection. OkHttp shares the WebView cookie store through `AndroidCookieJar`. When a source returns `VerificationRequired`, the user can open the verification activity, complete the site's prompt and retry. The app stores the PTT filter, site order and viewer direction in shared preferences.

## Browsing and offline storage

- `:feature:feed` loads boards and schedules nearby post prefetches. `:feature:reader` presents the gallery and fullscreen viewer. `:core:prefetch` schedules media requests under the current network policy.
- Coil uses a memory cache capped at 22% of heap and a configurable image disk cache (512 MiB by default) shared by HTTP and browser image fetching. Parsed post details have a separate disk store in the app cache. Android may evict cache files.
- `:core:download` uses WorkManager to write archived media into app-private files. Room records each item, its reading position and its download status. The reader resolves archived files before requesting remote images.
- `:feature:vault` can reopen an archive, retry downloads, or export completed media. CBZ export uses the Storage Access Framework and preserves the stored reading order.

## Diagnostics

Run Android Lint from the root to include library manifests. To trace WebView extraction on a connected test device, run `adb logcat -s KuraBrowserFetcher:D`. This tag reports timing limits, verification outcomes and image counts. Its messages omit page URLs, extracted image URLs and page text.

## Product boundaries

The app owns persisted reading preferences. The feed and reader observe default-network eligibility. The image cache drains active handles before reopening its Coil journal with a new size limit. Room defines bookmark and history tables, but the app has no bookmark or history screen. The repository has no app-specific baseline profile generator. Release builds can package profiles supplied by dependencies. The app uses manual dependency wiring and source-specific pagination.
