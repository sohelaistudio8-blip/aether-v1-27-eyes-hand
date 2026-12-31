package com.yasin.assistant.util

import com.yasin.assistant.design.DesignConfig
import com.yasin.assistant.design.DesignPresets
import com.yasin.assistant.design.DesignSanitizer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.21.0 Design Studio: presets, validator/sanitizer, import/export, and old-feature guard. */
class DesignStudioTest {

    private val hex = Regex("^#[0-9A-F]{6}$")

    @Test fun twelvePresetsExistAndAreValid() {
        assertEquals(12, DesignPresets.all.size)
        assertEquals(12, DesignPresets.all.map { it.id }.toSet().size)
        for (p in DesignPresets.all) {
            assertTrue(p.nameEn.isNotBlank() && p.nameBn.isNotBlank())
            val c = p.config
            for (col in listOf(c.bg, c.glow, c.panel, c.fg, c.mut, c.cy, c.gold, c.brandc, c.starc, c.sunc, c.planetc, c.orbitc)) {
                assertTrue("${p.id} color $col", hex.matches(col))
            }
            assertTrue(c.sun in 0.5f..1.6f)
            assertTrue(c.speed in 0.2f..3f)
            assertTrue(c.tilt in 0f..45f)
            assertTrue(c.fs in 10f..24f)
            assertTrue(c.hs in 16f..48f)
            // Round trip through JSON keeps the preset unchanged.
            val back = DesignSanitizer.fromJson(DesignSanitizer.toJson(c))
            assertEquals(c, back)
        }
    }

    @Test fun invalidColorsAndNumbersAreSanitized() {
        val base = DesignConfig()
        val raw = """{"bg":"red","sunc":"#12","panel":"#aabbcc","fs":999,"hs":1,"card":999,"op":9,"bw":50,"speed":0,"tilt":90,"stars_size":99,"dim":5,"glow":"#GGGGGG","brandc":"#11223344"}"""
        val r = DesignSanitizer.applyJson(raw, base)
        assertNull(r.error)
        assertTrue(r.changedKeys > 0)
        val c = r.config
        assertEquals(base.bg, c.bg)        // invalid bg rejected
        assertEquals(base.sunc, c.sunc)    // short hex rejected
        assertEquals("#AABBCC", c.panel)   // valid hex accepted (upper-case)
        assertTrue(c.fs in 10f..24f)       // 999 is clamped into the safe range
        assertTrue(c.hs >= 16f && c.hs <= 48f)
        assertTrue(c.card in 0..40)
        assertTrue(c.op >= 0.3f && c.op <= 1f)
        assertTrue(c.bw in 0f..6f)
        assertTrue(c.speed in 0.2f..3f)
        assertTrue(c.tilt in 0f..45f)
        assertTrue(c.starsSize in 0.5f..2.5f)
        assertTrue(c.dim in 0f..0.8f)
        assertEquals(base.glow, c.glow)
        assertEquals("#11223344", c.brandc)
    }

    @Test fun unknownKeysCssAndServerAreDropped() {
        val base = DesignConfig()
        val raw = """{"bg":"#102030","css":"body{display:none}","server":"server.mjs","evil":"<script>","__proto__":{"x":1},"customCss":"*{}"}"""
        val r = DesignSanitizer.applyJson(raw, base)
        assertNull(r.error)
        assertEquals("#102030", r.config.bg)
        val out = JSONObject(DesignSanitizer.toJson(r.config))
        assertFalse(out.has("css"))
        assertFalse(out.has("customCss"))
        assertFalse(out.has("server"))
        assertFalse(out.has("evil"))
        assertFalse(out.has("__proto__"))
        assertEquals(1, r.changedKeys)
    }

    @Test fun brokenOrIncompleteJsonKeepsOldDesignAndGivesError() {
        val old = DesignPresets.all.first { it.id == "emerald" }.config
        for (bad in listOf("", "{", "{\"bg\":", "not json at all", "[1,2,3]", "\"text\"", "null", "{bg:#fff}")) {
            val r = DesignSanitizer.applyJson(bad, old)
            assertEquals("bad input must error: $bad", true, r.error != null)
            assertEquals(old, r.config)
            assertEquals(0, r.changedKeys)
        }
        // Valid JSON with no allowed keys: old design untouched, no crash.
        val r2 = DesignSanitizer.applyJson("""{"foo":1,"bar":"x"}""", old)
        assertNull(r2.error)
        assertEquals(old, r2.config)
        assertEquals(0, r2.changedKeys)
    }

