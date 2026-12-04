# Target Source Behavior Evidence

This document records verified external-system observations for Kura v1 target sites, obtained via read-only plain HTTP GET probes (no login automation, no anti-bot bypass).

- **Observation Timestamp:** `2026-11-27T15:51:01.717464+08:00`
- **Probe Script:** `docs/evidence/probes/probe_sources.py`
- **Command:** `python3 docs/evidence/probes/probe_sources.py`
- **Client Environment:** macOS Python `urllib.request`, Android Chrome Mobile `User-Agent`, no pre-seeded cookies or session tokens.

---

## 1. PTT Beauty (`https://www.ptt.cc/bbs/Beauty/index.html`)

### Observed Results
- **Board index (`no-cookie` & `over18=1`):** Both returned `HTTP 200`, `18` article links, previous page link `/bbs/Beauty/index4001.html`.
- **Image host distribution across first 10 posts:**
  - `pbs.twimg.com`: 124
  - `i.meee.com.tw`: 77
  - `i.mopix.cc`: 39
  - `i.imgur.com`: 32
  - `imgur.com`: 2
- **Referer sensitivity:**
  - `i.imgur.com`: `HTTP 200 (image/jpeg)` without `Referer`; `HTTP 403` when `Referer: https://www.ptt.cc/` is sent.
  - `i.meee.com.tw`: `HTTP 200 (image/jpeg)` both with and without `Referer: https://www.ptt.cc/`.
  - `i.mopix.cc`: `HTTP 200 (image/jpeg)` both with and without `Referer: https://www.ptt.cc/`.

### Established vs Unverified
- **Established:** Public board list and post HTML are readable via plain HTTP GET; `i.imgur.com` rejects `Referer: https://www.ptt.cc/` with `403`, so `:core:media-resolver` / `:core:network` MUST strip `Referer` for `imgur.com` hosts.
- **Unverified / Recheck conditions:** `over18=1` gate was not triggered in this run, though PTT may re-enable it; `:source:ptt` uses the user’s shared cookie jar and handles `/ask/over18` redirects.

---

## 2. JKF (`https://jkforum.net/`) — 經典美圖 (`1140`) & 清涼寫真 (`234`)

### Observed Results
- **Frontend architecture:** JKF now serves a **Nuxt 3** SPA + `/api/jkf-forum/v1/` JSON endpoints (legacy `/p/forum.php` returns `HTTP 404`).
- **Board metadata (`GET /api/jkf-forum/v1/Board/1140` & `234`):** Both return `HTTP 200` JSON (`adultConfirmType: 1`, `isAdult: true`).
- **Article list (`GET /api/jkf-forum/v1/Article/{boardId}?Paging.Limit=3&Paging.Offset=0`):** Both `1140` and `234` return `HTTP 200` JSON (`articles_returned=3`).
- **Article detail (`GET /api/jkf-forum/v1/Article/{boardId}/{articleId}`):**
  - `1140/799508782611835` → `HTTP 403` (`{"code": "403000", "message": "Forbidden."}`)
  - `234/799680923424125` → `HTTP 403` (`{"code": "403000", "message": "Forbidden."}`)

### Counted gallery check (2026-11-28)

The public list for board 234 advertised 78 images and zero videos for thread 799871544866557. A normal GET of the linked document returned HTTP 200 with three initial HTML image elements. The detail API returned HTTP 403 in the unauthenticated probe. In a fresh browser the publicly rendered article contained 77 distinct image elements inside its editor body, all with relative src attributes. Many had no currentSrc yet because they were lazy-loaded. The document itself had no vertical scroll range, while its inner scroller extended beyond 57,000 pixels. In the same DOM the previous extractor returned 24 URLs. The article-scoped extractor returned all 77 in order, and all 77 images decoded during ordinary browser scrolling. The Android reader also reported 77. The public list and rendered article differ by one image. Keep site verification separate from gallery completeness.

A follow-up on board 234 compared the public list with unique first-post DOM
image URLs for six threads. List/body counts were 18/17 (796125403231236),
78/77, 98/97, 32/31, 15/14, and 16/15. The designated cover was present
in every body. The list's preview repeated the cover in some cases only.
The server's counting formula is undocumented. Use the rendered body's
unique media URLs for the observed count and keep the list count as a hint.

### Established vs Unverified
- **Established:** JKF board metadata and article lists are publicly readable via JSON API, while article details on adult boards `1140` and `234` return `HTTP 403` without an authenticated/age-verified session.
- **Unverified:** Exact detail JSON schema and image attachment URLs/Referer rules once a user completes verification in the in-app WebView (to be verified when implementing `:source:jkf`).

---

## 3. Dcard Sex (`https://www.dcard.tw/f/sex`)

