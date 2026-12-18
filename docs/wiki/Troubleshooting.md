# Troubleshooting

## Syncthing conflict copy ignored

Two devices changed the month's plan while they couldn't see each other, and Syncthing kept both versions, naming one `plan-…sync-conflict-….json`. Epoch uses the main plan file and ignores the copy.

To clear the banner: open the conflict copy in a text editor if you want to see what was different, redo any changes you want to keep on the Plan tab, then delete the conflict file from the folder.

Transaction logs never get conflict copies in normal use, because each device only writes its own.

## Skipped an unreadable log line

A line in one of the logs isn't valid. This can happen if a file was edited by hand or damaged. Epoch skips that line and keeps everything else. The banner tells you how many lines were skipped.

A line that's simply unfinished because Syncthing is still copying the file isn't counted; it's picked up on the next check.

## Waiting for Syncthing…

The Plan tab shows this when the month's plan file exists but can't be read yet, usually because Syncthing is partway through copying it. Epoch waits rather than offering to create a new plan, so it never overwrites the incoming one. Give it a moment, or tap **Check again**.

## Numbers are different on two devices

The devices haven't synced yet. Check that Syncthing is running on both and that the folder shows **Up to Date**. Once the same files are on both devices, Epoch always shows the same numbers.

## Epoch lost access to the folder

On Android, this happens if the folder was moved or deleted, or the permission was removed. Open Epoch and choose the folder again.

In the browser, access is granted per session: after restarting the browser, Epoch shows a **Reconnect** screen. Click it and allow access.

## "This browser can't open local folders"

Firefox and Safari don't support opening a local folder from a web page yet. Use Chrome, Edge, Brave, Vivaldi or Opera.

## The update won't install

Android only installs an update over the existing app if both are signed with the same key. Versions 1.0.0 and 1.1.0 were signed with a temporary key; from 1.1.1 on, every release uses Epoch's permanent key, so if you're coming from one of those two you need to uninstall once. If you installed a build from somewhere else (for example one you built yourself), uninstall it first, then install the new APK. Your budget is safe in your folder; just choose the folder again after installing.

## It feels slow

Make sure you're using the APK from the [releases page](https://github.com/lionblaze55/epoch/releases), not a debug build you made yourself. Debug builds are several times slower. If it's still slow, please [open an issue](https://github.com/lionblaze55/epoch/issues) and say which screen.
