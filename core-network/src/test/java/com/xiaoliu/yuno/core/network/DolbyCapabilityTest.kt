package com.xiaoliu.yuno.core.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyCapabilityTest {
    @Test
    fun recognizesCanonicalAtmosFlavorNames() {
        assertTrue(DolbyCapability.isAtmosFlavor("audio/eac3-joc"))
        assertTrue(DolbyCapability.isAtmosFlavor("eac3-atmos"))
        assertTrue(DolbyCapability.isAtmosFlavor("audio/ac4"))
        assertTrue(DolbyCapability.isAtmosFlavor("dolby-atmos"))
    }

    @Test
    fun doesNotTreatOrdinaryLosslessOrAacAsAtmos() {
        assertFalse(DolbyCapability.isAtmosFlavor("28:ctrp256"))
        assertFalse(DolbyCapability.isAtmosFlavor("alac-48khz"))
        assertFalse(DolbyCapability.isAtmosFlavor(null))
    }
}
