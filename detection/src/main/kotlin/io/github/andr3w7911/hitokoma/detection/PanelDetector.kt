package io.github.andr3w7911.hitokoma.detection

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

    /** A model couldn't be loaded, or not used on this page. */
    data class Failed(val cause: Throwable) : Detection
}
