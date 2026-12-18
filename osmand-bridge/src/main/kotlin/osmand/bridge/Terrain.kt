package osmand.bridge

import java.io.File

/** Слой рельефа поверх карты по файлам высот (как «Рельеф» в OsmAnd). */
enum class TerrainOverlay { NONE, HILLSHADE, SLOPE, HEIGHT }

/**
 * Рельеф по файлам высот OsmAnd (`<папка карт>/geotiff/Heightmap_*.tif`):
 * [relief] — объёмный (виден при наклоне карты), [exaggeration] — преувеличение высоты,
 * [shadows] — тени склонов на объёмном рельефе; [overlay] — цветной слой (отмывка,
 * крутизна, высота цветом) с прозрачностью [opacity]. [paletteDir] — палитры OsmAnd
 * (`hillshade_main_default.txt` и т. п.).
 */
data class Terrain(
    val relief: Boolean = false,
    val exaggeration: Float = 1f,
    val shadows: Boolean = true,
    val overlay: TerrainOverlay = TerrainOverlay.NONE,
    val opacity: Float = 0.5f,
    val paletteDir: File? = null,
)
