# Kura (`com.vdustr.kura`)

## Product Identity
- **Platform:** `android` (Native Kotlin + Jetpack Compose + Material 3)
- **License:** Apache-2.0
- **Job:** A speed- and experience-first multi-site visual reader for Taiwanese image-heavy forums, with smart prefetching and offline batch archiving ("蔵 / Kura").

## Target Users & Context
- Users browsing image-heavy forum boards on Android who want zero-jank scrolling, instant image preloading, consistent gallery-to-fullscreen viewing, and private offline batch archiving without cluttering the system photo gallery.

## v1 Supported Sources
1. **PTT 表特 (`ptt.cc/bbs/Beauty`)**
2. **JKF 經典美圖 (`jkforum.net`, board `1140`)**
3. **JKF 清涼寫真 (`jkforum.net`, board `234`)**
4. **Dcard 西斯 (`dcard.tw/f/sex`)**

## Surface Modes
- **Operate Mode** (Feed, Board Switcher, Offline Vault, Download Queue, Settings): Prioritize scanability, fast switching, clear status indicators, and predictable Android navigation.
- **Experience Mode** (Article Gallery, Fullscreen Viewer): Let imagery lead from the first viewport; chrome recedes into dark, low-contrast controls that auto-hide on single tap.

## Hard Boundaries & Non-Goals
- **No built-in login system:** Kura never collects, stores, or automates user credentials.
- **No anti-bot / CAPTCHA / Cloudflare bypass:** When a site requires age confirmation, Cloudflare clearance, or member sign-in, Kura surfaces a clear verification prompt and opens an in-app `WebView` backed by `android.webkit.CookieManager` so the user can complete verification themselves.
- **Private by default:** Cached and archived media live in app-private storage (`.nomedia`), never polluting the device's system gallery unless the user explicitly exports via SAF ZIP/CBZ or MediaStore.
