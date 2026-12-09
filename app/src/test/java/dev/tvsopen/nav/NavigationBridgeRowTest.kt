package dev.tvsopen.nav

import dev.tvsopen.protocol.VehicleModel
import org.junit.Assert.assertEquals
import org.junit.Test

/** Jupiter rows are 17 wide; the Ntorq rows are the asymmetric 10/12 pair. */
class NavigationBridgeRowTest {
    @Test
    fun `jupiter models use full-width rows`() {
        assertEquals(17 to 17, NavigationBridge.rowCharsFor(VehicleModel.JUPITER_110))
        assertEquals(17 to 17, NavigationBridge.rowCharsFor(VehicleModel.JUPITER_125))
    }

    @Test
    fun `ntorq models keep asymmetric rows`() {
        assertEquals(10 to 12, NavigationBridge.rowCharsFor(VehicleModel.NTORQ_125_RACE))
        assertEquals(10 to 12, NavigationBridge.rowCharsFor(VehicleModel.NTORQ))
    }
}
