package com.yasin.assistant.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.17: workflow trigger/condition/verification/retry rules. */
class WorkflowEvalTest {

    private fun wf(
        trigger: String = "manual",
        below: Int = 0,
        condBat: Int = 0,
        condCharging: Int = 0,
        verify: String = "none",
        verifyParam: String = ""
    ) = Workflow(
        id = "t1", name = "Test", triggerType = trigger, triggerBatteryBelow = below,
        conditionBatteryMin = condBat, conditionCharging = condCharging,
        verifyType = verify, verifyParam = verifyParam
    )

    @Test
    fun triggersWork() {
        assertTrue(WorkflowEval.triggerMet(wf("manual"), 50, false))
        assertTrue(WorkflowEval.triggerMet(wf("scheduled"), 50, false))
        assertTrue(WorkflowEval.triggerMet(wf("battery", below = 20), 15, false))
        assertFalse(WorkflowEval.triggerMet(wf("battery", below = 20), 25, false))
        assertTrue(WorkflowEval.triggerMet(wf("charging"), 50, true))
        assertFalse(WorkflowEval.triggerMet(wf("charging"), 50, false))
    }

    @Test
    fun conditionsWork() {
        assertNull(WorkflowEval.conditionFailure(wf(condBat = 30), 50, false))
        assertNotNull(WorkflowEval.conditionFailure(wf(condBat = 30), 20, false))
        assertNotNull(WorkflowEval.conditionFailure(wf(condCharging = 1), 50, false))
        assertNull(WorkflowEval.conditionFailure(wf(condCharging = 1), 50, true))
        assertNotNull(WorkflowEval.conditionFailure(wf(condCharging = 2), 50, true))
        // battery trigger re-checked in conditions when no explicit battery minimum is set
        assertNotNull(WorkflowEval.conditionFailure(wf("battery", below = 20), 60, false))
        assertNull(WorkflowEval.conditionFailure(wf("battery", below = 20), 10, false))
    }

    @Test
    fun verificationWorks() {
        assertNull(WorkflowEval.verifyFailure(wf(), 50, false, ""))
        assertNull(WorkflowEval.verifyFailure(wf(verify = "battery_min", verifyParam = "30"), 50, false, ""))
        assertNotNull(WorkflowEval.verifyFailure(wf(verify = "battery_min", verifyParam = "30"), 20, false, ""))
        assertNull(WorkflowEval.verifyFailure(wf(verify = "charging"), 50, true, ""))
        assertNotNull(WorkflowEval.verifyFailure(wf(verify = "charging"), 50, false, ""))
        assertNull(WorkflowEval.verifyFailure(wf(verify = "app_open", verifyParam = "youtube"), 50, false, "com.google.android.youtube"))
        assertNotNull(WorkflowEval.verifyFailure(wf(verify = "app_open", verifyParam = "youtube"), 50, false, "com.android.settings"))
    }

    @Test
    fun retryLimitAndBackoff() {
        assertTrue(WorkflowEval.canRetry(0))
        assertTrue(WorkflowEval.canRetry(2))
        assertFalse(WorkflowEval.canRetry(3))
        assertEquals(15L, WorkflowEval.retryDelaySeconds(0))
        assertTrue(WorkflowEval.retryDelaySeconds(1) > WorkflowEval.retryDelaySeconds(0))
        assertTrue(WorkflowEval.retryDelaySeconds(5) >= 10L)
        assertTrue(WorkflowEval.ACTIONS.contains("device_action"))
        assertTrue(WorkflowEval.ACTIONS.contains("run_workflow"))
    }
}
