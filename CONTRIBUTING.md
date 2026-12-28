# Contributing to Epoch

Thanks for helping. Bug reports, ideas, documentation fixes and code are all welcome.

## Reporting problems

[Open an issue](https://github.com/lionblaze55/epoch/issues/new) and say what you did, what you expected and what happened. Mention whether it's the Android app or the browser page, and which version (Settings shows it). If a banner appeared, include its wording.

If the problem is with your numbers, a copy of the affected files from your budget folder helps a lot. They contain your spending, so only share them if you're comfortable, or change the amounts and notes first.

## Working on the code

Start with the [Developer guide](docs/wiki/Developer-Guide.md). It covers setup, the rules, and where everything is, and links to the rest (also [on the website](https://lionblaze55.github.io/epoch/wiki/Developer-Guide.html); the source is in [`docs/wiki/`](docs/wiki/)):

- [Architecture](docs/wiki/Architecture.md): how it's designed, and why.
- [Code tour](docs/wiki/Code-Tour.md): every file and what it does.
- [Changing and extending](docs/wiki/Changing-and-Extending.md): step-by-step recipes for common changes.
- [Building and testing](docs/wiki/Building-and-Testing.md): builds, tests, the parity check and screenshots.
- [How sync works](docs/wiki/How-Sync-Works.md) and [File format](docs/wiki/File-Format.md): the rules both apps must follow.

### Ground rules

- **Change both cores together.** Anything in `web/src/core.js` has a twin in `android/.../core/Ledger.kt`. They must give identical results on the same files, so a change to one needs the same change to the other, plus a test. The parity check (`npm test` and the Android `ParityTest`, both against `web/test/golden/`) fails if they differ.
- **Logs are only ever added to.** Edits, deletes and undo are new lines, never changes to old ones.
- **Ask `Now` for the date on Android**, not the system clock, so tests don't depend on the day they run.
- **Never break existing files.** New fields need defaults, and readers must accept files written by older versions.
- **A device only writes its own log.** Nothing may rewrite or append to another device's `tx-` file. Shared edits go in as new `edit` or `delete` lines.
- **No network access, apart from the update check.** No analytics, crash reporting, fonts or anything else from the internet. The one exception is the Android update check (`data/UpdateChecker.kt`), which fetches GitHub's public release list, sends nothing about the user and can be switched off. Don't add any other request, and never send budget data anywhere. The page's CSP blocks all requests; keep it that way.
- **Never rename a category icon name** (`cart`, `paw`, ...). Plan files store them.
- **User-facing text** is plain and specific, and the same on both platforms.

### Before opening a pull request

```sh
tools/check.sh           # wiki links, web tests, the parity check, Android tests
tools/check.sh --e2e     # also the browser walkthrough, if you changed the page
```

Update the relevant wiki page in `docs/wiki/`, and add a line to `CHANGELOG.md` under *Unreleased*. Keep pull requests focused: one fix or feature each.

### Code style

Follow the existing style. Kotlin uses the official style with 4-space indents; JavaScript uses 2 spaces and no build step beyond `build.mjs`.

Every file starts with a comment saying what it's for and listing its sections, and every function and class has a comment saying what it does. Keep that up when you add or move code. Comments say what something is for and why it's done that way; they don't repeat the code.

## Releases

Maintainers release by running `tools/bump_version.py` and then `tools/drop-release.sh` with the release key; see [Releasing](docs/wiki/Releasing.md).

## Licence

By contributing you agree that your contributions are licensed under the [GPL-3.0](LICENSE).
