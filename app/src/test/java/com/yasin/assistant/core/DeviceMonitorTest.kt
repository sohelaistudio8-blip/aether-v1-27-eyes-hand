package com.yasin.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.17: device monitor pressure rules. */
class DeviceMonitorTest {

    @Test
    fun pressureThresholds() {
        assertEquals("normal", DeviceMonitor.pressureOf(900, 4000))
        assertEquals("medium", DeviceMonitor.pressureOf(600, 4000))
        assertEquals("high", DeviceMonitor.pressureOf(200, 4000))
        assertEquals("unknown", DeviceMonitor.pressureOf(0, 0))
    }

    @Test
    fun pressureBanglaLabels() {
        assertEquals("বেশি চাপ", DeviceMonitor.pressureBn("high"))
        assertEquals("স্বাভাবিক", DeviceMonitor.pressureBn("normal"))
        assertEquals("জানা যায়নি", DeviceMonitor.pressureBn("other"))
    }
}
