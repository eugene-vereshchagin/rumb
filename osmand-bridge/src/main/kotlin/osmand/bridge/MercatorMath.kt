package osmand.bridge

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/** Координаты OsmAnd: 31-битная сетка Меркатора (как в MapUtils.get31TileNumberX/Y). */
object MercatorMath {
    private const val MAX = 2147483648.0 // 2^31

    fun x31(lon: Double): Int = ((lon + 180.0) / 360.0 * MAX).toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

    fun y31(lat: Double): Int {
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        val y = (1.0 - ln(tan(r) + 1.0 / kotlin.math.cos(r)) / PI) / 2.0
        return (y * MAX).toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    }

    fun lon(x31: Int): Double = x31 / MAX * 360.0 - 180.0

    fun lat(y31: Int): Double = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y31 / MAX))))

    /** Сколько единиц 31-битной сетки в одном пикселе при зуме [zoom] и размере тайла [tileSizePx]. */
    fun unitsPerPixel(zoom: Float, tileSizePx: Float = 256f): Double = 2.0.pow(31.0 - zoom) / tileSizePx

    /** Метров в одной единице 31-битной сетки на широте [lat]. */
    fun metersPerUnit31(lat: Double): Double = 2 * Math.PI * 6378137.0 * Math.cos(Math.toRadians(lat)) / 2.0.pow(31.0)
}
