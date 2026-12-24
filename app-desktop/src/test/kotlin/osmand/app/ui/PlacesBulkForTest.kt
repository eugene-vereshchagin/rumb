package osmand.app.ui

import osmand.app.i18n.Strings
import osmand.app.places.PlacesController
import osmand.model.Track

/** Доступ к действиям списка из тестов контроллера. */
internal object PlacesBulkForTest {
    fun color(sel: PlacesSelection, c: PlacesController, l: List<Track>, color: String) =
        sel.changeTracks(c, l, "цвет", "", { now, o -> now.copy(color = o.color) }) { it.copy(color = color) }
    fun move(sel: PlacesSelection, c: PlacesController, l: List<Track>, folder: String, t: Strings) = sel.moveTracks(c, l, folder, t)
}
