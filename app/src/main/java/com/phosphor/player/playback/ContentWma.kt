// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.phosphor.playback.AsfSniff
import com.phosphor.playback.ContentRoute
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Plays an ASF `content://` URI from a private file. The resolver length is
 * logged and a short read is kept. MP3 and everything that is not ASF stay
 * on the original URI.
 */
internal object ContentWma {
    private const val MAX = 64 * 1024 * 1024
    private val passthrough = HashSet<String>()
    private val copied = HashSet<String>()

    @Synchronized
    fun resolve(context: Context, uri: Uri): Uri {
        if (!uri.scheme.equals("content", ignoreCase = true)) return uri
        val key = uri.toString()
        if (passthrough.contains(key)) return uri
        val cached = cacheFile(context, uri)
        if (copied.contains(key) && cached.isFile && cached.length() >= 16) return Uri.fromFile(cached)
        return runCatching { copyIfAsf(context, uri, key, cached) }.getOrElse { error ->
            WmaLog.e("stage=read: ${error.javaClass.simpleName}: ${error.message}")
            uri
        }
    }

    private fun copyIfAsf(context: Context, uri: Uri, key: String, cached: File): Uri {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val name = displayName(context, uri)
        if (!ContentRoute.shouldSniffContent(mime, name ?: uri.toString())) {
            passthrough.add(key)
            return uri
        }
        WmaLog.i("stage=read scheme=content mime=${mime ?: "none"} name=${name ?: "none"}")
        if (cached.isFile && cached.length() >= 16) {
            val declared = declaredLength(context, uri)
            if (declared <= 0L || declared == cached.length()) {
                copied.add(key)
                WmaLog.i("stage=read cache bytes=${cached.length()} declared=$declared")
                return Uri.fromFile(cached)
            }
            WmaLog.i("stage=read cache stale cached=${cached.length()} declared=$declared")
        }
        val descriptor = context.contentResolver.openAssetFileDescriptor(uri, "r")
        if (descriptor == null) {
            WmaLog.e("stage=read: no asset descriptor")
            return uri
        }
        descriptor.use { afd ->
            val declared = afd.length
            val start = afd.startOffset
            var sought = true
            try {
                Os.lseek(afd.fileDescriptor, start, OsConstants.SEEK_SET)
            } catch (error: ErrnoException) {
                sought = false
                WmaLog.e("stage=read: lseek ${error.message} start=$start")
            }
            val input = FileInputStream(afd.fileDescriptor)
            val header = ByteArray(16)
            val got = readAtMost(input, header)
            if (got < 16 || !AsfSniff.isAsf(header)) {
                val hex = header.copyOf(got.coerceAtLeast(0)).joinToString("") { "%02x".format(it) }
                WmaLog.i("stage=sniff content not asf bytes=$got declared=$declared seek=$sought hex=$hex")
                passthrough.add(key)
                return uri
            }
            val out = ByteArrayOutputStream(if (declared in 1..MAX) declared.toInt() else 64 * 1024)
            out.write(header, 0, 16)
            val buf = ByteArray(16 * 1024)
            var total = 16L
            val cap = if (declared in 1..MAX) declared else MAX.toLong()
            while (total < cap) {
                val want = minOf(buf.size.toLong(), cap - total).toInt()
                val n = input.read(buf, 0, want)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            val bytes = out.toByteArray()
            if (declared > 0 && bytes.size.toLong() != declared) {
                WmaLog.e(
                    "stage=read short declared=$declared bytes=${bytes.size} start=$start " +
                        "seek=$sought mime=${mime ?: "none"}",
                )
            } else {
                WmaLog.i(
                    "stage=read asf bytes=${bytes.size} declared=$declared start=$start " +
                        "seek=$sought mime=${mime ?: "none"}",
                )
            }
            val part = File(cached.parentFile, cached.name + ".part")
            part.writeBytes(bytes)
            if (!part.renameTo(cached)) {
                part.copyTo(cached, overwrite = true)
                part.delete()
            }
            copied.add(key)
            return Uri.fromFile(cached)
        }
    }

    private fun declaredLength(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull() ?: -1L
    }

    private fun displayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun cacheFile(context: Context, uri: Uri): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray(Charsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        val dir = File(context.cacheDir, "wma")
        if (!dir.isDirectory) dir.mkdirs()
        return File(dir, "$hex.wma")
    }

    private fun readAtMost(input: FileInputStream, dest: ByteArray): Int {
        var off = 0
        while (off < dest.size) {
            val n = input.read(dest, off, dest.size - off)
            if (n <= 0) return off
            off += n
        }
        return off
    }
}
