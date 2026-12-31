package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.16: message vs call routing in Bangla, Banglish and English. */
class IntentRouterTest {

    @Test
    fun msgDiteIsSendNotCall() {
        val tasks = IntentRouter.classify("Badsha M ke WhatsApp e msg dite bolo ami aschi")
        assertEquals(1, tasks.size)
        val t = tasks[0]
        assertEquals(IntentRouter.Kind.SEND, t.kind)
        assertEquals("WhatsApp", t.app)
        assertEquals("Badsha M", t.target)
        assertEquals("ami aschi", t.message)
        assertFalse(t.needsLlm)
    }

    @Test
    fun messagePathaoAndTextKoroAreSend() {
        for (s in listOf(
            "Badsha ke message pathao ami kal asbo",
            "Badsha ke likhe pathao ami kal asbo",
            "Badsha ke text koro ami kal asbo",
            "Badsha ke msg dao ami kal asbo"
        )) {
            val tasks = IntentRouter.classify(s)
            assertEquals(s, 1, tasks.size)
            assertEquals(s, IntentRouter.Kind.SEND, tasks[0].kind)
            assertEquals(s, "Badsha", tasks[0].target)
        }
    }

    @Test
    fun callWordsAreCall() {
        for (s in listOf(
            "Badsha ke call dao",
            "Badsha M ke phone koro",
            "Badsha ke ring dao",
            "Badsha ke call koro"
        )) {
            val tasks = IntentRouter.classify(s)
            assertEquals(s, 1, tasks.size)
            assertEquals(s, IntentRouter.Kind.CALL, tasks[0].kind)
            assertEquals(s, "Badsha M".let { if (s.contains("Badsha M")) it else "Badsha" }, tasks[0].target)
        }
    }

    @Test
    fun banglaMessageAndCall() {
        val send = IntentRouter.classify("বদশা এম কে হোয়াটসঅ্যাপে মেসেজ দাও")
        assertEquals(1, send.size)
        assertEquals(IntentRouter.Kind.SEND, send[0].kind)
        assertEquals("WhatsApp", send[0].app)
        assertEquals("বদশা এম", send[0].target)

        val call = IntentRouter.classify("বদশা এম কে কল দাও")
        assertEquals(1, call.size)
        assertEquals(IntentRouter.Kind.CALL, call[0].kind)
        assertEquals("বদশা এম", call[0].target)
    }

    @Test
    fun mixedSentenceKeepsSpokenOrder() {
        val tasks = IntentRouter.classify("Badsha ke msg dao ar Rahim ke call dao")
        assertEquals(2, tasks.size)
        assertEquals(IntentRouter.Kind.SEND, tasks[0].kind)
        assertEquals("Badsha", tasks[0].target)
        assertEquals(IntentRouter.Kind.CALL, tasks[1].kind)
        assertEquals("Rahim", tasks[1].target)
    }

    @Test
    fun callDaoAfterTriggerFindsTheName() {
        val tasks = IntentRouter.classify("call dao Badsha M ke")
        assertEquals(1, tasks.size)
        assertEquals(IntentRouter.Kind.CALL, tasks[0].kind)
        assertEquals("Badsha M", tasks[0].target)
    }

    @Test
    fun missingBodyNeedsTheModel() {
        val tasks = IntentRouter.classify("Badsha ke WhatsApp e msg dao")
        assertEquals(1, tasks.size)
        assertEquals(IntentRouter.Kind.SEND, tasks[0].kind)
        assertTrue(tasks[0].needsLlm)
    }

    @Test
    fun ordinaryChatIsNotATask() {
        assertTrue(IntentRouter.classify("ki bolso tui").isEmpty())
        assertTrue(IntentRouter.classify("nijeke scan kor").isEmpty())
        assertTrue(IntentRouter.classify("আজ কেমন আছো").isEmpty())
    }

    @Test
    fun angryRemarksAreRecognised() {
        assertTrue(IntentRouter.isRemark("ami tore bolci eita"))
        assertTrue(IntentRouter.isRemark("nijeke scan kor"))
        assertFalse(IntentRouter.isRemark("ami kal asbo"))
    }

    @Test
    fun bodyAfterCommaIsNotCut() {
        val tasks = IntentRouter.classify("Badsha M ke WhatsApp e msg dao, ami aschi")
        assertEquals(1, tasks.size)
        assertEquals(IntentRouter.Kind.SEND, tasks[0].kind)
        assertEquals("Badsha M", tasks[0].target)
        assertEquals("ami aschi", tasks[0].message)
        assertFalse(tasks[0].needsLlm)
    }

    @Test
    fun jeInsideTheBodyIsNotAMarker() {
        val tasks = IntentRouter.classify("Badsha ke msg dao ami je aschi")
        assertEquals(1, tasks.size)
        assertEquals("ami aschi", tasks[0].message)
        val likhe = IntentRouter.classify("Badsha ke likhe pathao ami aschi")
        assertEquals("ami aschi", likhe[0].message)
    }

    @Test
    fun questionsAreNotCommands() {
        assertTrue(IntentRouter.classify("ki msg pathao?").isEmpty())
        assertTrue(IntentRouter.classify("tui ki msg pathao").isEmpty())
        assertTrue(IntentRouter.classify("what message did you send").isEmpty())
    }

    @Test
    fun commaAndThenMixedSentenceKeepsOrder() {
        val tasks = IntentRouter.classify("msg dao, tarpor call dio")
        assertEquals(2, tasks.size)
        assertEquals(IntentRouter.Kind.SEND, tasks[0].kind)
        assertEquals(IntentRouter.Kind.CALL, tasks[1].kind)
        val withNames = IntentRouter.classify("Badsha ke msg dao tarpor Rahim ke call dao")
        assertEquals(2, withNames.size)
        assertEquals("Badsha", withNames[0].target)
        assertEquals("Rahim", withNames[1].target)
        assertEquals(IntentRouter.Kind.CALL, withNames[1].kind)
    }

    @Test
    fun appNamesAreDetected() {
        assertEquals("WhatsApp", IntentRouter.detectApp("whatsapp e pathao"))
        assertEquals("imo", IntentRouter.detectApp("Imo te khujo"))
        assertEquals("homoges", IntentRouter.detectApp("keu nai").ifEmpty { "homoges" })
    }
}
