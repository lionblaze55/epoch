# FAQ

**Is it really free?**
Yes. Epoch is open source under the GPL-3.0, with no ads, no paid tier and no in-app purchases. If you'd like to say thanks, there's [Ko-fi](https://ko-fi.com/lionblaze55).

**Where is my data?**
In the folder you picked, as plain text files. Nothing is stored on a server, because there isn't one.

**Do I have to use Syncthing?**
No. Epoch only needs a folder. Syncthing is what we recommend for sharing it between devices, but any folder-syncing tool works, and with only one device you don't need syncing at all.

**Can my partner and I both use it?**
Yes, that's what it's built for. Share the folder with each other's devices and each enter your own name. See [Syncing with Syncthing](Syncing-with-Syncthing.md).

**My partner doesn't use the app. Can I log their spending?**
Yes. Tap the avatar at the top right of Add, switch to them (or add them), and what you log goes under their name. See [Logging for someone else](Adding-Expenses.md#logging-for-someone-else).

**Can I see what each of us spent?**
Yes, on [Insights](Insights.md#each-persons-spending).

**What happens if we both add something at the same time?**
Both entries are kept. Each device writes to its own file, so there's nothing to conflict. [How sync works](How-Sync-Works.md) explains why.

**Is there an iPhone app?**
Not yet. On a Mac or Windows computer you can use the browser version.

**Can I use it on a computer without internet?**
Yes. Download [Epoch.html](https://github.com/lionblaze55/epoch/releases/latest/download/Epoch.html) and open the file. It never needs a connection.

**Does the app connect to the internet?**
Only to check GitHub for new versions of Epoch, and you can turn that off in Settings → Updates. Your budget is never sent anywhere. The browser page doesn't connect at all.

**Why are there so many files in the folder? Why not one file?**
One file would break as soon as two devices changed it before syncing: Syncthing would keep one version and set the other aside as a conflict copy, losing entries. So each device writes its own log, one per month. A normal folder has a plan file plus one log per device each month. If you see many device ids, they're probably from reinstalls (before 1.4.0 each install started a new id); tidy them up in Settings → Devices. [How sync works](How-Sync-Works.md#why-not-one-file) has the details.

**Is Syncthing a backup?**
No. It keeps devices the same, so a deleted or damaged file is copied everywhere too. Use Settings → Backup to save a zip of the whole folder now and then. [Backup and restore](Backup-and-Restore.md) explains how restoring works.

**I deleted something by mistake. Can I get it back?**
For a few seconds, yes: the message after a delete (or an add or edit) has an Undo button. After that, add it again, or restore it from a backup if its file was lost.

**Can I get my spending into a spreadsheet?**
Yes. Settings → Export saves a month, a year, or everything as a CSV file that opens in Excel, Google Sheets or Numbers. There's also a year summary with a column per month. See [Exporting to a spreadsheet](Exporting.md).

**Some of my categories are missing this month. Where did they go?**
This month has its own version of the plan, made before you added them to last month's. Open the Plan tab and tap **Add them**. See [Missing categories](Planning-a-Month.md#missing-categories).

**I got a gift or did a side job. Where does it go?**
Tap **Income** on the Add tab. It needs no category, isn't counted as spending, and shows on Insights. See [Extra income](Adding-Expenses.md#extra-income).

**Does it connect to my bank?**
No, and it won't. That would mean sharing your bank login with a third party and sending your data through the cloud, which is exactly what Epoch avoids. You add spending yourself, which also makes you more aware of it.

**What currency does it use?**
Amounts are shown in dollars. The maths works the same for any currency with cents.

**Do I have to set up each month?**
No. Each month uses your latest plan automatically. You only change it when something changes, and the change carries forward. See [New months](Planning-a-Month.md#new-months).

**What does rollover mean?**
Leftover money in a category carries into next month, and overspending is taken off next month. See [Rollover and fixed bills](Rollover-and-Fixed-Bills.md).

**Can I edit the files by hand?**
You can. They're described on [File format](File-Format.md). Close Epoch on every device first, and keep each line of the logs as one complete JSON object.

**How do I back up?**
Copy the folder. Syncthing's file versioning also keeps old copies automatically if you turn it on.
