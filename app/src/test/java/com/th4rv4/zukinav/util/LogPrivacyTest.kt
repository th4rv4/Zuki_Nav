package com.th4rv4.zukinav.util

import com.th4rv4.zukinav.alerts.Alert
import com.th4rv4.zukinav.alerts.forLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LogPrivacyTest {

    @Test fun mapsTextKeepsItsShapeButNotNames() {
        assertEquals("Turn right onto ▪ ▪", LogPrivacy.maskWords("Turn right onto Mall Road"))
        assertEquals("Toward ▪", LogPrivacy.maskWords("Toward Sutrehr"))
        assertEquals("18 min · 12 km · 6:42 PM", LogPrivacy.maskWords("18 min · 12 km · 6:42 PM"))
        assertEquals("350 m", LogPrivacy.maskWords("350 m"))
        assertEquals("At the roundabout, take the 2nd exit onto NH154", LogPrivacy.maskWords("At the roundabout, take the 2nd exit onto NH154"))
        assertEquals(null, LogPrivacy.maskWords(null))
        assertEquals("Missed voice call", LogPrivacy.maskWords("Missed voice call"))
        assertEquals("2 missed calls from ▪", LogPrivacy.maskWords("2 missed calls from Akshat"))
    }

    @Test fun alertsNeverNameAnyone() {
        val all = listOf(
            Alert.Ringing("Akshat", true), Alert.Answered("Akshat", false),
            Alert.Missed("Akshat", 2, true), Alert.Message("Akshat", 1, true, fleeting = true),
            Alert.ClearMissed, Alert.ClearMessages,
        )
        all.forEach { assertFalse(it.forLog(), "Akshat" in it.forLog()) }
        assertEquals("Message (WhatsApp, 1 unread, passing)", Alert.Message("Akshat", 1, true, fleeting = true).forLog())
        assertEquals("Missed (phone, 2 missed)", Alert.Missed("Akshat", 2, false).forLog())
    }

    @Test fun olderLinesAreCleaned() {
        assertEquals(
            "12:28:54.415 [Alert] Message(sender=▪, count=1, whatsapp=true, fleeting=false)",
            LogPrivacy.scrubOld("12:28:54.415 [Alert] Message(sender=Akshat Guleria, count=1, whatsapp=true, fleeting=false)"),
        )
        assertEquals(
            "09:12:01.000 [Maps] title=\"350 m\" text=\"Turn right onto ▪ ▪\" sub=\"null\" -> RIGHT [arrow]",
            LogPrivacy.scrubOld("09:12:01.000 [Maps] title=\"350 m\" text=\"Turn right onto Mall Road\" sub=\"null\" -> RIGHT [arrow]"),
        )
        assertEquals(
            "10:00:00.000 [Parking] Parked spot saved",
            LogPrivacy.scrubOld("10:00:00.000 [Parking] Parked spot saved near Sutrehr, Himachal Pradesh"),
        )
        assertEquals(
            "10:00:00.000 [Dash] -> ▪ (alert)",
            LogPrivacy.scrubOld("10:00:00.000 [Dash] -> AB 12 4F 6D (alert)"),
        )
        assertEquals(
            "10:00:00.000 [Dash] -> hello (Gixxer SF 250)",
            LogPrivacy.scrubOld("10:00:00.000 [Dash] -> 41 54 48 41 52 56 41 00 (hello, Gixxer SF 250)"),
        )
        // Lines without personal details stay as they were.
        val plain = "10:00:00.000 [BLE] Connected (status 0), requesting MTU 250"
        assertEquals(plain, LogPrivacy.scrubOld(plain))
    }
}
