package io.github.andr3w7911.hitokoma.detection

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.system.Os
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp

/** Boxes the models are less sure of are left out. */
private const val MIN_SCORE = 0.5f

/** The fastest in the prototype's speed test, also compared to the phone's GPU and AI chip. */
private const val THREADS = 4

/** A model that's loaded, and takes up memory until it's closed. */
internal interface Model : AutoCloseable {
    fun detect(page: PagePixels): List<PageBox>
}

/** Finds panels with Komelia's rf-detr-nano. It finds far more of them in gray than in color. */
internal class PanelModel(file: File) : Model {
    private val input = floatBuffer(3 * SIZE * SIZE)
    private val session = Onnx.open(file)

    override fun detect(page: PagePixels): List<PageBox> {
        val gray = page.shrink(SIZE, gray = true)
        input.clear()
        for (channel in 0..2) for (value in gray) input.put((value / 255 - MEAN[channel]) / DEVIATION[channel])
        input.flip()
        return imageTensor(input, SIZE).use { image ->
            session.run(mapOf("input" to image)).use {
                panelBoxes(boxes = it.tensor("dets").floatBuffer, labels = it.tensor("labels").floatBuffer)
            }
        }
    }

    override fun close() = session.close()

    private companion object {
        const val SIZE = 384

        // What the model was trained with: the average of each color in its pictures, and how much it varies.
        val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val DEVIATION = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}

/** Finds whole speech balloons with ogkalu's detector-v4-s_int8. The lettering it also finds is left out. */
internal class BalloonModel(file: File) : Model {
    private val input = floatBuffer(3 * SIZE * SIZE)
    private val session = Onnx.open(file)

    override fun detect(page: PagePixels): List<PageBox> {
        val colors = page.shrink(SIZE, gray = false)
        input.clear()
        for (channel in 0..2) for (pixel in 0 until SIZE * SIZE) input.put(colors[pixel * 3 + channel] / 255)
        input.flip()
        val pageSize = LongBuffer.wrap(longArrayOf(page.width.toLong(), page.height.toLong()))
        return imageTensor(input, SIZE).use { image ->
            OnnxTensor.createTensor(Onnx.environment, pageSize, longArrayOf(1, 2)).use { size ->
                session.run(mapOf("images" to image, "orig_target_sizes" to size)).use {
                    balloonBoxes(
                        boxes = it.tensor("boxes").floatBuffer,
                        labels = it.tensor("labels").longBuffer,
                        scores = it.tensor("scores").floatBuffer,
                        width = page.width,
                        height = page.height,
                    )
                }
            }
        }
    }

    override fun close() = session.close()

    private companion object {
        const val SIZE = 640
    }
}

/**
 * [boxes] has the center, width and height of each box, as fractions of the page. [labels] has two numbers for each,
 * and the second says how sure the model is that it's a panel.
 */
internal fun panelBoxes(boxes: FloatBuffer, labels: FloatBuffer): List<PageBox> =
    (0 until boxes.remaining() / 4).mapNotNull { i ->
        val score = 1 / (1 + exp(-labels[i * 2 + 1]))
        val (x, y, width, height) = boxes.four(i)
        PageBox(x - width / 2, y - height / 2, x + width / 2, y + height / 2, score).takeIf { score >= MIN_SCORE }
    }

/** [boxes] has the four sides of each box, in pixels of the page. */
internal fun balloonBoxes(
    boxes: FloatBuffer,
    labels: LongBuffer,
    scores: FloatBuffer,
    width: Int,
    height: Int,
): List<PageBox> = (0 until scores.remaining()).mapNotNull { i ->
    val (left, top, right, bottom) = boxes.four(i)
    PageBox(left / width, top / height, right / width, bottom / height, scores[i])
        .takeIf { labels[i] == BALLOON && scores[i] >= MIN_SCORE }
}

/** The model's other labels are for lettering, inside and outside of balloons. */
private const val BALLOON = 0L

private fun FloatBuffer.four(i: Int) = List(4) { get(i * 4 + it) }

private fun floatBuffer(size: Int): FloatBuffer =
    ByteBuffer.allocateDirect(size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()

private fun imageTensor(pixels: FloatBuffer, size: Int): OnnxTensor =
    OnnxTensor.createTensor(Onnx.environment, pixels, longArrayOf(1, 3, size.toLong(), size.toLong()))

private fun OrtSession.Result.tensor(name: String) = get(name).get() as OnnxTensor

/** The only way to ONNX Runtime, which tells Microsoft how it's used unless that's turned off before it loads. */
private object Onnx {
    init {
        Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
    }

    val environment: OrtEnvironment = OrtEnvironment.getEnvironment()

    fun open(model: File): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(THREADS)
        environment.createSession(model.path, options)
    }
}
