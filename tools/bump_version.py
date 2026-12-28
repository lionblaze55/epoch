#!/usr/bin/env python3
"""Set the next version number everywhere it's written, and close the changelog section for it.

    python3 tools/bump_version.py 1.6.0

It changes:
- android/app/build.gradle.kts   versionName, and versionCode + 1 (Android only installs an update
                                 whose versionCode is higher than the installed one)
- web/src/store.js               the version the browser page shows in Settings
- web/package.json, package-lock.json   version
- CHANGELOG.md                   "## [Unreleased]" becomes "## [1.6.0] - <today>", with a fresh, empty
                                 Unreleased section above it. That section becomes the release notes.

It refuses to run if Unreleased is empty (there would be no release notes) or the version isn't newer.
Nothing is committed; look at `git diff`, then follow docs/wiki/Releasing.md.
"""
import datetime
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def sub_once(path: Path, pattern: str, repl) -> None:
    text = path.read_text(encoding="utf-8")
    new, n = re.subn(pattern, repl, text, count=1, flags=re.M)
    if n != 1:
        sys.exit(f"Couldn't find the version in {path.relative_to(ROOT)} (looked for /{pattern}/)")
    path.write_text(new, encoding="utf-8")


def main() -> None:
    if len(sys.argv) != 2 or not re.fullmatch(r"\d+\.\d+\.\d+", sys.argv[1]):
        sys.exit("Usage: python3 tools/bump_version.py 1.6.0")
    version = sys.argv[1]
    gradle = ROOT / "android" / "app" / "build.gradle.kts"
    current = re.search(r'versionName = "([^"]+)"', gradle.read_text(encoding="utf-8")).group(1)
    as_tuple = lambda v: tuple(int(x) for x in v.split("."))
    if as_tuple(version) <= as_tuple(current):
        sys.exit(f"{version} isn't newer than the current version, {current}")

    changelog = ROOT / "CHANGELOG.md"
    text = changelog.read_text(encoding="utf-8")
    m = re.search(r"^## \[Unreleased\]\n(.*?)(?=^## \[)", text, flags=re.M | re.S)
    if not m:
        sys.exit("CHANGELOG.md has no '## [Unreleased]' section")
    if not m.group(1).strip():
        sys.exit("The Unreleased section of CHANGELOG.md is empty. Write what changed first; it becomes the release notes.")
    today = datetime.date.today().isoformat()
    changelog.write_text(text.replace("## [Unreleased]\n", f"## [Unreleased]\n\n## [{version}] - {today}\n", 1), encoding="utf-8")

    sub_once(gradle, r'versionName = "[^"]+"', f'versionName = "{version}"')
    sub_once(gradle, r"versionCode = (\d+)", lambda mm: f"versionCode = {int(mm.group(1)) + 1}")
    sub_once(ROOT / "web" / "src" / "store.js", r"version: '[^']+'", f"version: '{version}'")
    sub_once(ROOT / "web" / "package.json", r'"version": "[^"]+"', f'"version": "{version}"')
    # The lock file repeats the page's own version twice at the top, before the first dependency.
    lock = ROOT / "web" / "package-lock.json"
    lock.write_text(re.sub(r'"version": "[^"]+"', f'"version": "{version}"', lock.read_text(encoding="utf-8"), count=2), encoding="utf-8")
    print(f"{current} -> {version}. Check `git diff`, then see docs/wiki/Releasing.md.")


if __name__ == "__main__":
    main()
