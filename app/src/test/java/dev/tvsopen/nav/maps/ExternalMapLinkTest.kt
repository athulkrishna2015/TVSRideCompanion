package dev.tvsopen.nav.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalMapLinkTest {

    // ---- geo: -------------------------------------------------------------

    @Test
    fun `geo coordinates become a point`() {
        assertEquals(
            ExternalDestination.Point("Map pin", LatLon(12.9716, 77.5946)),
            ExternalMapLink.fromViewData("geo:12.9716,77.5946"),
        )
    }

    @Test
    fun `geo query with parenthesised label becomes a labelled point`() {
        assertEquals(
            ExternalDestination.Point("MG Road", LatLon(12.9716, 77.5946)),
            ExternalMapLink.fromViewData("geo:0,0?q=12.9716,77.5946(MG Road)"),
        )
    }

    @Test
    fun `geo query place name becomes a search`() {
        assertEquals(
            ExternalDestination.Search("Kozhikode Beach"),
            ExternalMapLink.fromViewData("geo:0,0?q=Kozhikode+Beach"),
        )
    }

    @Test
    fun `geo coordinates out of range are rejected`() {
        assertNull(ExternalMapLink.fromViewData("geo:999,77.5"))
        assertNull(ExternalMapLink.fromViewData("geo:12.9,999"))
        assertNull(ExternalMapLink.fromViewData("geo:12.9"))
    }

    // ---- google https -------------------------------------------------------

    @Test
    fun `google place url gives name and coordinates`() {
        assertEquals(
            ExternalDestination.Point("Kozhikode Beach", LatLon(11.2588, 75.7804)),
            ExternalMapLink.fromViewData(
                "https://www.google.com/maps/place/Kozhikode+Beach/@11.2588,75.7804,17z",
            ),
        )
    }

    @Test
    fun `google directions destination coordinates become a point`() {
        assertEquals(
            ExternalDestination.Point("Destination", LatLon(11.8745, 75.3704)),
            ExternalMapLink.fromViewData(
                "https://www.google.com/maps/dir/?api=1&destination=11.8745,75.3704",
            ),
        )
    }

    @Test
    fun `google directions destination name becomes a search`() {
        assertEquals(
            ExternalDestination.Search("Calicut"),
            ExternalMapLink.fromViewData(
                "https://maps.google.com/maps/dir/?api=1&destination=Calicut",
            ),
        )
    }

    @Test
    fun `google search query param becomes a search`() {
        assertEquals(
            ExternalDestination.Search("petrol pump near me"),
            ExternalMapLink.fromViewData("https://www.google.com/maps/search/?api=1&query=petrol+pump+near+me"),
        )
    }

    @Test
    fun `short goo gl links cannot be resolved offline`() {
        assertNull(ExternalMapLink.fromViewData("https://maps.app.goo.gl/abc123XYZ"))
    }

    @Test
    fun `non google hosts and non maps paths are ignored`() {
        assertNull(ExternalMapLink.fromViewData("https://example.com/maps/@11.25,75.78"))
        assertNull(ExternalMapLink.fromViewData("https://www.google.com/search?q=calicut"))
        assertNull(ExternalMapLink.fromViewData("tel:+911234567890"))
        assertNull(ExternalMapLink.fromViewData(null))
        assertNull(ExternalMapLink.fromViewData(""))
    }

    // ---- shared text --------------------------------------------------------

    @Test
    fun `shared text with place name and short link searches the name`() {
        assertEquals(
            ExternalDestination.Search("Kozhikode Beach"),
            ExternalMapLink.fromSharedText("Kozhikode Beach https://maps.app.goo.gl/abc123XYZ"),
        )
    }

    @Test
    fun `shared geo token wins over surrounding text`() {
        assertEquals(
            ExternalDestination.Point("Map pin", LatLon(11.2588, 75.7804)),
            ExternalMapLink.fromSharedText("meet here geo:11.2588,75.7804"),
        )
    }

    @Test
    fun `shared full google url becomes a point`() {
        assertEquals(
            ExternalDestination.Point("Kozhikode Beach", LatLon(11.2588, 75.7804)),
            ExternalMapLink.fromSharedText(
                "see this https://www.google.com/maps/place/Kozhikode+Beach/@11.2588,75.7804,17z",
            ),
        )
    }

    @Test
    fun `plain shared place name becomes a search`() {
        assertEquals(
            ExternalDestination.Search("Kozhikode Beach"),
            ExternalMapLink.fromSharedText("Kozhikode Beach"),
        )
        assertNull(ExternalMapLink.fromSharedText("hi"))
        assertNull(ExternalMapLink.fromSharedText(null))
    }

    @Test
    fun `pinned data coordinates win over the viewport centre`() {
        assertEquals(
            ExternalDestination.Point("Test", LatLon(11.2588, 75.7804)),
            ExternalMapLink.fromViewData(
                "https://www.google.com/maps/place/Test/@11.2600,75.7800,17z/data=!3d11.2588!4d75.7804",
            ),
        )
    }

    @Test
    fun `spoofed hosts and userinfo tricks are rejected`() {
        assertNull(ExternalMapLink.fromViewData("https://google.com.evil.com/maps/@11.25,75.78"))
        assertNull(ExternalMapLink.fromViewData("https://evilgoogle.com/maps/@11.25,75.78"))
        assertNull(ExternalMapLink.fromViewData("https://google.com@evil.com/maps/@11.25,75.78"))
        assertNull(ExternalMapLink.fromViewData("https://www.google.com@evil.com/maps/@11.25,75.78"))
    }

    @Test
    fun `null island alone is not a destination`() {
        assertNull(ExternalMapLink.fromViewData("geo:0,0"))
        assertEquals(
            ExternalDestination.Point("Map pin", LatLon(11.2588, 75.7804)),
            ExternalMapLink.fromViewData("geo:0,0?q=11.2588,75.7804"),
        )
    }

    @Test
    fun `legacy dir path destination and daddr param parse`() {
        assertEquals(
            ExternalDestination.Search("Calicut"),
            ExternalMapLink.fromViewData("https://www.google.com/maps/dir/Kozhikode/Calicut/@11.25,75.78,12z"),
        )
        assertEquals(
            ExternalDestination.Point("Destination", LatLon(11.8745, 75.3704)),
            ExternalMapLink.fromViewData("https://www.google.com/maps?daddr=11.8745,75.3704"),
        )
    }

    @Test
    fun `oversized input is capped before parsing`() {
        assertNull(ExternalMapLink.fromViewData("geo:" + "x".repeat(3000) + ",1"))
    }

    @Test
    fun `control characters are stripped from labels`() {
        val dest = ExternalMapLink.fromViewData(
            "https://www.google.com/maps/place/Calicut%01Beach/@11.25,75.78,17z",
        ) as ExternalDestination.Point
        assertEquals("Calicut Beach", dest.label)
    }

    @Test
    fun `labels are capped`() {
        val long = "x".repeat(300)
        val dest = ExternalMapLink.fromViewData("https://www.google.com/maps/$long/@11.25,75.78")
        assertEquals(ExternalDestination.Point("Map pin", LatLon(11.25, 75.78)), dest)
        val search = ExternalMapLink.fromSharedText("y".repeat(300))
        assertEquals(120, (search as ExternalDestination.Search).label.length)
    }

    @Test
    fun `maps subdomain root query params parse without a maps path prefix`() {
        assertEquals(
            ExternalDestination.Point("Map pin", LatLon(12.9716, 77.5946)),
            ExternalMapLink.fromViewData("https://maps.google.com/?q=12.9716,77.5946"),
        )
        assertEquals(
            ExternalDestination.Point("Destination", LatLon(11.8745, 75.3704)),
            ExternalMapLink.fromViewData("https://maps.google.com/?daddr=11.8745,75.3704"),
        )
    }

    @Test
    fun `regional com-cc google domains are accepted while spoofed suffixes stay rejected`() {
        assertEquals(
            ExternalDestination.Point("Sydney", LatLon(-33.8688, 151.2093)),
            ExternalMapLink.fromViewData(
                "https://www.google.com.au/maps/place/Sydney/@-33.8688,151.2093,15z",
            ),
        )
        assertEquals(
            ExternalDestination.Point("Map pin", LatLon(-23.5505, -46.6333)),
            ExternalMapLink.fromViewData("https://maps.google.com.br/?q=-23.5505,-46.6333"),
        )
        assertNull(ExternalMapLink.fromViewData("https://google.com.evil.com/maps/@11.25,75.78"))
    }
}