### Observed Results
- `GET https://www.dcard.tw/f/sex` → `HTTP 403` (`server: cloudflare`)
- `GET https://www.dcard.tw/service/api/v2/forums/sex/posts?limit=5` → `HTTP 403` (`server: cloudflare`)

### Established vs Unverified
- **Established:** Direct non-browser HTTP requests are rejected at Cloudflare with `HTTP 403`.
- **Architectural consequence:** `:source:dcard` MUST rely on user-driven WebView verification and a WebView-backed fetcher / session rather than direct OkHttp calls.

## 5. Everia (`everia.club`)
- **Probed:** `https://everia.club/` and sample multi-page post (`HTTP 200`, no Cloudflare).
- **List HTML:** 30 `div.rt-grid-item` cards (`data-id`, `h3.entry-title a[href]`, `div.rt-img-holder img[src]`), pagination via `/page/{n}/`.
- **Detail HTML:** `figure.wp-block-image img` (plus `div.entry-content img`) and multi-page links in `div.page-links a.post-page-numbers[href]`. Image CDN (`remu.airibox.top` etc.) returns `HTTP 200` (`image/webp`) with no Referer required.

## 6. Buondua (`buondua.com`)
- **Probed:** `https://buondua.com/` and sample multi-page album (`HTTP 200`, no Cloudflare).
- **List HTML:** `div.items-row[data-id]`, `div.page-header h2 a.item-link`, `div.item-thumb img[src]`; pagination via `/?start={offset}` (step 20).
- **Detail HTML:** `img[src]` on `i2.buondua.com` (direct `HTTP 200`, no Referer required; query-signed `.jpeg` URLs), multi-page album links via `?page={n}`.

## 7. v2ph (`v2ph.com`)
- **Probed:** `https://www.v2ph.com/` and `https://www.v2ph.com/category/all` (`HTTP 403`, `server=cloudflare`, `cf-mitigated=challenge`).
- **Strategy:** Routes both list and album detail through `BrowserPageFetcher` (`AndroidWebViewBrowserFetcher`). Surfaces `FetchFailure.VerificationRequired` when Cloudflare challenge is detected so the user can clear it in Kura's built-in `WebView` (`CookieManager`-backed), and marks extracted album photos `fetchViaBrowser = true` so images load through `WebViewCoilFetcherFactory` in the same browser session.

## 8. CosplayTele (`cosplaytele.com`)
- **Probed:** `https://cosplaytele.com/` and `https://cosplaytele.com/castorice-4/` (`HTTP 200`, no Cloudflare).
- **List HTML:** `div.post-item` cards with `div.box-image a[href]` / `div.box-text a`, cover `div.box-image img[src]`, pagination via `/page/{n}/`.
- **Detail HTML:** `div.entry-content img` (`wp-content/uploads/*.webp`, `HTTP 200` with no Referer required).

## 9. 4KHD (`4khd.com`)
- **Probed:** `https://www.4khd.com/` and sample multi-page post (`HTTP 200`, no Cloudflare).
- **List HTML:** `li.hentry` / `article` cards with `figure.wp-block-post-featured-image a[href]` (`/content/...html`) and cover `img[src]` (`i0.wp.com/pic.4khd.com/...`), pagination via `/page/{n}`.
- **Detail HTML:** Content images on `i0.wp.com/pic.4khd.com` (`HTTP 200` with no Referer required), multi-page albums via `/content/...html/2`, `/3`, etc.

## 10. MissKon (`misskon.com`)
- **Probed:** `https://misskon.com/` and sample multi-page album (`HTTP 200`, no Cloudflare).
- **List HTML:** `article.item-list` / `article` cards with `h2.post-box-title a[href]` (titles include `(N photos)` hint) and `div.post-thumbnail img` (uses inline SVG `src` placeholder, so `data-src` / `data-lazy-src` must take priority), pagination via `/page/{n}/`.
- **Detail HTML:** `div.entry img` (`data-src` on `kul.misskon.com`, `HTTP 200` WebP with no Referer required), multi-page albums via `a.post-page-numbers[href]` (`/2/`, `/3/`, etc.).

## 11. EliteBabes (`elitebabes.com`)
- **Probed:** `https://www.elitebabes.com/archive/` and sample gallery (`HTTP 200`, no Cloudflare).
- **List HTML:** `ul.list-gallery li` cards with `figure a[href]` (excluding `/tag/`, `/model/`, `/site/`, `/leaderboard/`) and cover `img[srcset]` (`cdn.elitebabes.com`), pagination via `/archive/page/{n}/`.
- **Detail HTML:** `ul.list-gallery li a[href]` pointing directly to full-res JPEGs on `cdn.elitebabes.com` (`HTTP 200` with no Referer required).

