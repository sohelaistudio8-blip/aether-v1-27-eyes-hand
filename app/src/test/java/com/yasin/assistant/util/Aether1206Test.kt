package com.yasin.assistant.util

import com.yasin.assistant.core.OfflineCommand
import com.yasin.assistant.core.OfflineCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.20.6: eyes (screen read rules), YouTube ads, offline commands, Stop switch, "any message". */
class Aether1206Test {

    // ---- Eyes: top bar chrome is never a chat name ----

    @Test
    fun chromeLabelsAreNeverChatRows() {
        for (c in listOf("WhatsApp", "Chats", "Search", "Updates", "Calls", "Settings", "New chat", "10:42", "চ্যাট", "খুঁজুন")) {
            assertTrue("chrome expected: $c", ScreenEye.isChrome(c))
            assertEquals("", ScreenEye.rowName(c))
        }
        assertEquals("Badsha M", ScreenEye.rowName("Badsha M\nok aschi"))
        assertFalse(ScreenEye.isChrome("Badsha M"))
    }

    @Test
    fun badshaAndBanglaNameBothMatch() {
        assertTrue(ScreenEye.score("Badsha", "Badsha M") >= 86)
        assertTrue(ScreenEye.score("Badsha M", "Badsha M") == 100)
        assertTrue(ScreenEye.score("badsha  m", "Badsha M") >= 96)
        // Bangla spelling of the same name compares through the Latin skeleton.
        assertTrue(ScreenEye.score("বাদশাহ এম", "Badsha M") >= ScreenEye.MATCH_THRESHOLD)
        assertTrue(ScreenEye.score("Badsha M", "বাদশাহ এম") >= ScreenEye.MATCH_THRESHOLD)
        assertTrue(ScreenEye.score("বাদশাহ", "বাদশাহ এম") >= 86)
        // Chrome never matches even when the query looks like it.
        assertEquals(0, ScreenEye.score("WhatsApp", "WhatsApp"))
    }

    @Test
    fun exactRowWinsOverFuzzyAndBestIndexPicksIt() {
        val rows = listOf("Badshah Fans", "Badsha M", "Rahim")
        assertEquals(1, ScreenEye.bestIndex("Badsha", rows)) // "Badsha M" (first token equal, 92) beats "Badshah Fans" (86)
        val rows2 = listOf("Rahim", "Badsha M", "Other")
        assertEquals(1, ScreenEye.bestIndex("badsha", rows2))
        assertEquals(-1, ScreenEye.bestIndex("Karim", rows2))
        assertEquals("Rahim, Badsha M", ScreenEye.seenList(listOf("Rahim", "Badsha M", "Rahim")))
    }

    // ---- YouTube ads ----

    @Test
    fun skipAndPanelLabelsAreRecognised() {
        assertTrue(YouTubeAd.isSkipLabel("Skip"))
        assertTrue(YouTubeAd.isSkipLabel("Skip Ad"))
        assertTrue(YouTubeAd.isSkipLabel("Skip 2 ads"))
        assertTrue(YouTubeAd.isSkipLabel("Skip ads ›"))
        assertTrue(YouTubeAd.isSkipLabel("বিজ্ঞাপন এড়িয়ে যান"))
        assertFalse(YouTubeAd.isSkipLabel("Skip to content in this long video title that is not an ad"))
        assertTrue(YouTubeAd.isPanelText("Sponsored"))
        assertTrue(YouTubeAd.isPanelText("Why this ad?"))
        assertTrue(YouTubeAd.isPanelText("Visit advertiser"))
        assertTrue(YouTubeAd.isCloseLabel("Close"))
        assertTrue(YouTubeAd.isCloseLabel("Dismiss"))
    }

    // ---- Offline command engine ----

    private fun p(s: String): OfflineCommand? = OfflineCommands.parse(s)

