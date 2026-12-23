# Settings and privacy mode

## Privacy mode

The eye button at the top hides every amount. Use it when you're checking the budget in a queue, on a train, or before taking a screenshot to share. Tap it again to show amounts. Epoch remembers the setting.

Privacy mode only changes what's on screen. Your files are untouched.

## Settings

- **Budget folder:** the folder Epoch reads and writes, with **Change folder…** to switch. Your data stays in the old folder; pick it again to go back.
- **Your name:** shown next to everything you add from this device. Changing it doesn't change past entries.
- **People:** everyone you can log spending for. Anyone who has logged something in the last few months appears on their own. Add a name here for someone who hasn't, such as a partner who doesn't use Epoch; once something is logged under that name, every device sees it.
- **Devices:** this device's id and the log file it writes to (for example `tx-android-a8f3-2026-12.jsonl`), and every other device that has written to the folder, with when it was last used, how many entries it has and who used it. **Move into this device** tidies away an old device, such as one left behind by a reinstall: its entries are copied into this device's logs and its files are removed, so your budget doesn't change. **Tidy up** does this for every device not used in 30 days. See [How sync works](How-Sync-Works.md#device-ids-and-reinstalls).
- **Home screen** (Android): add the widget to your home screen, and where to find the Quick Settings tile and app shortcut. See [Adding expenses](Adding-Expenses.md#getting-to-the-keypad-faster-android).
- **Backup:** save the whole budget folder as one zip, or restore what's missing from one. See [Backup and restore](Backup-and-Restore.md).
- **Export:** save your transactions or a year summary as CSV files for a spreadsheet. See [Exporting to a spreadsheet](Exporting.md).
- **Privacy:** a short summary of the points below.
- **Updates** (Android): your version, a Check now button, what's new in each newer release, and two switches. See [Updates](#updates) below.
- **Support Epoch:** links to Ko-fi and this wiki. They open in your browser.

## Updates

On Android, Epoch checks GitHub for a newer release each time it starts (and every 12 hours while it stays open). If there is one, a popup shows the changelog, copied from the release notes on GitHub, with three buttons:

- **Download** opens the new `epoch.apk` in your browser. Install it over the old one; your budget lives in the sync folder, so nothing is lost.
- **Later** hides the popup until Epoch is next started.
- **Don't show again** turns the popup off for good. Epoch still checks, and Settings → Updates still shows when a new version is out, but nothing pops up. Turn **Show a popup for new versions** back on there to get it back.

Switching off **Check for updates automatically** stops Epoch from connecting at all. You can still press **Check now** whenever you like.

The check is a single anonymous request to `api.github.com` for the list of Epoch releases. Nothing about you or your budget is sent. The browser page never checks for updates; the hosted page is always the latest version, and a downloaded `Epoch.html` only changes if you download it again.

## What Epoch never does

- **No sending your data anywhere.** Your budget only ever goes into your folder. The one connection the Android app makes is the [update check](#updates), which downloads GitHub's list of Epoch releases and can be turned off. The browser page has a security policy that blocks every network request.
- **No accounts, ads, analytics or tracking.**
- **No hidden storage.** Everything is in plain files in your folder, readable in any text editor. The only things kept outside it are small settings on each device: your name, the device id, the privacy setting and which folder to use.