## 12. PornPics (`pornpics.com`)
- **Probed:** `https://www.pornpics.com/japanese/`, `?limit=20&offset=20`, and sample gallery (`HTTP 200`, no Cloudflare).
- **List HTML / JSON:** Page 1 (`offset=0`) uses SSR `ul#tiles li a.rel-link[href*=/galleries/]` with `img[data-src]` / `img[src]` and `img[alt]`; subsequent pages (`offset > 0`) return JSON arrays via `/japanese/?limit=20&offset={offset}` (`g_url`, `desc`, `t_url_460`, `gid`).
- **Detail HTML:** `a[href*="cdni.pornpics.com/1280/"]` full-res JPEGs (`HTTP 200` with no Referer required).

### Reported album and Android TLS check (2026-11-28)

The read-only probe returned HTTP 403 with `Cf-Mitigated: challenge` for
`https://www.v2ph.com/album/ax58xm4z.html?page=5`. This identifies the
album path and page parameter. The challenge did not expose gallery markup
or authenticated pagination. Only follow links supplied by the rendered
document, within the same album, and exclude linked recommendation covers.

The CosplayTele Castorice article returned HTTP 200 and used cosplaytele.com
for its images. OpenSSL verified the host's WE1 / GTS Root R4 chain on the
test connection. The API 36 app displayed the board. A device reported a
certificate-path validation failure; its peer chain remains unknown.

Authorized inspection in signed-in Chrome Stable showed the reported fifth
page had an explicit upgrade link (`from=album_vip`), zero album photos,
four related cards and no album pagination. A linked readable album used
a hyphenated slug, ten `.photos-list img.album-photo` elements with ordinary
HTTPS src attributes and a `.pagination` containing links to pages 2, 3,
4 and 20. Some photos are smaller site-provided previews. Read exactly
the displayed sources. Recommendation cards have separate markup.

The former board route /category/all renders the site's not-found heading with
16 unrelated album suggestions even in a signed-in session. The root page
has distinct featured and latest sections with 24 unique album links.
It showed no next-page link.

### Feed covers (2026-11-28)

Both JKF list endpoints returned ten records with positive numeric `cover`
values and `coverType: 1`. The first published cover on each board returned
HTTP 200 at /attachment/{cover} (WebP on 234, JPEG on 1140) without a
Referer. Use this field independently of gridImageId and article media order.
PTT's board entries provide text and article links. Its reader can supply a
first image when a listing has none. Dcard's existing media adapter models
both thumbnail and original URLs; live Dcard verification remains gated.

Everia, Buondua, CosplayTele, 4KHD, MissKon, EliteBabes and PornPics use the
card or JSON fields documented above. V2PH home links wrap card images.
Keep each source's URL and transport when a listing already supplied a cover.

Each of the 24 V2PH home album cover links was inside a .card with its own
.album-photos .badge containing a decimal count followed by P. This count
can be displayed alongside its cover without opening any album.

### Board pagination (2026-11-28)

The HTTP probe returned 200 for page 2 on Everia, 4KHD, MissKon, CosplayTele
and EliteBabes, Buondua at start 20, PornPics at offset 20 (JSON array), and
JKF board 234 at offset 10 (JSON object). Dcard returned 403 before pagination.
V2PH also returned 403 to the plain probe. In Chrome Stable, the rendered home
navigation exposed six country directories. The China directory linked to page
2, which contained 22 cards and linked onward to page 3. Album cards group a
media-cover link and a separate title link to the same album. Directory links
and page links are in navigation outside those cards. The home page exposes
24 albums without a global next-page link. Keep the home feed terminal. The regional directories are separate lists.

On 4KHD, a successful HTTP status alone does not establish the list cursor.
The home WordPress query block linked to `?query-3-page=2`. Its first article
differed from the home page, and its numbered pager included
`?query-3-page=3&cst`. The previous adapter looked for a path marker absent
from the home pager.

The V2PH home navigation exposed 12 distinct topic directories and six
country/region directories. A plain HTTP request for the magazine directory
returned 403. In Chrome Stable it displayed 16 album cards and a link to
the same directory with page=2. The China directory on page 2 included 16
album cards among 22 cards; other cards linked to profiles. A directory's
pager is independent of the home page and of every other directory.

The public PTT Beauty board probe returned 20 links. In article
M.1795785010.A.77E, a standalone double-hyphen line separated the body from
the footer. Trim the DOM at that line or the station footer before collecting
image URLs; push containers are separate nodes. Inline double hyphens remain prose.