    @Test
    fun offlineDeviceCommands() {
        assertEquals(OfflineCommand.Kind.FLASHLIGHT_ON, p("torch on")!!.kind)
        assertEquals(OfflineCommand.Kind.FLASHLIGHT_OFF, p("flashlight off")!!.kind)
        assertEquals(OfflineCommand.Kind.FLASHLIGHT_OFF, p("টর্চ বন্ধ করো")!!.kind)
        assertEquals(OfflineCommand.Kind.ASK, p("torch")!!.kind)
        assertEquals(OfflineCommand.Kind.VOLUME_UP, p("volume up")!!.kind)
        assertEquals(OfflineCommand.Kind.VOLUME_DOWN, p("volume down koro")!!.kind)
        assertEquals(OfflineCommand.Kind.VOLUME_UP, p("ভলিউম বাড়াও")!!.kind)
        assertEquals(OfflineCommand.Kind.VOLUME_MUTE, p("volume mute")!!.kind)
        assertEquals(OfflineCommand.Kind.VOLUME_UNMUTE, p("unmute sound")!!.kind)
        val vs = p("volume 50%")!!
        assertEquals(OfflineCommand.Kind.VOLUME_SET, vs.kind)
        assertEquals(50, vs.percent)
        val br = p("brightness 70")!!
        assertEquals(OfflineCommand.Kind.BRIGHTNESS_SET, br.kind)
        assertEquals(70, br.percent)
        assertEquals(OfflineCommand.Kind.DND_ON, p("dnd on koro")!!.kind)
        assertEquals(OfflineCommand.Kind.DND_OFF, p("dnd off")!!.kind)
        assertEquals(OfflineCommand.Kind.WIFI_SETTINGS, p("wifi settings kholo")!!.kind)
        assertEquals(OfflineCommand.Kind.BLUETOOTH_SETTINGS, p("bluetooth settings")!!.kind)
        assertEquals(OfflineCommand.Kind.LOCK, p("phone lock koro")!!.kind)
        assertEquals(OfflineCommand.Kind.BACK, p("back koro")!!.kind)
        assertEquals(OfflineCommand.Kind.HOME, p("home e jao")!!.kind)
        assertEquals(OfflineCommand.Kind.RECENTS, p("recents")!!.kind)
        assertEquals(OfflineCommand.Kind.SCROLL_DOWN, p("scroll down")!!.kind)
        assertEquals(OfflineCommand.Kind.SCROLL_UP, p("উপরে স্ক্রল করো")!!.kind)
        assertEquals(OfflineCommand.Kind.NOTIFICATIONS, p("notification shade kholo")!!.kind)
        assertEquals(OfflineCommand.Kind.QUICK_SETTINGS, p("quick settings")!!.kind)
    }

    @Test
    fun offlineOpenAppTimeDateBattery() {
        assertEquals(OfflineCommand.Kind.OPEN_APP, p("open YouTube")!!.kind)
        assertEquals("youtube", p("open YouTube")!!.arg)
        assertEquals(OfflineCommand.Kind.OPEN_APP, p("WhatsApp kholo")!!.kind)
        assertEquals(OfflineCommand.Kind.CAMERA, p("ক্যামেরা খোলো")!!.kind)
        assertEquals(OfflineCommand.Kind.TIME, p("কয়টা বাজে")!!.kind)
        assertEquals(OfflineCommand.Kind.TIME, p("what time is it")!!.kind)
        assertEquals(OfflineCommand.Kind.DATE, p("আজ কী তারিখ")!!.kind)
        assertEquals(OfflineCommand.Kind.BATTERY, p("battery koto")!!.kind)
    }

    @Test
    fun offlineAlarmAndTimerWithBanglaDigits() {
        val a = p("alarm 7:30")!!
        assertEquals(OfflineCommand.Kind.SET_ALARM, a.kind)
        assertEquals(7, a.hour); assertEquals(30, a.minute)
        val bn = p("সকাল ৭টায় অ্যালার্ম দাও")!!
        assertEquals(OfflineCommand.Kind.SET_ALARM, bn.kind)
        assertEquals(7, bn.hour)
        assertEquals(OfflineCommand.Kind.ASK, p("alarm dao")!!.kind)
        val t = p("টাইমার ৫ মিনিট")!!
        assertEquals(OfflineCommand.Kind.SET_TIMER, t.kind)
        assertEquals(5, t.minutes)
        assertEquals(60, p("timer 1 hour")!!.minutes)
        assertEquals(OfflineCommand.Kind.ASK, p("timer dao")!!.kind)
    }

    @Test
    fun offlineCallAsksWhenTargetMissingAndNeverGuesses() {
        val c = p("call Badsha")!!
        assertEquals(OfflineCommand.Kind.CALL, c.kind)
        assertEquals("Badsha", c.target)
        val c2 = p("Badsha ke call dao")!!
        assertEquals(OfflineCommand.Kind.CALL, c2.kind)
        assertEquals("Badsha", c2.target)
        val num = p("call 01712345678")!!
        assertEquals(OfflineCommand.Kind.CALL, num.kind)
        assertEquals("01712345678", num.target)
        val ask = p("call dao")!!
        assertEquals(OfflineCommand.Kind.ASK, ask.kind)
        assertNotNull(ask.question)
        assertNull(p("phone guard scan koro"))
    }

