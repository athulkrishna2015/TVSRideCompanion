// OsmLinks and KofiWidget are pure URL/HTML building, pinned here so a
// refactor cannot silently point the map's OSM actions (or the support
// button) at the wrong place.

package dev.tvsopen.nav.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmLinksTest {

    private val at = LatLon(11.01, -0.11)

    @Test
    fun `login and account urls are the osm dot org pages`() {
        assertEquals("https://www.openstreetmap.org/login", OsmLinks.loginUrl())
        assertEquals("https://www.openstreetmap.org/user", OsmLinks.accountUrl())
    }

    @Test
    fun `editor url centres the osm editor on the point`() {
        assertEquals(
            "https://www.openstreetmap.org/edit#map=18/11.01/-0.11",
            OsmLinks.editorUrl(at),
        )
    }

    @Test
    fun `editor and note zoom are clamped to what osm dot org serves`() {
        assertEquals(
            "https://www.openstreetmap.org/edit#map=19/11.01/-0.11",
            OsmLinks.editorUrl(at, zoom = 99),
        )
        assertEquals(
            "https://www.openstreetmap.org/note/new#map=1/11.01/-0.11",
            OsmLinks.noteUrl(at, zoom = 0),
        )
    }

    @Test
    fun `note url starts a new note at the point`() {
        assertEquals(
            "https://www.openstreetmap.org/note/new#map=18/11.01/-0.11",
            OsmLinks.noteUrl(at),
        )
    }

    @Test
    fun `place url drops a marker on the osm website`() {
        assertEquals(
            "https://www.openstreetmap.org/?mlat=11.01&mlon=-0.11#map=18/11.01/-0.11",
            OsmLinks.placeUrl(at),
        )
    }

    @Test
    fun `coordinates format without trailing zeros`() {
        assertEquals(
            "https://www.openstreetmap.org/edit#map=18/11/-0.12",
            OsmLinks.editorUrl(LatLon(11.0, -0.12)),
        )
    }

    @Test
    fun `ko-fi widget html loads ko-fi script for the project account`() {
        val html = KofiWidget.html()
        assertTrue(html.contains("https://storage.ko-fi.com/cdn/widget/Widget_2.js"))
        assertTrue(html.contains("kofiwidget2.init('Support me on Ko-fi', '#72a4f2', 'D1D01W6NQT')"))
        assertTrue(html.contains("kofiwidget2.draw()"))
        assertEquals("https://ko-fi.com/D1D01W6NQT", KofiWidget.PAGE_URL)
    }
}
