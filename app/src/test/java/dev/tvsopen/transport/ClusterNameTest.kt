// Pins the advertised-name signal that classifies a scan result as a
// likely cluster. Measured prefixes: `TVSBT…` on the clusters this app
// was built against, `TVSLE…` on a 2018 Ntorq 125 Race Edition
// (issue #41) — the LE name previously classified "not a cluster",
// was excluded by the SmartXonnect filter, and preselected no model.

package dev.tvsopen.transport

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterNameTest {

    private val re = ScooterScanner.CLUSTER_NAME_RE

    @Test
    fun `current cluster prefixes match`() {
        for (name in listOf("TVSBT000000", "TVS BT1234", "TVSBT", "tvsbt42")) {
            assertTrue("$name should read as a likely cluster", re.containsMatchIn(name))
        }
    }

    @Test
    fun `older TVSLE clusters match`() {
        for (name in listOf("TVSLE00494421", "TVS LE1234", "tvsle42")) {
            assertTrue("$name should read as a likely cluster", re.containsMatchIn(name))
        }
    }

    @Test
    fun `unrelated names do not match`() {
        for (name in listOf("TVS Motor", "Yamaha BT", "Some TV", "BT Speaker", "TVS")) {
            assertFalse("$name must not read as a likely cluster", re.containsMatchIn(name))
        }
    }
}
