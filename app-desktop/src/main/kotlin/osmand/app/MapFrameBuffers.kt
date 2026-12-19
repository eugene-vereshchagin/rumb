package osmand.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import osmand.bridge.FrameTarget
import java.util.concurrent.atomic.AtomicLong

/** Кадр для показа: [seq] отличает кадры, лежащие в одном и том же буфере. */
class ShownFrame(val image: ImageBitmap, val seq: Long)

/**
 * Два постоянных буфера кадра карты в памяти Skia. Поток отрисовки читает кадр с видеокарты
 * прямо в свободный буфер ([acquire]), интерфейс рисует другой: без выделений и копий на кадр
 * (раньше на кадр 4K — несколько копий и два новых буфера по 32 МБ нативной памяти, которую
 * освобождает только сборщик мусора).
 *
 * Буферы помечены неизменяемыми: тогда Compose рисует их без копирования
 * (Image.makeFromBitmap делит пиксели). Пишем в них только мы, в свободный буфер.
 * Свободен он, когда интерфейс уже нарисовал последний выданный кадр ([drawn]).
 */
class MapFrameBuffers : FrameTarget {
    private var bitmaps: Array<Bitmap>? = null
    private var images: Array<ImageBitmap>? = null
    private var w = 0
    private var h = 0
    private var front = 0
    private var back = 1
    private val published = AtomicLong(0)
    private val drawnSeq = AtomicLong(0)

    override fun canAccept(): Boolean = drawnSeq.get() >= published.get()

    override fun acquire(width: Int, height: Int): Long {
        if (width != w || height != h || bitmaps == null) {
            // старые буферы не закрываем: интерфейс может ещё рисовать прежний кадр; их соберёт GC
            val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            val b = Array(2) { Bitmap().apply { check(allocPixels(info)) { "буфер кадра ${width}×$height" }; setImmutable() } }
            bitmaps = b
            images = Array(2) { b[it].asComposeImageBitmap() }
            w = width; h = height
            front = 0; back = 1
        }
        return bitmaps!![back].peekPixels()!!.addr
    }

    /** Поток отрисовки: кадр в буфере из [acquire] готов. */
    fun publish(): ShownFrame {
        front = back
        back = 1 - front
        return ShownFrame(images!![front], published.incrementAndGet())
    }

    /** Интерфейс: кадр нарисован, второй буфер свободен. */
    fun drawn(f: ShownFrame) {
        drawnSeq.accumulateAndGet(f.seq, ::maxOf)
    }
}
