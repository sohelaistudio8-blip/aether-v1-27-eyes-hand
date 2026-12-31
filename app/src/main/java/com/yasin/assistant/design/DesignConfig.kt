package com.yasin.assistant.design

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 1.21.0 Design Studio: the whole home UI design in one data class (pure Kotlin, unit tested).
 * Custom CSS is not included on purpose (not safe or light on a phone).
 */
data class DesignConfig(
    val bg: String = "#07142A",
    val glow: String = "#FFB84D",
    val panel: String = "#0C1B33",
    val fg: String = "#F4F7FF",
    val mut: String = "#93A4C4",
    val cy: String = "#5CC8FF",
    val gold: String = "#F5C26B",
    val brandc: String = "#F5C26B",
    val solid: Boolean = false,
    val infield: String = "#102543",
    val hfont: String = "hind",
    val bfont: String = "system",
    val fs: Float = 14f,
    val hs: Float = 28f,
    val card: Int = 18,
    val op: Float = 0.86f,
    val rad: Int = 18,
    val bw: Float = 1f,
    val cglow: Float = 0.35f,
    val br: Int = 6,
    val gap: Int = 12,
    val center: Boolean = false,
    val nonav: Boolean = false,
    val nolabels: Boolean = false,
    val stars: Boolean = true,
    val starc: String = "#DDF0FF",
    val starsSize: Float = 1f,
    val twinkle: Boolean = true,
    val shoot: Boolean = true,
    val bgimg: String = "",
    val dim: Float = 0.25f,
    val scene: String = "sun",
    val hue: Int = 0,
    val sunc: String = "#F5C26B",
    val sun: Float = 1f,
    val sunglow: Float = 0.8f,
    val rays: Boolean = true,
    val planets: Boolean = true,
    val planetc: String = "#5CC8FF",
    val orbitc: String = "#F5C26B",
    val speed: Float = 1f,
    val tilt: Float = 18f,
    val sat: Boolean = true,
    val sunimg: String = "",
    val sunlabel: Boolean = true,
    val lh: Boolean = true,
    val logo: String = "",
    val avatar: String = "",
    val text: Map<String, String> = emptyMap(),
    val hide: Map<String, Boolean> = emptyMap(),
    val order: List<String> = DEFAULT_ORDER
) {
    companion object {
        val DEFAULT_ORDER = listOf("head", "hello", "talk", "sun", "status", "tasksec", "news")
        val SECTION_KEYS = DEFAULT_ORDER.toSet()
        val ORDER_KEYS = DEFAULT_ORDER
        val LABEL_KEYS = setOf(
            "title", "greeting", "tagline", "transcript", "orbitMemory", "orbitSoul", "orbitChat", "orbitSettings",
            "listening", "mute", "stop", "todayTitle", "todayEmpty", "headlinesTitle", "headlinesEmpty",
            "talkBtn", "designTitle", "designBtn", "aiLabel", "aiHint", "navHome"
        )
        val SCENES = setOf("sun", "art")
    }
}

/** 12 preset themes from the Design brief, all in the dark-blue/gold family or the named palettes. */
object DesignPresets {
    data class Preset(val id: String, val nameEn: String, val nameBn: String, val config: DesignConfig)

    private val base = DesignConfig()

