package dev.tvsopen.nav

import dev.tvsopen.protocol.VehicleModel
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Jupiter rows are 17 wide. On the Ntorq, line 1 is firmware-rendered
 * distance, so both app text channels target the one 12-character line.
 */
class NavigationBridgeRowTest {
    @Test
    fun `jupiter models use full-width rows`() {
        assertEquals(17 to 17, NavigationBridge.rowCharsFor(VehicleModel.JUPITER_110))
        assertEquals(17 to 17, NavigationBridge.rowCharsFor(VehicleModel.JUPITER_125))
    }

    @Test
    fun `ntorq models build both text channels for the 12-char free-text line`() {
        assertEquals(12 to 12, NavigationBridge.rowCharsFor(VehicleModel.NTORQ_125_RACE))
        assertEquals(12 to 12, NavigationBridge.rowCharsFor(VehicleModel.NTORQ))
    }
}
