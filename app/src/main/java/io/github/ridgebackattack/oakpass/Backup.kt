package io.github.ridgebackattack.oakpass

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Sicherung als ZIP (Karten + Dateien). Beim Einspielen wird zusammengeführt, nichts überschrieben. */
object Backup {
    private const val DATA = "oakpass.json"
    private const val FILES = "files/"

    data class Summary(val cards: Int, val files: Int)

    fun suggestedName(): String = "OakPass-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".zip"

    suspend fun export(ctx: Context, uri: Uri): Summary = withContext(Dispatchers.IO) {
        val cards = CardStore.visible()
        var nFiles = 0
        val out = ctx.contentResolver.openOutputStream(uri) ?: throw IOException(str(R.string.backup_write_failed))
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(DATA))
            zip.write(CardStore.json.encodeToString(SyncData.serializer(), SyncData(cards = cards)).toByteArray())
            zip.closeEntry()
            for (name in cards.flatMap { it.files }.distinct()) {
                val f = FileStore.file(ctx, name)
                if (!f.exists()) continue
                zip.putNextEntry(ZipEntry(FILES + name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                nFiles++
            }
        }
        Summary(cards.size, nFiles)
    }

    suspend fun restore(ctx: Context, uri: Uri): Summary = withContext(Dispatchers.IO) {
        var data: SyncData? = null
        var nFiles = 0
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException(str(R.string.backup_read_failed))
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == DATA -> data = CardStore.json.decodeFromString(SyncData.serializer(), zip.readBytes().decodeToString())
                    e.name.startsWith(FILES) && !e.isDirectory -> {
                        val name = e.name.removePrefix(FILES)
                        val safe = name.isNotEmpty() && !name.contains('/') && !name.contains("..")
                        val f = FileStore.file(ctx, if (safe) name else "invalid")
                        if (safe && !f.exists()) {
                            f.outputStream().use { zip.copyTo(it) }
                            nFiles++
                        }
                    }
                }
            }
        }
        val d = data ?: throw IOException(str(R.string.backup_invalid))
        val (_, changed) = mergeRecords(CardStore.all.value, d.cards)
        CardStore.replace(changed)
        PassCache.clear()
        CardStore.changed()
        Summary(d.cards.count { !it.deleted }, nFiles)
    }
}
