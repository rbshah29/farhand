package dev.mediaremote

import dev.mediaremote.data.DeviceRole
import dev.mediaremote.ui.MainTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceRoleTest {
    @Test fun savedRolesAreReadBack() {
        DeviceRole.entries.forEach { assertEquals(it, DeviceRole.from(it.name)) }
        assertNull(DeviceRole.from(null))
        assertNull(DeviceRole.from("something else"))
    }

    @Test fun aControlledDeviceHasNoRemotes() {
        val tabs = MainTab.of(DeviceRole.CONTROLLED)
        assertFalse(MainTab.DASHBOARD in tabs || MainTab.DEVICES in tabs)
        assertTrue(MainTab.SETTINGS in tabs)
    }

    @Test fun controllersStartOnTheDashboard() {
        listOf(DeviceRole.CONTROLS, DeviceRole.BOTH).forEach { assertEquals(MainTab.DASHBOARD, MainTab.of(it).first()) }
    }
}
