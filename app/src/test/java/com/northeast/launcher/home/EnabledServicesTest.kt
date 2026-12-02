package com.northeast.launcher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnabledServicesTest {

    private val me = "com.northeast.launcher/com.northeast.launcher.home.HomeButtonService"
    private val other = "com.example.reader/com.example.reader.ReaderService"

    @Test
    fun addsToEmptyOrNullSetting() {
        assertEquals(me, EnabledServices.add(null, me))
        assertEquals(me, EnabledServices.add("", me))
        assertEquals(me, EnabledServices.add("null", me))
    }

    @Test
    fun keepsOtherServicesAndDoesNotDuplicate() {
        assertEquals("$other:$me", EnabledServices.add(other, me))
        assertEquals("$other:$me", EnabledServices.add("$other:$me", me))
    }

    @Test
    fun recognizesShortClassNames() {
        val short = "com.northeast.launcher/.home.HomeButtonService"
        assertTrue(EnabledServices.contains(short, me))
        assertEquals(me, EnabledServices.add(short, me))
        assertFalse(EnabledServices.contains(other, me))
    }

    @Test
    fun removesOnlyOurService() {
        assertEquals(other, EnabledServices.remove("$other:$me", me))
        assertNull(EnabledServices.remove(me, me))
        assertEquals(other, EnabledServices.remove(other, me))
    }

    @Test
    fun debugAndReleaseAreDifferentServices() {
        val debug = "com.northeast.launcher.debug/com.northeast.launcher.home.HomeButtonService"
        assertEquals("$debug:$me", EnabledServices.add(debug, me))
        assertFalse(EnabledServices.contains(debug, me))
    }
}
