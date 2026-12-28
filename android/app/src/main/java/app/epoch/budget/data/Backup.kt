package app.epoch.budget.data

import app.epoch.budget.core.Now
import app.epoch.budget.core.BackupFile
import app.epoch.budget.core.Ledger
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A backup is one ordinary zip of the budget folder's plans and logs, readable on any computer. */
object Backup {
    private const val MAX_FILE = 32 * 1024 * 1024

    /** The suggested name for a backup made today. */
    fun fileName(today: LocalDate = Now.date()) = "epoch-backup-$today.zip"

    /** Packs the given files, plus a short README, into a zip. */
    fun zip(files: List<BackupFile>, today: LocalDate = Now.date()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            val readme = "Epoch budget backup, made $today.\r\n\r\nThese are the plain files from the budget folder: plan-YYYY-MM.json is a month's plan,\r\n" +
                "tx-<device>-YYYY-MM.jsonl is one device's spending log for a month.\r\nTo restore, open Epoch, go to Settings, Backup, and choose this file.\r\n"
            (listOf(BackupFile("README.txt", readme)) + files.sortedBy { it.name }).forEach { f ->
                z.putNextEntry(ZipEntry(f.name))
                z.write(f.text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** The budget files inside a zip (anything else is ignored, as are folders and oversized entries). */
    fun unzip(bytes: ByteArray): List<BackupFile> {
        val out = ArrayList<BackupFile>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name.substringAfterLast('/')
                    if (e.isDirectory || !Ledger.isBackupFile(name)) continue
                    val buf = ByteArrayOutputStream()
                    val chunk = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val n = z.read(chunk)
                        if (n < 0) break
                        total += n
                        if (total > MAX_FILE) break
                        buf.write(chunk, 0, n)
                    }
                    if (total <= MAX_FILE) out += BackupFile(name, buf.toString(Charsets.UTF_8.name()))
                }
            }
        } catch (e: Exception) {
            throw IllegalArgumentException("That isn't a zip file Epoch can read")
        }
        return out
    }
}