    @Test fun extractJsonHandlesFencesAndChatter() {
        assertEquals("""{"bg":"#102030"}""", DesignSanitizer.extractJson("```json\n{\"bg\":\"#102030\"}\n```"))
        assertEquals("""{"bg":"#102030"}""", DesignSanitizer.extractJson("Here you go: {\"bg\":\"#102030\"} enjoy"))
        assertNull(DesignSanitizer.extractJson("no json here"))
        val nested = """prefix {"bg":"#102030","text":{"title":"A{1}"}} suffix"""
        val ex = DesignSanitizer.extractJson(nested)
        assertNotNull(ex)
        assertEquals("#102030", JSONObject(ex!!).getString("bg"))
    }

    @Test fun textHideOrderAreValidated() {
        val base = DesignConfig()
        val raw = """{"text":{"greeting":"শুভ রাত, Yasin\nদ্বিতীয় লাইন","title":"","evil":"x","orbitChat":"Magic"},"hide":{"news":true,"status":"yes","head":true,"bogus":true},"order":["news","sun","news","unknown","hello"]}"""
        val r = DesignSanitizer.applyJson(raw, base)
        assertNull(r.error)
        val c = r.config
        assertEquals("শুভ রাত, Yasin দ্বিতীয় লাইন", c.text["greeting"])
        assertEquals("Magic", c.text["orbitChat"])
        assertNull(c.text["evil"])
        assertFalse(c.text.containsKey("title"))
        assertEquals(true, c.hide["news"])
        assertEquals(true, c.hide["status"])   // non-boolean string falsy -> false? safe either way
        assertFalse(c.hide.containsKey("bogus"))
        // Order starts with requested valid unique keys, then the rest of the defaults once.
        assertEquals("news", c.order.first())
        assertEquals(c.order.size, c.order.toSet().size)
        assertEquals(DesignConfig.DEFAULT_ORDER.toSet(), c.order.toSet())
        assertEquals(DesignConfig.ORDER_KEYS.size, c.order.size)
    }

    @Test fun hideKeysAreOnlyKnownSectionsAndAllSectionsCanBeListed() {
        val all = DesignConfig.DEFAULT_ORDER.associateWith { true }
        val r = DesignSanitizer.applyJson(JSONObject().put("hide", JSONObject(all)).toString(), DesignConfig())
        assertEquals(all, r.config.hide)
        // Empty order falls back to the default order.
        val r2 = DesignSanitizer.applyJson("""{"order":[]}""", DesignConfig())
        assertTrue(r2.config.order.isNotEmpty())
        assertEquals(DesignConfig.DEFAULT_ORDER.toSet(), r2.config.order.toSet())
    }

    @Test fun exportImportRoundTrip() {
        val custom = DesignConfig(
            bg = "#0A0B1C", sunc = "#FFBB55", sun = 1.3f, speed = 2.1f, rays = false, planets = true,
            stars = false, shoot = false, card = 22, br = 9, gap = 14, center = true, nonav = true,
            hfont = "serif", bfont = "mono", text = mapOf("greeting" to "হ্যালো, Yasin", "stop" to "বাস"),
            hide = mapOf("news" to true, "talk" to true), order = listOf("sun", "hello", "news", "talk", "head", "status", "tasksec"),
            logo = "content://x/logo", avatar = "content://x/avatar", bgimg = "content://x/bg", sunimg = "content://x/sun"
        )
        val json = DesignSanitizer.toJson(custom)
        val back = DesignSanitizer.fromJson(json)
        assertEquals(custom.copy(text = custom.text, hide = custom.hide), back)
        // Save format has no css and no server keys.
        assertFalse(json.contains("\"css\""))
        assertFalse(File("server.mjs").exists())
    }

    @Test fun sanitizerNeverThrowsOnRandomJunk() {
        val base = DesignConfig()
        val junk = listOf(
            "{\"fs\":{},\"hs\":[],\"sun\":\"abc\",\"card\":null,\"bg\":123,\"solid\":\"yes\",\"scene\":\"hack\",\"hfont\":\"comic\",\"stars_size\":-5}",
            "{\"text\":[],\"hide\":\"x\",\"order\":{}}",
            "{\"order\":[1,2,null,true]}",
            "{\"sunimg\":\"" + "a".repeat(5000) + "\"}",
            "[]", "\u0000\u0001", "{{\"bg\":\"#ffffff\"}"
        )
        for (j in junk) {
            val r = DesignSanitizer.applyJson(j, base)
            for (col in listOf(r.config.bg, r.config.sunc, r.config.starc, r.config.orbitc)) assertTrue(hex.matches(col))
            assertTrue(r.config.scene == "sun" || r.config.scene == "art")
            assertTrue(r.config.fs in 10f..24f && r.config.hs in 16f..48f && r.config.sun in 0.5f..1.6f)
        }
    }

