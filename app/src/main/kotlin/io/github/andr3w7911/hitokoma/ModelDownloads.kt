package io.github.andr3w7911.hitokoma

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.days

/**
 * Where a model comes from, and the [file] it's saved in. Its [url] can also be a zip file with nothing else in it, but
 * [sha256] and [bytes] are always the model's own.
 */
class ModelSource(
    @StringRes val title: Int,
    val url: String,
    val sha256: String,
    val bytes: Long,
    val file: File,
) {
    /** Holds the number of the download. Its address is no use to find it again, because Android follows redirects. */
    val note = File("$file.download")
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
 *
 * If a download is gone, the user cancelled it or its hash was wrong. It then isn't started again for a day.
 */
class ModelDownloads(
    private val context: Context,
    private val sources: List<ModelSource>,
    private val scope: CoroutineScope,
) {
    private class Download(val id: Long, val status: Int, val file: File?)

    private val manager = context.getSystemService(DownloadManager::class.java)
    private val lock = Mutex()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = checkAll(mayDownload = false)
        }
        val finished = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        // Exported, because the download manager is another app.
        ContextCompat.registerReceiver(context, receiver, finished, ContextCompat.RECEIVER_EXPORTED)
    }

    fun onAppOpened() = checkAll(mayDownload = true)

    /** Only opening the app starts downloads. Otherwise one that fails right away would be started again and again. */
    private fun checkAll(mayDownload: Boolean) {
        scope.launch {
            lock.withLock { sources.forEach { check(it, mayDownload) } }
        }
    }

    private fun check(source: ModelSource, mayDownload: Boolean) {
        try {
            val download = find(source)
            if (source.file.isFile) {
                download?.let { finish(source, it) } // The app was closed before it got to that.
                return
            }
            when (download?.status) {
                null -> if (mayDownload && !source.seenLately) download(source)
                DownloadManager.STATUS_SUCCESSFUL -> save(download, source)
                DownloadManager.STATUS_FAILED -> if (mayDownload) {
                    finish(source, download)
                    download(source)
                }
            }
        } catch (_: IOException) {
            // The model couldn't be saved. Its download is still there for the next time.
        } catch (_: RuntimeException) {
            // Android's download manager is turned off, or there's no space left. Reading works without the models.
        }
    }

    private fun find(source: ModelSource): Download? {
        val id = if (source.note.isFile) source.note.readText().toLongOrNull() else null
        if (id == null) return null
        return manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            source.note.setLastModified(System.currentTimeMillis())
            Download(
                id,
                status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                file = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                    ?.toUri()?.path?.let(::File),
            )
        }
    }

    private val ModelSource.seenLately
        get() = System.currentTimeMillis() - note.lastModified() in 0..1.days.inWholeMilliseconds

    private fun download(source: ModelSource) {
        val folder = source.file.parentFile!!
        folder.mkdirs()
        if (folder.usableSpace < source.bytes * 2) return // For the download, and for the model next to it.
        val id = manager.enqueue(
            DownloadManager.Request(source.url.toUri())
                .setTitle(context.getString(source.title))
                .setDestinationInExternalFilesDir(context, null, source.url.substringAfterLast('/'))
                .setAllowedOverMetered(false),
        )
        if (id != -1L) source.note.writeText("$id")
    }

    private fun save(download: Download, source: ModelSource) {
        if (source.file.parentFile!!.usableSpace < source.bytes) return
        val part = File("${source.file}.part")
        try {
            if (unpack(download, part, isZip = source.url.endsWith(".zip")) != source.sha256) {
                manager.remove(download.id)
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
    }

    /** Returns the hash of what's now in [target]. Null if the download is damaged. */
    private fun unpack(download: Download, target: File, isZip: Boolean): String? {
        if (download.file?.isFile != true) return null
        val hash = MessageDigest.getInstance("SHA-256")
        try {
            target.outputStream().use { output ->
                download.file.inputStream().buffered().use { input ->
                    val model = if (isZip) ZipInputStream(input).apply { nextEntry } else input
                    model.copyTo(DigestOutputStream(output, hash))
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
