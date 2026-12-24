package osmand.bridge

import java.io.File

/** Слой рельефа поверх карты по файлам высот (как «Рельеф» в OsmAnd). */
enum class TerrainOverlay { HILLSHADE, SLOPE, HEIGHT }

/**
 * Рельеф по файлам высот OsmAnd (`<папка карт>/geotiff/Heightmap_*.tif`):
 * [relief] — объёмный (виден при наклоне карты), [exaggeration] — преувеличение высоты,
 * [shadows] — тени склонов на объёмном рельефе; цветные слои (отмывка,
 * крутизна, высота цветом) — [MapLayer]. [paletteDir] — палитры OsmAnd
 * (`hillshade_main_default.txt` и т. п.).
 */
data class Terrain(
    val relief: Boolean = false,
    val exaggeration: Float = 1f,
    val shadows: Boolean = true,
    val paletteDir: File? = null,
)
