# Kura Design Contract (`DESIGN.md`)

## 1. Visual Direction & Tokens
- **Canvas:** AMOLED-friendly dark reading surfaces by default:
  - Background: `#0B0C0E`
  - Surface / Card: `#14161A`
  - Elevated / Sheet: `#1C1F26`
  - Primary Text: `#F2F4F8`
  - Secondary Text: `#9AA3B2`
  - Subtle Divider / Hairline: `#252932`
- **Accent:** Material 3 Dynamic Color on Android 12+, falling back to cool slate-blue (`#7AA2F7`) on older devices.
- **Typography:** System Roboto / Noto Sans TC, tabular numbers (`fontFeatureSettings = "tnum"`) for image indices (`12 / 48`), download progress, and cache sizes.
- **Chrome Restraint:** Avoid decorative gradients, heavy drop shadows, or persistent floating clutter over images.

## 2. Gallery ↔ Viewer Consistency Contract
The Article Gallery and Fullscreen Viewer MUST behave as one continuous surface:

1. **Dual-View Gallery:**
   - Default to **Vertical Waterfall** (full-width edge-to-edge or minimal 4dp gutter, preserving natural aspect ratio) for effortless one-handed scrolling.
   - 1-tap toggle in the top bar switches to **2–3 Column Thumbnail Grid** for rapid overview and jumping.
2. **Shared Element Transition & Scroll Synchronization:**
   - Tapping any item in Gallery launches Fullscreen `HorizontalPager` Viewer via Compose Shared Element Transition (`SharedTransitionLayout`).
   - Swiping through items in Viewer (e.g., item 3 → item 21) and dismissing (pull-down or system Back) **must** scroll the Gallery to item 21 and animate back into item 21's bounds.
3. **Zero Black Flash & OOM Prevention:**
   - Gallery and Viewer share the exact same `MediaItem` state and Coil 3 `MemoryCache.Key`.
   - Viewer renders the already-decoded Gallery bitmap immediately as placeholder while **Telephoto** (`ZoomableAsyncImage`) progressively activates tile-based region decoding for full-resolution pan/zoom.
4. **Unified Gesture & Control Grammar:**
   - **Single tap** in Viewer toggles immersive chrome (top bar with `index / total`, bottom action bar).
   - **Double tap / Pinch** zooms; **Vertical drag** (when unzoomed) dismisses back to Gallery with velocity-aware backdrop fade.
   - **Consistent Action Icons & States:** Loading indicator, Cached badge, Saved-to-Vault badge, Per-item Retry button (on 403/404/timeout), Pack-All / Download, and Open-in-WebView use identical iconography and state semantics across Gallery and Viewer.

## 3. Required Edge & Error States
- **Loading:** Aspect-ratio-aware shimmer/skeleton placeholders (avoid layout jumps when image dimensions are known).
- **Per-Item Image Failure (e.g., 403/404/timeout):** Non-blocking inline error card with host/status hint and 1-tap individual retry; never crash or abort the whole article.
- **Verification Required (403 / Cloudflare / 18+ gate):** Clear inline banner or empty-state card explaining why the site blocked direct fetch, with a single primary CTA: **"使用內建瀏覽器驗證 (Verify in WebView)"**. Returning from WebView automatically refreshes the failed request.
- **Offline / Vault Mode:** Archived posts load deterministically from L3 Vault (`filesDir`) with an explicit "離線封存 (Offline)" chip and zero network dependency.
