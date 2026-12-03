package com.mohammed.callrecorder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.io.File

data class Rec(
    val file: File,
    val number: String,
    val name: String,
    val incoming: Boolean,
    val time: Long,
    val durationMs: Long
)

fun cleanNumber(n: String): String = n.filter { it.isDigit() || it == '+' }

fun fmtDuration(ms: Long): String {
    val s = ms / 1000
    return String.format("%d:%02d", s / 60, s % 60)
}

fun fmtSize(b: Long): String =
    if (b >= 1024 * 1024) String.format("%.1f MB", b / 1048576.0)
    else String.format("%d KB", b / 1024)

object RecStore {
    fun dir(c: Context): File {
        val base = c.getExternalFilesDir(null) ?: c.filesDir
        return File(base, "CallRecordings").apply { mkdirs() }
    }

    fun load(c: Context): List<Rec> {
        val files = dir(c).listFiles { f -> f.extension == "m4a" } ?: return emptyList()
        val canContacts = ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        val cache = HashMap<String, String?>()
        val list = files.map { f ->
            val p = f.nameWithoutExtension.split("_")
            val time = p.getOrNull(1)?.toLongOrNull() ?: f.lastModified()
            val incoming = p.getOrNull(2) == "in"
            val number = p.getOrNull(3)?.takeIf { it != "unknown" && it.isNotEmpty() } ?: ""
            var name = ""
            if (number.isNotEmpty() && canContacts) {
                name = cache.getOrPut(number) { lookup(c, number) } ?: ""
            }
            if (name.isEmpty()) name = if (number.isNotEmpty()) number else "رقم غير معروف"
            Rec(f, number, name, incoming, time, duration(f))
        }
        return list.sortedByDescending { it.time }
    }

    private fun lookup(c: Context, number: String): String? = try {
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)
        )
        c.contentResolver.query(
            uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    private fun duration(f: File): Long {
        val m = MediaMetadataRetriever()
        return try {
            m.setDataSource(f.absolutePath)
            m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            try { m.release() } catch (_: Exception) {}
        }
    }
}
