package com.th4rv4.zukinav.thermal

import com.th4rv4.zukinav.thermal.ThermalSession.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideTempsTest {
    @Test fun aReadingComesBackAsItWas() {
        val s = Sample(1797933683774, 68)
        assertEquals(s, RideTemps.decode(RideTemps.encode(s)))
        assertNull(RideTemps.decode(""))
        assertNull(RideTemps.decode("1797933683774"))
        assertNull(RideTemps.decode("junk;68"))
    }

    @Test fun keepsEveryChangeAndASteadyEngineNowAndThen() {
        val a = Sample(0, 68)
        assertTrue(RideTemps.worthKeeping(null, a))
        assertTrue(RideTemps.worthKeeping(a, Sample(5_000, 69)))
        assertFalse(RideTemps.worthKeeping(a, Sample(5_000, 68)))
        assertTrue(RideTemps.worthKeeping(a, Sample(15_000, 68)))
    }
}
