package io.github.andr3w7911.hitokoma

import android.app.DownloadManager
import android.content.Context
import android.os.storage.StorageManager
import androidx.annotation.StringRes
import androidx.core.net.toUri
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/**
 * Where a model comes from, and the [file] it's saved in. Its [url] can also be a zip file with nothing else in it, but
 * [sha256] and [bytes] are always the model's own.
 */
class ModelSource(
    @StringRes val title: Int,
    val url: String,
    /** A new model needs a new [file] as well. The old one would be kept, and what it finds saved as the new one's. */
    val sha256: String,
    val bytes: Long,
    val file: File,
) {
    /** Holds the number of the download. Its address is no use to find it again, because Android follows redirects. */
    val note = File("$file.download")

    /** Its time is when the model may be downloaded again. */
    val pause = File("$file.pause")
}

fun modelSources(files: ModelFiles) = listOf(
    ModelSource(
        title = R.string.download_panels,
        url = "https://github.com/Snd-R/komelia-onnxruntime/releases/download/model/rf-detr-nano.onnx.zip",
        sha256 = "232551517f1ee9f06da018edcab986686a4756c3a23f2aa9d25fc7feb8637e74",
        bytes = 115_774_814,
        file = files.panels,
    ),
    ModelSource(
        title = R.string.download_balloons,
        url = "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/" +
            "16e8a622f91fabc6b5b65c96d32d1183f8843546/detector-v4-s_int8.onnx",
        sha256 = "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79",
        bytes = 11_120_765,
        file = files.balloons,
    ),
)

/**
 * Downloads the models that aren't saved yet. Android's download manager waits for Wi-Fi and carries on after a lost
 * connection, even while the app is closed. A download is only saved as a model if its hash is right.
 */
class ModelDownloads(
    private val context: Context,
    private val sources: List<ModelSource>,
    private val scope: CoroutineScope,
) {
    private class Download(val id: Long, val status: Int, val file: File?)

    private val manager = context.getSystemService(DownloadManager::class.java)
    private val storage = context.getSystemService(StorageManager::class.java)
    private val lock = Mutex()

    fun onAppOpened() = checkAll(mayDownload = true)

    /** Also for a download that failed or was cancelled. */
    fun onDownloadDone() = checkAll(mayDownload = false)

    private fun checkAll(mayDownload: Boolean): Job = scope.launch {
        lock.withLock { sources.forEach { check(it, mayDownload) } }
    }

    private fun check(source: ModelSource, mayDownload: Boolean) {
        try {
            val download = find(source)
            if (source.file.isFile) {
                download?.let { finish(source, it) } // The app was closed before it got to that.
                return
            }
            when (download?.status) {
                null -> if (mayDownload && !source.isPaused) download(source)
                DownloadManager.STATUS_SUCCESSFUL -> save(download, source)
                DownloadManager.STATUS_FAILED -> {
                    finish(source, download)
                    source.pause(1.hours)
                }
            }
        } catch (_: IOException) {
            // The model couldn't be saved. Its download is still there for the next time.
        } catch (_: RuntimeException) {
            // Android's download manager is turned off, or there's no space left. Reading works without the models.
        }
    }

    private fun find(source: ModelSource): Download? {
        val id = source.downloadId ?: return null
        return checkNotNull(manager.query(DownloadManager.Query().setFilterById(id))).use { cursor ->
            if (!cursor.moveToFirst()) { // The user cancelled it.
                source.note.delete()
                source.pause(1.days)
                return null
            }
            Download(
                id,
                status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                file = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                    ?.toUri()?.path?.let(::File),
            )
        }
    }

    private val ModelSource.downloadId
        get() = if (note.isFile) note.readText().toLongOrNull() else null

    private fun ModelSource.pause(time: Duration) {
        pause.createNewFile()
        pause.setLastModified(System.currentTimeMillis() + time.inWholeMilliseconds)
    }

    private val ModelSource.isPaused
        get() = pause.lastModified() - System.currentTimeMillis() in 1..7.days.inWholeMilliseconds

    private fun download(source: ModelSource) {
        val folder = source.file.parentFile!!
        folder.mkdirs()
        val space = storage.getAllocatableBytes(storage.getUuidForPath(folder))
        if (space < source.bytes * 2) return // For the download, and for the model next to it.
        removeForgotten()
        val id = manager.enqueue(
            DownloadManager.Request(source.url.toUri())
                .setTitle(context.getString(source.title))
                .setDestinationInExternalFilesDir(context, null, source.url.substringAfterLast('/'))
                .setAllowedOverMetered(false),
        )
        if (id != -1L) source.note.writeText("$id")
    }

    /** Downloads from before the app's data was cleared. */
    private fun removeForgotten() {
        val known = sources.map { it.downloadId }
        checkNotNull(manager.query(DownloadManager.Query())).use { cursor ->
            val column = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(column)
                if (id !in known) manager.remove(id)
            }
        }
    }

    private fun save(download: Download, source: ModelSource) {
        val part = File("${source.file}.part")
        try {
            if (unpack(download, source, part) != source.sha256) {
                finish(source, download)
                source.pause(7.days) // Longer, because the file at this address was probably replaced.
            } else if (part.renameTo(source.file)) {
                finish(source, download)
            }
        } finally {
            part.delete()
        }
    }

    /** Forgets the download, and deletes its file. */
    private fun finish(source: ModelSource, download: Download) {
        manager.remove(download.id)
        source.note.delete()
        source.pause.delete()
    }

    /** Returns the hash of what's now in [target]. Null if the download is damaged. */
    private fun unpack(download: Download, source: ModelSource, target: File): String? {
        if (download.file?.isFile != true) return null
        val hash = MessageDigest.getInstance("SHA-256")
        try {
            target.outputStream().use { output ->
                storage.allocateBytes(output.fd, source.bytes) // Throws an IOException if there isn't enough space.
                download.file.inputStream().buffered().use { input ->
                    val model = if (source.url.endsWith(".zip")) ZipInputStream(input).apply { nextEntry } else input
                    // One byte too many is enough to get another hash. The rest could fill the phone.
                    model.copyTo(DigestOutputStream(output, hash), limit = source.bytes + 1)
                }
                output.fd.sync() // Or the file could be incomplete after the phone suddenly turns off.
            }
        } catch (_: ZipException) {
            return null
        } catch (_: EOFException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null // Up to Android 14, for a file name that isn't text.
        }
        return hash.digest().toHexString()
    }
}

internal fun InputStream.copyTo(output: OutputStream, limit: Long) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var left = limit
    while (left > 0) {
        val count = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
        if (count == -1) return
        output.write(buffer, 0, count)
        left -= count
    }
}
