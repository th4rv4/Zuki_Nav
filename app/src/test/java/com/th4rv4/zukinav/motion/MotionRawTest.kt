package com.th4rv4.zukinav.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MotionRawTest {

    @Test fun rowsKeepTheirTimeAndNumbers() {
        assertEquals("G 1500000 0.0123 -0.0456 0.7890 3", RawRows.gyro(1_500_000, 0.01234, -0.04561, 0.789, 3))
        assertEquals("A 20 0.100 -9.810 0.250 2", RawRows.accel(20, 0.1, -9.81, 0.25, 2))
        assertEquals("N 20 0.000 0.000 1.235 1", RawRows.linear(20, 0.0, 0.0, 1.2349, 1))
    }

    @Test fun rotationWorksOutWWhenThePhoneLeavesItOut() {
        val three = RawRows.rotation(5, floatArrayOf(0f, 0f, 0.6f), 3)
        assertEquals("R 5 0.00000 0.00000 0.60000 0.80000 3", three)
        val four = RawRows.rotation(5, floatArrayOf(0f, 0f, 0.6f, 0.8f), 3)
        assertEquals(three, four)
    }

    @Test fun aGpsFixHasNoPlaceAndMissingNumbersAreDashes() {
        val row = RawRows.fix(1000, 990, 8.333, null, 270.0, null, 4.5, true, 1_700_000_000_000)
        assertEquals("P 1000 990 8.333 - 270.0 - 4.5 1 1700000000000", row)
        assertFalse(row.contains("lat") || row.contains("lng"))
        assertEquals(10, row.split(" ").size)
    }

    @Test fun headerKeepsOneValuePerKey() {
        val h = RawRows.header(listOf("phone" to "POCO X6 Pro", "app" to "2.9.5"))
        assertEquals("# phone=POCO_X6_Pro app=2.9.5", h)
    }

    @Test fun aFileStopsAtItsLimitWithANote() {
        val f = File.createTempFile("raw", ".txt")
        try {
            val w = RawWriter(f, capBytes = 60)
            repeat(10) { w.line("G 1 0.0000 0.0000 0.0000 3") }
            assertTrue(w.full)
            w.line("G 2 should not be written")
            w.close()
            val lines = f.readLines()
            assertTrue(lines.last().startsWith("# limit reached"))
            assertFalse(lines.any { it.contains("should not") })
        } finally { f.delete() }
    }

    @Test fun anAlreadyFullFileIsNotOpened() {
        val f = File.createTempFile("raw", ".txt")
        try {
            f.writeText("x".repeat(100))
            val w = RawWriter(f, capBytes = 50)
            assertTrue(w.full)
            w.line("G 1")
            assertEquals(100L, f.length())
        } finally { f.delete() }
    }

    @Test fun filesFollowTheirRide() {
        val d = Files.createTempDirectory("raw").toFile()
        try {
            File(d, "10_111.txt").writeText("a")
            File(d, "11_222.txt").writeText("b")
            File(d, "12_333.txt").writeText("c")
            assertEquals(10L, MotionRawStore.idOf(File(d, "10_111.txt")))
            assertNull(MotionRawStore.idOf(File(d, "notes.txt")))

            MotionRawStore.join(d, 10, 11)
            assertEquals(listOf("10_111.txt", "10_222.txt", "12_333.txt"), d.list()!!.sorted())

            MotionRawStore.delete(d, 10)
            assertEquals(listOf("12_333.txt"), d.list()!!.sorted())

            File(d, "13_444.txt").writeText("d")
            MotionRawStore.prune(d, keep = setOf(12L), recording = 13L)
            assertEquals(listOf("12_333.txt", "13_444.txt"), d.list()!!.sorted())
            MotionRawStore.prune(d, keep = emptySet(), recording = null)
            assertEquals(0, d.list()!!.size)
        } finally { d.deleteRecursively() }
    }

    @Test fun dashRow() {
        assertEquals("D 5000000 63", RawRows.dash(5_000_000, 63))
    }
}