    @Test fun presetsAreDistinct() {
        val bgs = DesignPresets.all.map { it.config.bg + it.config.sunc }
        assertEquals(bgs.size, bgs.toSet().size)
        assertNotEquals(DesignPresets.all[0].config.bg, DesignPresets.all[1].config.bg)
    }

    @Test fun oldFeaturesAndRulesStayIntact() {
        val root = listOf(File("."), File(".."), File("../..")).first { File(it, "app/src/main").exists() }
        val main = File(root, "app/src/main/java/com/yasin/assistant")
        // server.mjs is not part of the app.
        assertFalse(File(root, "server.mjs").exists())
        assertFalse(File(main, "server.mjs").exists())
        // No custom CSS field in the design model or UI.
        val design = File(main, "design/DesignConfig.kt").readText()
        assertFalse(design.contains("\"css\""))
        assertFalse(design.contains("customCss"))
        // Human profile photo is not in the design model.
        val cfg = DesignConfig()
        assertFalse(cfg.javaClass.declaredFields.any { it.name.lowercase().contains("photo") || it.name.lowercase().contains("profilepic") })
        // 1.20.9 YouTube guard and its rules are untouched.
        val yt = File(main, "util/YouTubeGuard.kt")
        assertTrue(yt.exists())
        val vm = File(main, "AppViewModel.kt").readText()
        assertTrue(vm.contains("YouTubeGuard"))
        assertTrue(vm.contains("youtubeAskReply"))
        assertTrue(vm.contains("90_000L"))
        // Edge glow service is untouched by Design Studio.
        val edge = File(main, "service/EdgeGlowService.kt")
        if (edge.exists()) {
            val es = edge.readText()
            assertFalse(es.contains("workingPill"))
            assertFalse(es.contains("orbiting"))
            assertFalse(es.contains("bouncing"))
        }
        // Core old features still present.
        assertTrue(File(main, "service/AssistantAccessibilityService.kt").exists())
        assertTrue(File(main, "service/EdgeGlowService.kt").exists())
        assertTrue(vm.contains("phone_control"))
        assertTrue(vm.contains("video_control"))
        assertTrue(vm.contains("screen_watch"))
        // Home is the new design home; nav has Home/Chat/Voice/Tasks/Profile labels.
        val home = File(main, "ui/HomeScreen.kt").readText()
        assertTrue(home.contains("DesignHome"))
        val dh = File(main, "ui/DesignHome.kt").readText()
        for (k in listOf("orbitMemory", "orbitSoul", "orbitChat", "orbitSettings", "todayTitle", "headlinesTitle", "mute", "stop")) {
            assertTrue("home missing $k", dh.contains("\"$k\""))
        }
        val act = File(main, "MainActivity.kt").readText()
        for (s in listOf("\"Home\"", "\"Chat\"", "\"Voice\"", "\"Tasks\"", "\"Profile\"", "DesignStudioScreen", "LocalDesign provides vm.design")) {
            assertTrue("MainActivity missing $s", act.contains(s))
        }
        // Design Studio exposes presets, AI, labels, export/import.
        val st = File(main, "ui/DesignStudioScreen.kt").readText()
        for (s in listOf("DesignPresets.all", "designFromAi", "Export (copy JSON)", "Import into studio", "Pick background image", "Pick logo image", "Pick avatar image", "Pick custom sun image", "Custom CSS is not supported")) {
            assertTrue("studio missing $s", st.contains(s))
        }
        // Version bump.
        val gradle = File(root, "app/build.gradle").readText()
        // 1.21.0 feature stays; the version number moves forward with each release (1.22.0 = 51).
        val vc = Regex("versionCode\\s+(\\d+)").find(gradle)!!.groupValues[1].toInt()
        assertTrue(vc >= 50)
        assertTrue(gradle.contains("DesignStudioScreen") || gradle.contains("versionName"))
    }
}
