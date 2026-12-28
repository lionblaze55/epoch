# tools

Scripts for checking, building and releasing Epoch. Each one explains itself in a comment at the top; this is the index. Run them from the repository root.

| Script | What it does | Needs |
|---|---|---|
| `check.sh` | Runs every check: wiki links, web tests and the parity check, shared test data, web build, Android tests. `--e2e` adds the browser walkthrough | Node, JDK 17, Android SDK, Python |
| `bump_version.py 1.6.0` | Sets a new version number everywhere and closes its changelog section | Python |
| `drop-release.sh` | Builds, signs and publishes a release | the release key |
| `publish-apk.yml` | The GitHub workflow that `drop-release.sh` puts on the `apk-drop` branch. Not run by hand | |
| `update_screenshots.py` | Refreshes `docs/screenshots/` and `docs/SCREENSHOTS.md` from the two walkthroughs | Python, Pillow |
| `build_site.py` | Rebuilds `docs/app/`, the version shown on the home page, and the wiki pages | Python, `markdown`, Node |
| `build_wiki.py` | Turns `docs/wiki/*.md` into HTML pages using `wiki-template.html` | Python, `markdown` |
| `check_docs.py` | Checks every link between wiki pages | Python |
| `gen-icons.mjs` | Generates the icons for both apps from Lucide. Run it with `npm run icons` in `web/` | Node, `npm install` in `web/` |

See the [Developer guide](../docs/wiki/Developer-Guide.md) for how they fit together.
