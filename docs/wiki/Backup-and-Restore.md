# Backup and restore

Syncthing keeps your devices the same, which also means it copies mistakes. If a file is deleted or damaged on one device, that change reaches the others too. So Syncthing isn't a backup, and it's worth saving a copy of your budget now and then.

## Backing up

**Settings → Backup → Back up now** saves one zip file with every plan and log in your budget folder, named like `epoch-backup-2026-12-23.zip`. On Android you choose where it goes; in the browser it lands in your downloads.

Keep it somewhere that isn't the synced folder: a USB stick, another drive, or your own cloud storage if you use one. The zip holds the same plain files as the folder (plus a short README), so you can open it on any computer.

A backup contains your whole budget, unencrypted. Treat it like the folder itself.

## Restoring

**Settings → Backup → Restore from a backup**, then pick the zip. Epoch first tells you what it found, for example "25 missing entries and 1 missing plan", and waits for you to confirm.

Restore only ever adds things:

- **Entries** that are in the backup but no longer in the folder are written into this device's own logs. It never writes to another device's file, so syncing stays safe.
- **Plans** for months that no longer have a plan file are put back.
- Everything that's in the folder now stays exactly as it is. An existing plan is never replaced, and nothing is removed.

That makes restoring safe to repeat. Restoring the same backup twice does nothing the second time, and restoring an old backup can't undo newer work.

Two things follow from "only adds":

- Restore won't roll a plan back to an older version. If a plan file exists, it's kept.
- An entry you deleted on purpose stays deleted, as long as the delete is still recorded in the folder.

Backups made on Android open in the browser page and the other way round.

## Starting again from a backup

For a new phone or an empty folder: set Epoch up with the (empty) folder, then restore the backup. Every entry lands in the new device's logs and every plan comes back.