    @Test
    fun offlineSmsAndMessageDraftWithConfirmationData() {
        val s = p("sms 01712345678 kemon acho")!!
        assertEquals(OfflineCommand.Kind.SMS, s.kind)
        assertEquals("01712345678", s.target)
        assertEquals("kemon acho", s.text)
        val ask1 = p("sms dao")!!
        assertEquals(OfflineCommand.Kind.ASK, ask1.kind)
        val s2 = p("Badsha ke sms: kemon acho")!!
        assertEquals(OfflineCommand.Kind.SMS, s2.kind)
        assertEquals("Badsha", s2.target)
        assertEquals("kemon acho", s2.text)

        val m = p("whatsapp e Badsha ke: kemon acho pathao")!!
        assertEquals(OfflineCommand.Kind.MESSAGE, m.kind)
        assertEquals("WhatsApp", m.arg)
        assertEquals("Badsha", m.target)
        assertEquals("kemon acho", m.text)
        val m2 = p("Telegram e Rahim ke hi pathao")!!
        assertEquals("Telegram", m2.arg)
        assertEquals("Rahim", m2.target)
        assertEquals("hi", m2.text)
        val ask2 = p("whatsapp e Badsha ke msg dao")!!
        assertEquals(OfflineCommand.Kind.ASK, ask2.kind)
        assertTrue(ask2.question.contains("কী লিখব"))
        // Ordinary chat is not an offline message command.
        assertNull(p("amar message ta peyechi"))
        assertNull(p("আজ অনেক মেসেজ পেয়েছি"))
        assertNull(p("কেমন আছো"))
    }

    @Test
    fun offlineNoteTaskAndOrdinaryChat() {
        val n = p("note: kemon acho")!!
        assertEquals(OfflineCommand.Kind.NOTE, n.kind)
        assertEquals("kemon acho", n.text)
        assertEquals("bazar korbo", p("note koro bazar korbo")!!.text)
        assertEquals(OfflineCommand.Kind.ASK, p("note koro")!!.kind)
        val t = p("task: report pathao")!!
        assertEquals(OfflineCommand.Kind.TASK, t.kind)
        assertEquals("report pathao", t.text)
        assertNull(p("kemon acho bhai"))
        assertNull(p("tell me a joke"))
    }

    // ---- "jekono kichu" / "যেকোনো কিছু" ----

    @Test
    fun genericMessageIsWrittenByAetherAndReplacesPlaceholder() {
        assertTrue(IntentRouter.isGenericMessage("jekono kichu"))
        assertTrue(IntentRouter.isGenericMessage("যেকোনো কিছু"))
        assertTrue(IntentRouter.isGenericMessage("anything"))
        assertFalse(IntentRouter.isGenericMessage("ami aschi"))
        val msg = IntentRouter.composeAnyMessage("Badsha")
        assertTrue(msg.contains("Badsha"))
        assertTrue(msg.length > 20)
        val tasks = IntentRouter.classify("Badsha ke msg dao jekono kichu")
        assertEquals(1, tasks.size)
        assertEquals(IntentRouter.Kind.SEND, tasks[0].kind)
        assertEquals("Badsha", tasks[0].target)
        assertTrue(tasks[0].message.contains("Badsha"))
        assertFalse(tasks[0].message.contains("jekono"))
        assertFalse(tasks[0].needsLlm)
        // A real body is never replaced.
        val real = IntentRouter.classify("Badsha ke msg dao ami aschi")
        assertEquals("ami aschi", real[0].message)
    }

    // ---- Stop switch ----

    @Test
    fun stopSwitchStaysStoppedUntilANewRunBegins() {
        RunControl.begin()
        assertFalse(RunControl.isStopped())
        RunControl.stop()
        assertTrue(RunControl.isStopped())
        assertTrue(RunControl.stoppedResult().contains("Stopped"))
        // A stopped run never starts by itself: only begin() clears the flag.
        assertTrue(RunControl.isStopped())
        RunControl.begin()
        assertFalse(RunControl.isStopped())
    }

    // ---- Version ----

    @Test
    fun versionIs1206() {
        val f = listOf(File("build.gradle"), File("app/build.gradle")).firstOrNull { it.exists() }
        assertNotNull(f)
        val text = f!!.readText()
        val vc = Regex("versionCode\\s+(\\d+)").find(text)!!.groupValues[1].toInt()
        val vn = Regex("versionName\\s+'([^']+)'").find(text)!!.groupValues[1]
        assertTrue(vc >= 47)
        assertTrue(vn == "1.20.7" || vn == "1.20.8" || vn == "1.20.9" || vn == "1.21.0" || vn == "1.22.0" || vn == "1.23.0" || vn == "1.24.0" || vn == "1.25.0" || vn == "1.26.0" || vn == "1.27.0")
    }
}
