# Syncing with Syncthing

Epoch never talks to a server. It reads and writes files in a folder, and [Syncthing](https://syncthing.net) copies changes between your devices directly. Any tool that syncs a folder will work, but Syncthing is free, open source and peer to peer, which fits Epoch's no-cloud approach.

## Set it up

1. **Install Syncthing on every device.** On a computer, get it from [syncthing.net](https://syncthing.net/downloads/). On Android, use the **Syncthing-Fork** app.
2. **Connect the devices.** In Syncthing, add each device to the others using its device ID (Actions → Show ID shows a QR code you can scan with the phone).
3. **Make a budget folder and share it.** On one device, add a folder (for example `Budget`) and share it with your other devices. Accept it on each of them.
4. **Point Epoch at it** on each device, during setup or later from Settings.

That's all. Changes usually show up on the other devices within a few seconds of Syncthing seeing them. Epoch checks the folder every few seconds while it's open.

## Good to know

- **Devices don't need to be online at the same time.** Add spending on your phone at the shops with no signal; it syncs when the phone next sees your other devices.
- **Each device writes its own files.** Your phone only ever adds lines to its own log, and so does every other device. That's why Syncthing never has to merge anything, even when two people add spending at the same moment. [How sync works](How-Sync-Works.md) explains the details.
- **The plan is the one shared file.** If two people change the month's plan while their devices can't see each other, Syncthing keeps both and names one a "sync conflict" copy. Epoch carries on with the main file and shows a banner, so you can open the conflict copy, see what was different, and delete it.
- **Half-synced files are fine.** If Epoch reads a file in the middle of Syncthing copying it, it skips the unfinished part and picks it up on the next check.
- **Versioning is a nice extra.** Turning on Syncthing's "Staggered File Versioning" for the folder keeps old copies of changed files, as a simple backup.

## Sharing with your household

Share the same folder with your partner's or family's devices. Everyone enters their own name, and every entry shows who added it. On the [Activity](Activity.md) tab you can filter by person.
