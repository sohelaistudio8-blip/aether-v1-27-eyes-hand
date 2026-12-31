package com.yasin.assistant.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.17: strict allowlist + input schema validation. */
class ActionGuardTest {

    @Test
    fun knownToolsAreAllowedAndUnknownRejected() {
        assertTrue(ActionGuard.allowed("phone_control"))
        assertTrue(ActionGuard.allowed("set_reminder"))
        assertFalse(ActionGuard.allowed("run_shell"))
        assertFalse(ActionGuard.allowed("eval_code"))
        val r = ActionGuard.validate("eval_code", emptyMap())
        assertFalse(r.ok)
        assertTrue(r.reasonBn.contains("অনুমোদিত"))
    }

    @Test
    fun requiredArgumentIsChecked() {
        val r = ActionGuard.validate("send_message", mapOf("app" to "whatsapp", "target" to "Badsha"))
        assertFalse(r.ok)
        assertTrue(r.reason.contains("missing_message"))
        val ok = ActionGuard.validate("send_message", mapOf("app" to "whatsapp", "target" to "Badsha", "message" to "hi"))
        assertTrue(ok.ok)
    }

    @Test
    fun intRangeIsChecked() {
        assertFalse(ActionGuard.validate("set_reminder", mapOf("message" to "tea", "minutes" to 0)).ok)
        assertFalse(ActionGuard.validate("set_reminder", mapOf("message" to "tea", "minutes" to 99999)).ok)
        assertTrue(ActionGuard.validate("set_reminder", mapOf("message" to "tea", "minutes" to 10)).ok)
        assertFalse(ActionGuard.validate("phone_control", mapOf("action" to "brightness", "percent" to 150)).ok)
        assertTrue(ActionGuard.validate("phone_control", mapOf("action" to "brightness", "percent" to 50)).ok)
    }

    @Test
    fun typeAndChoiceAreChecked() {
        assertFalse(ActionGuard.validate("set_alarm", mapOf("hour" to "ten", "minute" to 30)).ok)
        assertFalse(ActionGuard.validate("press", mapOf("button" to "power")).ok)
        assertTrue(ActionGuard.validate("press", mapOf("button" to "back")).ok)
        assertFalse(ActionGuard.validate("scroll", mapOf("direction" to "left")).ok)
    }

    @Test
    fun unknownArgumentIsRejected() {
        val r = ActionGuard.validate("open_app", mapOf("app" to "youtube", "sudo" to "yes"))
        assertFalse(r.ok)
        assertTrue(r.reason.contains("unknown_arg"))
    }

    @Test
    fun riskAndPermissionsAreDeclared() {
        assertTrue(ActionGuard.risk("send_message") == "high")
        assertTrue(ActionGuard.risk("phone_guard") == "low")
        assertTrue(ActionGuard.specs["make_call"]!!.permissions.contains("CALL_PHONE"))
        assertTrue(ActionGuard.specs["look_camera"]!!.permissions.contains("CAMERA"))
        assertTrue(ActionGuard.specs["memory_save"]!!.confirm)
    }
}
