package io.github.andr3w7911.hitokoma.detection

/** Has to go up when the same models find something else, or fail on other pages, because that's saved. */
const val DETECTION_VERSION = 1

/** Finds the panels and speech balloons on a page. */
interface PanelDetector {
    /** This can take a while, and longer for the first page. Pages are looked at one at a time. */
    suspend fun detect(page: PagePixels): Detection
}

/** A decoded page. [argb] has its pixels row by row, as Android's `Bitmap.getPixels` returns them. */
class PagePixels(val argb: IntArray, val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0 && argb.size == width * height) { "$width x $height isn't ${argb.size} pixels" }
    }
}

sealed interface Detection {
    /** The panels aren't in reading order yet. */
    data class Found(val panels: List<PageBox>, val balloons: List<PageBox>) : Detection

    /** At least one of the model files isn't there. */
    data object ModelsMissing : Detection

    /** The model files are there, but can't be loaded. So this isn't about the page. */
    data class ModelsBroken(val cause: Throwable) : Detection

    /** The page couldn't be read, or a model failed on it. */
    data class Failed(val cause: Throwable) : Detection
}
