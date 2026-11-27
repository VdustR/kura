#!/usr/bin/env python3
"""Minimal read-only HTTP probes for Kura v1 target sites.

Performs plain HTTP GET requests only (no login automation, no anti-bot bypass).
Records observable HTTP status codes, headers, and public payload structure.
"""

from __future__ import annotations

import json
import re
import urllib.error
import urllib.request
from datetime import datetime, timezone

UA = (
    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 "
    "Chrome/131.0.0.0 Mobile Safari/537.36"
)


def fetch(
    url: str,
    headers: dict[str, str] | None = None,
    limit: int = 300_000,
) -> tuple[int, str, dict[str, str], bytes]:
    h = {"User-Agent": UA}
    if headers:
        h.update(headers)
    req = urllib.request.Request(url, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            return resp.status, resp.geturl(), dict(resp.headers), resp.read(limit)
    except urllib.error.HTTPError as err:
        return err.code, url, dict(err.headers), err.read(4096)
    except Exception as err:  # noqa: BLE001
        return -1, url, {}, f"{type(err).__name__}: {err}".encode()


def probe_ptt_beauty() -> None:
    print("=== 1. PTT Beauty ===")
    for label, hdr in [("no-cookie", {}), ("over18=1", {"Cookie": "over18=1"})]:
        st, final_u, _, data = fetch("https://www.ptt.cc/bbs/Beauty/index.html", hdr)
        html = data.decode("utf-8", "replace")
        links = re.findall(r'href="(/bbs/Beauty/M\.[^"]+\.html)"', html)
        prev_link = re.search(r'href="(/bbs/Beauty/index\d+\.html)"[^>]*>&lsaquo;\s*上頁', html)
        print(
            f"  [{label}] HTTP {st} | final={final_u} | "
            f"articles={len(links)} | prev={prev_link.group(1) if prev_link else 'N/A'}"
        )

    st, _, _, data = fetch("https://www.ptt.cc/bbs/Beauty/index.html", {"Cookie": "over18=1"})
    html = data.decode("utf-8", "replace")
    links = re.findall(r'href="(/bbs/Beauty/M\.[^"]+\.html)"', html)
    hosts: dict[str, int] = {}
    samples: dict[str, str] = {}
    for link in links[:10]:
        s2, _, _, d2 = fetch("https://www.ptt.cc" + link, {"Cookie": "over18=1"})
        if s2 != 200:
            continue
        h2 = d2.decode("utf-8", "replace")
        for host, path in re.findall(r'https?://([a-zA-Z0-9.-]+)(/[^\s"<>]+)', h2):
            hl = host.lower()
            if any(k in hl for k in ["imgur", "meee", "mopix", "ibb", "postimg", "twimg"]):
                hosts[hl] = hosts.get(hl, 0) + 1
                samples.setdefault(hl, f"https://{host}{path}")

    print(f"  [hosts in first 10 posts] {hosts}")
    for host in ("i.imgur.com", "i.meee.com.tw", "i.mopix.cc"):
        url = samples.get(host)
        if not url:
            continue
        s_nr, _, h_nr, _ = fetch(url, limit=1024)
        s_pr, _, h_pr, _ = fetch(url, {"Referer": "https://www.ptt.cc/"}, limit=1024)
        print(
            f"  [referer check {host}] no-ref={s_nr} ({h_nr.get('Content-Type')}) | "
            f"ptt-ref={s_pr} ({h_pr.get('Content-Type')})"
        )


def probe_jkf() -> None:
    print("\n=== 2. JKF (1140 經典美圖, 234 清涼寫真) ===")
    for bid, name in [(1140, "經典美圖"), (234, "清涼寫真")]:
        st_b, _, _, d_b = fetch(
            f"https://jkforum.net/api/jkf-forum/v1/Board/{bid}",
            {"Accept": "application/json"},
        )
        print(f"  [Board/{bid} {name}] HTTP {st_b}")
        st_l, _, _, d_l = fetch(
            f"https://jkforum.net/api/jkf-forum/v1/Article/{bid}?Paging.Limit=3&Paging.Offset=0",
            {"Accept": "application/json"},
        )
        print(f"  [Article/{bid} list] HTTP {st_l}")
        if st_l == 200:
            payload = json.loads(d_l.decode("utf-8", "replace"))
            articles = payload.get("content", {}).get("articles", [])
            print(f"    articles_returned={len(articles)}")
            if articles:
                aid = articles[0].get("id")
                st_d, _, _, d_d = fetch(
                    f"https://jkforum.net/api/jkf-forum/v1/Article/{bid}/{aid}",
                    {"Accept": "application/json"},
                )
                print(
                    f"  [Article/{bid}/{aid} detail] HTTP {st_d} | "
                    f"body={d_d.decode('utf-8', 'replace')[:140]}"
                )


def probe_dcard() -> None:
    print("\n=== 3. Dcard Sex ===")
    for label, url in [
        ("web", "https://www.dcard.tw/f/sex"),
        ("api-v2", "https://www.dcard.tw/service/api/v2/forums/sex/posts?limit=5"),
    ]:
        st, _, hdr, _ = fetch(url)
        print(
            f"  [{label}] HTTP {st} | server={hdr.get('Server')} | "
            f"cf-mitigated={hdr.get('cf-mitigated')}"
        )


if __name__ == "__main__":
    print(f"Observed at: {datetime.now(timezone.utc).astimezone().isoformat()}")
    probe_ptt_beauty()
    probe_jkf()
    probe_dcard()