    val all: List<Preset> = listOf(
        Preset("aether", "Aether Original", "AETHER অরিজিনাল", base),
        Preset("blackgold", "Black Gold", "ব্ল্যাক গোল্ড", base.copy(bg = "#060608", panel = "#111014", glow = "#F5C26B", gold = "#F5C26B", sunc = "#F5C26B", brandc = "#F5C26B", orbitc = "#F5C26B", cy = "#E8D9B0", fg = "#FFF8E7", mut = "#B7A98C")),
        Preset("emerald", "Royal Emerald", "রয়্যাল এমারেল্ড", base.copy(bg = "#04120E", panel = "#0A211A", glow = "#3FE0A0", gold = "#E9D18B", sunc = "#E9D18B", brandc = "#3FE0A0", orbitc = "#3FE0A0", cy = "#6FE7C0", planetc = "#6FE7C0")),
        Preset("crimson", "Crimson Night", "ক্রিমসন নাইট", base.copy(bg = "#16060A", panel = "#26101A", glow = "#FF6B7A", gold = "#FFB3A7", sunc = "#FF8A8A", brandc = "#FF6B7A", orbitc = "#FF8A8A", cy = "#FF9AA8", planetc = "#FFB3A7")),
        Preset("violet", "Violet Nebula", "ভায়োলেট নেবুলা", base.copy(bg = "#0C0820", panel = "#1A1238", glow = "#B58CFF", gold = "#E6D6FF", sunc = "#C9A6FF", brandc = "#B58CFF", orbitc = "#B58CFF", cy = "#9FD0FF", planetc = "#D6B8FF")),
        Preset("ocean", "Ocean Deep", "ওশিয়ান ডিপ", base.copy(bg = "#031426", panel = "#0A2238", glow = "#37C2FF", gold = "#BFE9FF", sunc = "#7FDBFF", brandc = "#37C2FF", orbitc = "#37C2FF", cy = "#5CC8FF", planetc = "#7FDBFF")),
        Preset("titanium", "Titanium", "টাইটানিয়াম", base.copy(bg = "#0C0F14", panel = "#181C24", glow = "#C9D3E0", gold = "#E3E8EF", sunc = "#DCE3EC", brandc = "#C9D3E0", orbitc = "#C9D3E0", cy = "#AFC2DC", planetc = "#C9D3E0")),
        Preset("matrix", "Matrix", "ম্যাট্রিক্স", base.copy(bg = "#020A04", panel = "#07170C", glow = "#3CFF7A", gold = "#B6FFCB", sunc = "#6CFF9E", brandc = "#3CFF7A", orbitc = "#3CFF7A", cy = "#7CFFB0", planetc = "#6CFF9E")),
        Preset("sunset", "Sunset", "সানসেট", base.copy(bg = "#1A0A12", panel = "#2B1320", glow = "#FF8A4D", gold = "#FFD08A", sunc = "#FF7A59", brandc = "#FF8A4D", orbitc = "#FFB07A", cy = "#FFC2A0", planetc = "#FFB07A")),
        Preset("pearl", "Pearl Light", "পার্ল লাইট", base.copy(bg = "#F3F5FA", panel = "#FFFFFF", glow = "#F0B860", gold = "#B07A18", sunc = "#F0B860", brandc = "#B07A18", orbitc = "#D9A441", cy = "#1E63B8", fg = "#101827", mut = "#51607A", solid = true, infield = "#E8EDF6", starc = "#FFFFFF", dim = 0f)),
        Preset("rose", "Rose Quartz", "রোজ কোয়ার্টজ", base.copy(bg = "#1A0C14", panel = "#2A1420", glow = "#FF8AB5", gold = "#FFD3E2", sunc = "#FF9EC4", brandc = "#FF8AB5", orbitc = "#FF9EC4", cy = "#FFB8D6", planetc = "#FFD3E2")),
        Preset("mint", "Mint Fresh", "মিন্ট ফ্রেশ", base.copy(bg = "#061714", panel = "#0C2722", glow = "#64F0C8", gold = "#D7FFF1", sunc = "#8CF5D6", brandc = "#64F0C8", orbitc = "#64F0C8", cy = "#7FF5DD", planetc = "#B7FFEA"))
    )

    fun byId(id: String): Preset? = all.firstOrNull { it.id == id }
}

/** Result of validating an AI/imported JSON design. [error] is null when the whole JSON was valid. */
data class DesignApplyResult(val config: DesignConfig, val error: String? = null, val changedKeys: Int = 0)

object DesignSanitizer {

    private val HEX = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
    private val ALLOWED_FONTS = setOf(
        "system", "hind", "notoSerifBn", "tiro", "baloo", "serif", "mono", "condensed", "casual", "cursive",
        "sans", "serifMono", "medium", "light"
    )
    private val KNOWN = setOf(
        "bg", "glow", "panel", "fg", "mut", "cy", "gold", "brandc", "solid", "in", "hfont", "bfont", "fs", "hs",
        "card", "op", "rad", "bw", "cglow", "br", "gap", "center", "nonav", "nolabels", "stars", "starc",
        "stars_size", "twinkle", "shoot", "bgimg", "dim", "scene", "hue", "sunc", "sun", "sunglow", "rays",
        "planets", "planetc", "orbitc", "speed", "tilt", "sat", "sunimg", "sunlabel", "lh", "logo", "avatar",
        "text", "hide", "order"
    )

