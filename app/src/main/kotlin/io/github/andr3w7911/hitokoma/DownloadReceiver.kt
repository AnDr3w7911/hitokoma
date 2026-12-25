package io.github.andr3w7911.hitokoma

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.koin.core.context.GlobalContext

/** Android calls this when a download is done, even if the app is closed. */
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        GlobalContext.get().get<ModelDownloads>().onDownloadDone().invokeOnCompletion { result.finish() }
    }
}
