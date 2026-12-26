package io.github.andr3w7911.hitokoma.detection

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.minutes

/** Where the two models are saved. They don't have to be there yet. */
data class ModelFiles(val panels: File, val balloons: File) {
    val exist get() = panels.isFile && balloons.isFile
}

/**
 * Runs both models on the phone. They're loaded for the first page, and closed when there hasn't been one for a while,
 * because they take up a lot of memory.
 *
 * [scope] has to last as long as this is used. If it ends earlier, the models stay loaded.
 */
class OnnxPanelDetector internal constructor(
    private val files: ModelFiles,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val openPanels: (File) -> Model,
    private val openBalloons: (File) -> Model,
) : PanelDetector {
    constructor(files: ModelFiles, scope: CoroutineScope) :
        this(files, scope, Dispatchers.Default, ::PanelModel, ::BalloonModel)

    private class Models(val panels: Model, val balloons: Model)

    /** Held while the models are loaded, used or closed, so that only one of those happens at a time. */
    private val lock = Mutex()
    private var models: Models? = null
    private var closing: Job? = null

    override suspend fun detect(page: PagePixels): Detection = lock.withLock {
        closing?.cancel()
        val caller = currentCoroutineContext()
        try {
            // Otherwise the result would be lost if the caller was cancelled during the last model.
            withContext(NonCancellable) { withContext(dispatcher) { find(page, caller) } }
        } finally {
            closing = scope.launch {
                delay(IDLE_LIMIT)
                close()
            }
        }
    }

    /** Frees the models' memory, once a page that's being looked at is done. The next page loads them again. */
    suspend fun close() = lock.withLock {
        withContext(dispatcher) {
            models?.run { balloons.use { panels.close() } }
            models = null
        }
    }

    /** A model can't be stopped, but if nobody waits for this page any more, the next one isn't started. */
    private fun find(page: PagePixels, caller: CoroutineContext): Detection {
        caller.ensureActive()
        val loaded = try {
            models ?: load()?.also { models = it } ?: return Detection.ModelsMissing
        } catch (e: Throwable) { // Not only exceptions: the native code can be missing, and memory can run out.
            return Detection.ModelsBroken(e)
        }
        try {
            caller.ensureActive()
            val panels = loaded.panels.detect(page)
            caller.ensureActive()
            return Detection.Found(panels, loaded.balloons.detect(page))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return Detection.Failed(e)
        }
    }

    private fun load(): Models? {
        if (!files.exist) return null
        val panels = openPanels(files.panels)
        return try {
            Models(panels, openBalloons(files.balloons))
        } catch (e: Throwable) {
            panels.close()
            throw e
        }
    }

    internal companion object {
        /** Longer than most people look at a page, because loading the models takes longer than using them. */
        val IDLE_LIMIT = 1.minutes
    }
}