On 2026-11-28 the public HTTP probe for the supplied V2PH album, page 5,
returned HTTP 403 with a Cloudflare challenge. It did not provide the daily
quota message. In Chrome Stable the same album page displayed a sign-in form.
Neither observation establishes quota exhaustion. An empty or unexpected album
page offers inspection of that exact page in WebView, preserving earlier photos.

### JKF list pagination (2026-11-29, Asia/Taipei)

Using the repository probe's HTTP client with the app's limit of 20, both boards
(234 and 1140) returned HTTP 200 and 20 articles at offsets 0 and 20. Each
sampled entry supplied an image count and attachment cover. This did not
reproduce the reported 429 while scrolling. The retry behavior is tested with
a controlled 429 response instead of generating traffic to exhaust a live limit.

### JKF Look article links

The public Look component constructs its article link using the returned article ID and
boardConfig.adultConfirmType (positive values use the /p prefix). For Look ID
780675001772896, ArticleThread returned the same ID, board 1140, adultConfirmType 1,
and image cover type 1. The corresponding URL is /p/thread-780675001772896-1-1.html.
A 200 response to a forum page alone also occurs with the site shell.

### JKF board directory and Dcard responses (December 4, 2026)

Using the probe's plain GET helper, all 14 supplied web links and board metadata
endpoints returned HTTP 200. With a limit of two, every article board returned
two records. The metadata supplied the following titles and routes.

| Board IDs | Board titles in the same order | Article route |
| --- | --- | --- |
| 234, 603, 525, 661, 1140, 1411, 1399 | 清涼寫真, 絲襪美腿, 性感激情, 歐美寫真, 經典美圖, AI寫真, 情色卡漫 | Adult confirmation type 1, `/p/thread-…` |
| 520, 393, 522, 574, 587, 640 | IG推特美女, 亞洲精選美女, 全球精選美女, 亞洲素人美女, 亞洲ShowGirl, 亞洲Coser | Adult confirmation type 0, `/thread-…` |

[美女牆 metadata](https://jkforum.net/api/jkf-forum/v1/Board/573) reported zero
articles and seven child boards, including the six image boards above and video
board 610. Its article endpoint returned an empty page at offsets starting at
zero. Kura's directory opens the six requested image boards by their own IDs.

One article from board 520 returned HTTP 200 at its public thread URL and 404
when the same path included the adult section prefix. A directory entry must
retain its child board ID and route when opened or archived.

The Dcard board page and the public list API both returned HTTP 403 from
Cloudflare on this network. This probe did not reproduce a live 429 or
establish the outcome in a user's browser session.

In a fresh Chromium session, the board 520 sample (thread 802291943701547)
contained no images in its editor after rendering. Its sibling grid inside
`.thread-content` showed five numbered attachment URLs. Clicking the first
preview opened `/look/802291943701547`; the page requested
`/api/jkf-forum/v1/ArticleThread/802291943701547` and showed the first of the
same attachments. The public response reported presentation mode 1, price and
read permission zero, and 14 image attachments referenced by numeric image
tags in the article. Samples from the other five child boards used mode 0.
The rendered editor remains the source for inline galleries.

### Dcard rate-limit documents

On December 4, 2026, a single request to the Dcard board with
`probe_sources.py`'s `fetch` returned HTTP 403, `cf-mitigated: challenge`,
and no 1015 marker. A user reported seeing error 1015. Cloudflare describes
this as a temporary rate limit and warns that repeated retries can extend
the block. The live probe did not establish the status, duration or response
headers of the user's block. Android WebView tests use a local server to
exercise error documents and distinguish them from ordinary verification and
article content.
[Cloudflare error 1015](https://developers.cloudflare.com/support/troubleshooting/http-status-codes/cloudflare-1xxx-errors/error-1015/)

### Reader image reports (December 2026)

Using the repository probe's plain GET on the supplied
[MissKon album](https://misskon.com/123150-son-ye-eun-yeeun-hacker-b-94-photos/)
and its two numbered pages returned HTTP 200. Pages 2 and 3 both place the
same `https://misskon.com/media/2024/06/dlp1.gif` immediately after the
page-number links inside the entry. The gallery photos use different URLs.
Filter this navigation asset by host and path.

The supplied [4KHD article](https://www.4khd.com/content/04/yeonyu-azur-lane-cosplay.html)
returned HTTP 200. Its first page contained 20 article images and nine
recommendation thumbnails outside the entry, with seven further page links.
The first and tenth article image URLs returned JPEG to a generic GET and WebP
with an image Accept header and the site origin as Referer. The twentieth also
produced an HTTP 429 response with a short text body despite an image content
type on the generic request. A successful document response does not establish
that every image loaded. Keep article extraction within the entry and surface
upstream failures on the affected image. A separate GET for the first image
with the supported image Accept types alone returned HTTP 200 and WebP bytes.
