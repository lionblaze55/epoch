#!/usr/bin/env python3
"""Update the website in docs/, which GitHub Pages serves from the main branch.

docs/index.html is the page itself and is edited by hand. This script only:

- rebuilds the browser version (web/build.mjs) into docs/app/index.html, so "Open in your
  browser" always runs the current code,
- updates the version (from versionName in android/app/build.gradle.kts) and the APK size
  (from epoch.apk in the latest GitHub release) in the page's data-release and data-version
  spans. If the release can't be reached (offline, or before the first release), the size is
  left out,
- checks that every image the page uses exists,
- builds the wiki pages from docs/wiki/*.md (tools/build_wiki.py).

    python3 tools/build_site.py           # then open docs/index.html

The Website workflow runs it after every release and commits any change.
"""
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_wiki  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
DOCS = ROOT / "docs"
REPO = os.environ.get("GITHUB_REPOSITORY", "lionblaze55/epoch")


def version() -> str:
    gradle = (ROOT / "android/app/build.gradle.kts").read_text()
    m = re.search(r'versionName\s*=\s*"([^"]+)"', gradle)
    if not m:
        raise SystemExit("versionName not found in android/app/build.gradle.kts")
    return m.group(1)


def apk_size() -> str | None:
    req = urllib.request.Request(f"https://api.github.com/repos/{REPO}/releases/latest",
                                 headers={"Accept": "application/vnd.github+json"})
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            assets = json.load(r).get("assets", [])
    except Exception as e:  # offline, rate-limited, no release yet
        print(f"APK size unavailable ({e}); leaving it out")
        return None
    for a in assets:
        if a.get("name") == "epoch.apk":
            return f"{a['size'] / 1_000_000:.1f} MB"
    return None


def main():
    # The browser version, as one self-contained page.
    subprocess.run(["node", "build.mjs"], cwd=ROOT / "web", check=True)
    (DOCS / "app").mkdir(exist_ok=True)
    shutil.copy2(ROOT / "web/dist/Epoch.html", DOCS / "app/index.html")

    page = DOCS / "index.html"
    html = page.read_text()
    v, size = version(), apk_size()
    release = f"v{v} · {size}" if size else f"v{v}"
    html = re.sub(r"(<small data-release>)[^<]*(</small>)", rf"\g<1>{release}\g<2>", html)
    html = re.sub(r"(<span data-version>)[^<]*(</span>)", rf"\g<1>v{v}\g<2>", html)
    page.write_text(html)

    missing = [src for src in re.findall(r'src="([^"]+\.(?:webp|png|svg))"', html) if not (DOCS / src).exists()]
    if missing:
        raise SystemExit(f"Images referenced by docs/index.html but missing: {missing}")
    print(f"Updated docs/: version {v}, APK size {size or 'unknown'}")
    build_wiki.main()


if __name__ == "__main__":
    main()