    private fun hexOrNull(s: Any?): String? {
        if (s !is String) return null
        val t = s.trim()
        return if (HEX.matches(t)) t.uppercase() else null
    }

    private fun num(o: JSONObject, key: String, min: Float, max: Float, cur: Float): Float {
        val v = o.opt(key)
        if (v == null) return cur
        val d = when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        } ?: return cur
        if (d.isNaN() || d.isInfinite()) return cur
        if (d < min - 0.0001 || d > max + 0.0001) {
            // Clamp out-of-range numbers instead of rejecting the whole design.
            return d.coerceIn(min.toDouble(), max.toDouble()).toFloat()
        }
        return d.toFloat()
    }

    private fun intOf(o: JSONObject, key: String, min: Int, max: Int, cur: Int): Int {
        val v = o.opt(key)
        if (v == null) return cur
        val d = when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        } ?: return cur
        if (d.isNaN() || d.isInfinite()) return cur
        return d.coerceIn(min.toDouble(), max.toDouble()).roundToInt()
    }

    private fun boolOf(o: JSONObject, key: String, cur: Boolean): Boolean = when (val v = o.opt(key)) {
        is Boolean -> v
        is String -> when (v.trim().lowercase()) { "true", "1", "yes", "on" -> true; "false", "0", "no", "off" -> false; else -> cur }
        is Number -> v.toInt() != 0
        else -> cur
    }

    private fun strOf(o: JSONObject, key: String, cur: String, maxLen: Int = 400): String {
        val v = o.opt(key)
        if (v !is String) return cur
        return v.trim().replace("\n", " ").replace("\r", " ").take(maxLen)
    }

    /** Strip markdown code fences and pick the JSON object text from a model reply. */
    fun extractJson(reply: String): String? {
        var s = reply.trim()
        if (s.startsWith("```")) {
            val firstNl = s.indexOf('\n')
            if (firstNl > 0) s = s.substring(firstNl + 1)
            val endFence = s.lastIndexOf("```")
            if (endFence >= 0) s = s.substring(0, endFence)
        }
        val a = s.indexOf('{')
        val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return s.substring(a, b + 1).trim()
    }

    /**
     * Validate and merge a JSON design onto [base]. Invalid JSON / non-object keeps [base] untouched
     * and returns an error. Unknown keys are dropped. Colors must be hex, numbers are clamped.
     */
    fun applyJson(raw: String, base: DesignConfig): DesignApplyResult {
        val text = extractJson(raw)
            ?: return DesignApplyResult(base, "error: the AI reply did not contain a JSON design")
        val o = try { JSONObject(text) } catch (e: Exception) {
            return DesignApplyResult(base, "error: the design JSON is broken (${e.javaClass.simpleName})")
        }
        var changed = 0
        var c = base
        fun set(cond: Boolean, block: () -> DesignConfig) { if (cond) { c = block(); changed++ } }

        for (k in listOf("bg", "glow", "panel", "fg", "mut", "cy", "gold", "brandc", "starc", "sunc", "planetc", "orbitc")) {
            if (o.has(k)) {
                val h = hexOrNull(o.opt(k))
                if (h != null) set(true) {
                    when (k) {
                        "bg" -> c.copy(bg = h); "glow" -> c.copy(glow = h); "panel" -> c.copy(panel = h)
                        "fg" -> c.copy(fg = h); "mut" -> c.copy(mut = h); "cy" -> c.copy(cy = h)
                        "gold" -> c.copy(gold = h); "brandc" -> c.copy(brandc = h); "starc" -> c.copy(starc = h)
                        "sunc" -> c.copy(sunc = h); "planetc" -> c.copy(planetc = h); "orbitc" -> c.copy(orbitc = h)
                        else -> c
                    }
                }
            }
        }
        if (hexOrNull(o.opt("in")) != null) set(true) { c.copy(infield = hexOrNull(o.opt("in"))!!) }
        for (k in listOf("hfont", "bfont")) {
            val v = o.opt(k)
            if (v is String && v.trim() in ALLOWED_FONTS) set(true) { if (k == "hfont") c.copy(hfont = v.trim()) else c.copy(bfont = v.trim()) }
        }
        if (o.has("fs")) set(o.opt("fs") is Number || o.opt("fs") is String) { c.copy(fs = num(o, "fs", 10f, 24f, c.fs)) }
        if (o.has("hs")) set(o.opt("hs") is Number || o.opt("hs") is String) { c.copy(hs = num(o, "hs", 16f, 48f, c.hs)) }
        if (o.has("card")) set(o.opt("card") is Number || o.opt("card") is String) { c.copy(card = intOf(o, "card", 0, 40, c.card)) }
        if (o.has("op")) set(o.opt("op") is Number || o.opt("op") is String) { c.copy(op = num(o, "op", 0.3f, 1f, c.op)) }
        if (o.has("rad")) set(o.opt("rad") is Number || o.opt("rad") is String) { c.copy(rad = intOf(o, "rad", 0, 40, c.rad)) }
        if (o.has("bw")) set(o.opt("bw") is Number || o.opt("bw") is String) { c.copy(bw = num(o, "bw", 0f, 6f, c.bw)) }
        if (o.has("cglow")) set(o.opt("cglow") is Number || o.opt("cglow") is String) { c.copy(cglow = num(o, "cglow", 0f, 1f, c.cglow)) }
        if (o.has("br")) set(o.opt("br") is Number || o.opt("br") is String) { c.copy(br = intOf(o, "br", 0, 12, c.br)) }
        if (o.has("gap")) set(o.opt("gap") is Number || o.opt("gap") is String) { c.copy(gap = intOf(o, "gap", 0, 32, c.gap)) }
        for (k in listOf("solid", "center", "nonav", "nolabels", "stars", "twinkle", "shoot", "rays", "planets", "sat", "sunlabel", "lh")) {
            if (o.has(k)) set(true) {
                when (k) {
                    "solid" -> c.copy(solid = boolOf(o, k, c.solid)); "center" -> c.copy(center = boolOf(o, k, c.center))
                    "nonav" -> c.copy(nonav = boolOf(o, k, c.nonav)); "nolabels" -> c.copy(nolabels = boolOf(o, k, c.nolabels))
                    "stars" -> c.copy(stars = boolOf(o, k, c.stars)); "twinkle" -> c.copy(twinkle = boolOf(o, k, c.twinkle))
                    "shoot" -> c.copy(shoot = boolOf(o, k, c.shoot)); "rays" -> c.copy(rays = boolOf(o, k, c.rays))
                    "planets" -> c.copy(planets = boolOf(o, k, c.planets)); "sat" -> c.copy(sat = boolOf(o, k, c.sat))
                    "sunlabel" -> c.copy(sunlabel = boolOf(o, k, c.sunlabel)); "lh" -> c.copy(lh = boolOf(o, k, c.lh))
                    else -> c
                }
            }
        }
        if (o.has("stars_size")) set(o.opt("stars_size") is Number || o.opt("stars_size") is String) { c.copy(starsSize = num(o, "stars_size", 0.5f, 2.5f, c.starsSize)) }
        if (o.has("dim")) set(o.opt("dim") is Number || o.opt("dim") is String) { c.copy(dim = num(o, "dim", 0f, 0.8f, c.dim)) }
        if (o.has("hue")) set(o.opt("hue") is Number || o.opt("hue") is String) { c.copy(hue = intOf(o, "hue", 0, 360, c.hue)) }
        if (o.has("sun")) set(o.opt("sun") is Number || o.opt("sun") is String) { c.copy(sun = num(o, "sun", 0.5f, 1.6f, c.sun)) }
        if (o.has("sunglow")) set(o.opt("sunglow") is Number || o.opt("sunglow") is String) { c.copy(sunglow = num(o, "sunglow", 0f, 1f, c.sunglow)) }
        if (o.has("speed")) set(o.opt("speed") is Number || o.opt("speed") is String) { c.copy(speed = num(o, "speed", 0.2f, 3f, c.speed)) }
        if (o.has("tilt")) set(o.opt("tilt") is Number || o.opt("tilt") is String) { c.copy(tilt = num(o, "tilt", 0f, 45f, c.tilt)) }
        if (o.has("scene")) {
            val v = o.opt("scene")
            if (v is String && v.trim().lowercase() in DesignConfig.SCENES) set(true) { c.copy(scene = v.trim().lowercase()) }
        }
        for (k in listOf("bgimg", "sunimg", "logo", "avatar")) {
            val v = o.opt(k)
            if (v is String) set(true) {
                val raw = v.trim().take(500)
                // Only local images are allowed: a picked content:// URI, a file:// URI or an app file path.
                val clean = if (raw.isBlank() || raw.startsWith("content://") || raw.startsWith("file://") || raw.startsWith("/")) raw else ""
                when (k) {
                    "bgimg" -> c.copy(bgimg = clean); "sunimg" -> c.copy(sunimg = clean)
                    "logo" -> c.copy(logo = clean); else -> c.copy(avatar = clean)
                }
            }
        }
        if (o.opt("text") is JSONObject) {
            val t = o.getJSONObject("text")
            val out = HashMap(c.text)
            var any = false
            for (k in DesignConfig.LABEL_KEYS) {
                val v = t.opt(k)
                if (v is String) {
                    val s = v.replace("\n", " ").trim().take(80)
                    if (s.isNotEmpty()) { out[k] = s; any = true }
                }
            }
            if (any) set(true) { c.copy(text = out) }
        }
        if (o.opt("hide") is JSONObject) {
            val h = o.getJSONObject("hide")
            val out = HashMap(c.hide)
            var any = false
            for (k in DesignConfig.SECTION_KEYS) {
                if (h.has(k)) { out[k] = boolOf(h, k, out[k] ?: false); any = true }
            }
            if (any) set(true) { c.copy(hide = out) }
        }
        if (o.opt("order") is JSONArray) {
            val arr = o.getJSONArray("order")
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").trim()
                if (v in DesignConfig.ORDER_KEYS && v !in out) out.add(v)
            }
            for (k in DesignConfig.ORDER_KEYS) if (k !in out) out.add(k)
            if (out.isNotEmpty()) set(true) { c.copy(order = out) }
        }
        val _unknown = KNOWN // documentation: only the keys above are read; everything else is dropped
        return DesignApplyResult(c, null, changed)
    }

    /** JSON save format. Always readable back by [applyJson]. */
    fun toJson(c: DesignConfig): String {
        val o = JSONObject()
        o.put("bg", c.bg); o.put("glow", c.glow); o.put("panel", c.panel); o.put("fg", c.fg); o.put("mut", c.mut)
        o.put("cy", c.cy); o.put("gold", c.gold); o.put("brandc", c.brandc); o.put("solid", c.solid)
        o.put("in", c.infield); o.put("hfont", c.hfont); o.put("bfont", c.bfont)
        o.put("fs", c.fs.toDouble()); o.put("hs", c.hs.toDouble()); o.put("card", c.card); o.put("op", c.op.toDouble())
        o.put("rad", c.rad); o.put("bw", c.bw.toDouble()); o.put("cglow", c.cglow.toDouble()); o.put("br", c.br)
        o.put("gap", c.gap); o.put("center", c.center); o.put("nonav", c.nonav); o.put("nolabels", c.nolabels)
        o.put("stars", c.stars); o.put("starc", c.starc); o.put("stars_size", c.starsSize.toDouble())
        o.put("twinkle", c.twinkle); o.put("shoot", c.shoot); o.put("bgimg", c.bgimg); o.put("dim", c.dim.toDouble())
        o.put("scene", c.scene); o.put("hue", c.hue); o.put("sunc", c.sunc); o.put("sun", c.sun.toDouble())
        o.put("sunglow", c.sunglow.toDouble()); o.put("rays", c.rays); o.put("planets", c.planets); o.put("planetc", c.planetc)
        o.put("orbitc", c.orbitc); o.put("speed", c.speed.toDouble()); o.put("tilt", c.tilt.toDouble()); o.put("sat", c.sat)
        o.put("sunimg", c.sunimg); o.put("sunlabel", c.sunlabel); o.put("lh", c.lh); o.put("logo", c.logo); o.put("avatar", c.avatar)
        val t = JSONObject(); for ((k, v) in c.text) t.put(k, v); o.put("text", t)
        val h = JSONObject(); for ((k, v) in c.hide) h.put(k, v); o.put("hide", h)
        o.put("order", JSONArray(c.order))
        return o.toString(2)
    }

    fun fromJson(raw: String?): DesignConfig = when {
        raw.isNullOrBlank() -> DesignConfig()
        else -> applyJson(raw, DesignConfig()).config
    }
}
