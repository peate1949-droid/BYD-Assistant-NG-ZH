package com.bydassistantng.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GearStateTest {
    @Test
    fun gearNumbersAreReadAsTheCarsOwnFrameworkNamesThem() {
        assertEquals("P", GearState.name(GearState.PARK))
        assertEquals("R", GearState.name(GearState.REVERSE))
        assertEquals("N", GearState.name(GearState.NEUTRAL))
        assertEquals("D", GearState.name(GearState.DRIVE))
        assertEquals("unknown", GearState.name(null))
        assertEquals("unknown", GearState.name(9))
        assertTrue(GearState.isPark(1))
        assertFalse(GearState.isPark(4))
        assertFalse(GearState.isPark(null))
    }

    @Test
    fun onlyOpeningTheTrunkRequiresPark() {
        val trunk = checkNotNull(VehicleCommandRegistry.byId("trunk"))
        val open = checkNotNull((trunk.parameter as VehicleParameter.FixedEnum).options["open"])
        val stop = checkNotNull((trunk.parameter as VehicleParameter.FixedEnum).options["stop"])
        val close = checkNotNull((trunk.parameter as VehicleParameter.FixedEnum).options["close"])
        assertEquals(setOf(open), trunk.requiresParkValues)
        assertFalse(stop in trunk.requiresParkValues)
        assertFalse(close in trunk.requiresParkValues)
    }

    @Test
    fun theTrunkOpenIsAllowedOnlyWhenTheGearIsP() {
        val trunk = checkNotNull(VehicleCommandRegistry.byId("trunk"))
        assertNull(GearState.parkRefusal(trunk, GearState.PARK))
        for (gear in listOf(GearState.REVERSE, GearState.NEUTRAL, GearState.DRIVE)) {
            val refusal = GearState.parkRefusal(trunk, gear) as? VehicleDispatchResult.Failure
            assertNotNull("gear $gear", refusal)
            assertEquals(VehicleDispatchError.PRECONDITION_NOT_MET, refusal!!.error)
            assertTrue(refusal.detail!!, "P (Park)" in refusal.detail!! && GearState.name(gear) in refusal.detail!!)
        }
        val unknown = GearState.parkRefusal(trunk, null) as? VehicleDispatchResult.Failure
        assertNotNull(unknown)
        assertEquals(VehicleDispatchError.PRECONDITION_NOT_MET, unknown!!.error)
        assertTrue(unknown.detail!!, "gear could not be read" in unknown.detail!! && "P (Park)" in unknown.detail!!)
    }

    @Test
    fun driveModeRequestsAreHardDisabledByDefault() {
        assertFalse(DriveModeControl.REQUESTS_ENABLED)
    }
}
