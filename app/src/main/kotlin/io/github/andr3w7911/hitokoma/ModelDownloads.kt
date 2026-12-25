package io.github.andr3w7911.hitokoma

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.days

/** Where a model comes from, and where it's saved. Its [url] can also be a zip file with nothing else in it. */
class ModelSource(val url: String, val sha256: String, val file: File)

fun modelSources(files: ModelFiles) = listOf(
    ModelSource(
        url = "https://github.com/Snd-R/komelia-onnxruntime/releases/download/model/rf-detr-nano.onnx.zip",
        sha256 = "232551517f1ee9f06da018edcab986686a4756c3a23f2aa9d25fc7feb8637e74",
        file = files.panels,
    ),
    ModelSource(
        url = "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/" +
            "16e8a622f91fabc6b5b65c96d32d1183f8843546/detector-v4-s_int8.onnx",
        sha256 = "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79",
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
    private var job: Job? = null

    /** Does nothing if that's already under way. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                finishedDownloads().first { sources.map { isSaved(it) }.all { it } }
            } catch (_: IOException) {
                // No space to save a model. Its download is still there the next time the app starts.
            } catch (_: IllegalArgumentException) {
                // The user has turned off Android's download manager.
            } catch (_: IllegalStateException) {
                // There's nowhere to put the downloads.
            }
        }
    }

    /** Emits once at the start too, for what finished while the app was closed. */
    private fun finishedDownloads() = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        val finished = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        // Exported, because the download manager is another app.
        ContextCompat.registerReceiver(context, receiver, finished, ContextCompat.RECEIVER_EXPORTED)
        send(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate()

    /** If it isn't, this makes sure that it's being downloaded. */
    private fun isSaved(source: ModelSource): Boolean {
        val download = find(source)
        if (source.file.isFile) {
            download?.let { manager.remove(it.id) } // The app was closed before it could do this.
            return true
        }
        when (download?.status) {
            null -> if (!source.failedLately) download(source)
            DownloadManager.STATUS_SUCCESSFUL, DownloadManager.STATUS_FAILED -> {
                val saved = download.status == DownloadManager.STATUS_SUCCESSFUL && save(download, source)
                manager.remove(download.id) // Deletes its file too.
                if (saved) {
                    source.failure.delete()
                    return true
                }
                val tryAgain = !source.failedLately
                source.noteFailure()
                if (tryAgain) download(source)
            }
        }
        return false
    }

    private fun find(source: ModelSource): Download? {
        manager.query(DownloadManager.Query())?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.text(DownloadManager.COLUMN_URI) != source.url) continue
                return Download(
                    id = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)),
                    status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    file = cursor.text(DownloadManager.COLUMN_LOCAL_URI)?.toUri()?.path?.let(::File),
                )
            }
        }
        return null
    }

    private fun Cursor.text(column: String): String? = getString(getColumnIndexOrThrow(column))

    private fun download(source: ModelSource) {
        manager.enqueue(
            DownloadManager.Request(source.url.toUri())
                .setTitle(context.getString(R.string.model_download))
                .setDestinationInExternalFilesDir(context, null, source.url.substringAfterLast('/'))
                .setAllowedOverMetered(false),
        )
    }

    /** False if the download is damaged. */
    private fun save(download: Download, source: ModelSource): Boolean {
        if (download.file?.isFile != true) return false
        source.file.parentFile?.mkdirs()
        val part = File("${source.file}.part")
        val hash = MessageDigest.getInstance("SHA-256")
        try {
            part.outputStream().use { output ->
                val input = download.file.inputStream().buffered()
                val model = if (source.url.endsWith(".zip")) ZipInputStream(input).apply { nextEntry } else input
                model.use { it.copyTo(DigestOutputStream(output, hash)) }
                output.fd.sync() // Or the file could be incomplete after the phone suddenly turns off.
            }
            return hash.digest().toHexString() == source.sha256 && part.renameTo(source.file)
        } catch (_: ZipException) {
            return false
        } catch (_: EOFException) {
            return false
        } finally {
            part.delete()
        }
    }

    /**
     * Someone could have replaced the file on the website. The app would refuse it every time, so after a second try it
     * waits a day before downloading 100 MB again.
     */
    private val ModelSource.failedLately
        get() = System.currentTimeMillis() - failure.lastModified() in 0..RETRY_AFTER.inWholeMilliseconds

    private fun ModelSource.noteFailure() {
        file.parentFile?.mkdirs()
        failure.createNewFile()
        failure.setLastModified(System.currentTimeMillis())
    }

    private val ModelSource.failure get() = File("$file.failed")

    private companion object {
        val RETRY_AFTER = 1.days
    }
}
