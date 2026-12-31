package com.yasin.assistant.brain

import com.yasin.assistant.net.LlmClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/** One provider as the orchestrator sees it right now (fresh from prefs). */
data class BrainProviderState(
    val id: String,
    val baseUrl: String = Brains.byId(id).baseUrl,
    val model: String = Brains.byId(id).defaultModel,
    val enabled: Boolean = true,
    val keys: List<String> = emptyList()
)

/** Full snapshot of the Multi-Brain settings for one request. */
data class BrainSettings(
    val mode: BrainMode = BrainMode.SINGLE,
    val selectedProvider: String = "openrouter",
    val selectedModel: String = "",
    val judgeProvider: String = "gemini",
    val judgeModel: String = "",
    val timeoutMs: Long = 25_000L,
    val stream: Boolean = true,
    val providers: List<BrainProviderState> = emptyList()
) {
    fun provider(id: String): BrainProviderState? = providers.firstOrNull { it.id == id }
}

/** One model call handed to the executor. The API key is only passed in memory. */
data class BrainCall(
    val providerId: String,
    val baseUrl: String,
    val apiKey: String,
    val keyTail: String,
    val model: String,
    val messages: JSONArray,
    val tools: JSONArray,
    val timeoutMs: Long,
    val stream: Boolean,
    val onDelta: ((String) -> Unit)? = null
)

sealed class BrainOutcome {
    data class Ok(
        val reply: LlmClient.Reply,
        val latencyMs: Long,
        val tokensIn: Int = 0,
        val tokensOut: Int = 0
    ) : BrainOutcome()

    data class Err(val code: Int, val kind: FailKind, val message: String) : BrainOutcome()
}

/** Network layer behind the orchestrator (real HTTP in the app, a fake in unit tests). */
interface BrainExecutor {
    suspend fun call(call: BrainCall): BrainOutcome
}

class DuplicateRequestException(val requestId: String) : Exception("Duplicate in-flight request: $requestId")

/** Thrown when no configured provider could answer. [offline] is true on network/timeout-only failures. */
class BrainUnavailableException(
    val reason: String,
    val participants: List<Participant> = emptyList(),
    cause: Throwable? = null
) : Exception("AI unavailable: $reason", cause) {
    val offline: Boolean
        get() {
            val kinds = participants.map { it.error }.filter { it.isNotBlank() && it != "no_key" && it != "disabled" && it != "circuit_open" }
            return reason == "no_provider" || reason == "no_key" ||
                (kinds.isNotEmpty() && kinds.all { it == "network" || it == "timeout" })
        }
}

/** What one provider did in a request (shown in the reply footer and in the panel). */
data class Participant(
    val providerId: String,
    val name: String,
    val model: String,
    val ok: Boolean,
    val latencyMs: Long,
    val tokensIn: Int,
    val tokensOut: Int,
    val error: String = "",
    val keyTail: String = "",
    val role: String = "brain"
)

/** The final answer plus who took part, who judged, latency and token usage. */
data class BrainReply(
    val reply: LlmClient.Reply,
    val providerId: String,
    val model: String,
    val mode: BrainMode,
    val judgeProvider: String = "",
    val participants: List<Participant> = emptyList(),
    val latencyMs: Long = 0L,
    val tokensIn: Int = 0,
    val tokensOut: Int = 0,
    val fallbackNote: String = "",
    val judgeFailed: Boolean = false
) {
    /** Short line under an AI Team reply that names every model and the judge (Bangla + English). */
    fun teamFooter(lang: String): String {
        if (mode != BrainMode.TEAM) return ""
        val bn = lang == "bn"
        val brains = participants.filter { it.role == "brain" }
        val parts = brains.joinToString(" · ") { p ->
            val mark = if (p.ok) "✓" else "✗"
            val why = if (!p.ok && p.error.isNotBlank()) " (${p.error})" else ""
            "${BrainFacts.name(p.providerId)} $mark$why"
        }
        val judgeLine = when {
            judgeProvider.isNotBlank() -> (if (bn) "জজ: " else "Judge: ") + BrainFacts.name(judgeProvider)
            judgeFailed -> if (bn) "জজ ব্যর্থ — সেরা উত্তরটি বেছে নেওয়া হলো" else "Judge failed — best answer picked"
            fallbackNote == "single_answer" -> if (bn) "একটাই উত্তর এসেছে, জজ লাগেনি" else "Only one answer came, no judge needed"
            fallbackNote == "tool_lead" -> if (bn) "ফোনের কাজ: নেতৃত্ব দেওয়া মডেল" else "Phone action: lead model"
            else -> ""
        }
        val secs = String.format(java.util.Locale.US, "%.1f", latencyMs / 1000.0)
        val tok = if (tokensIn + tokensOut > 0) " · ${tokensIn + tokensOut} tokens" else ""
        val used = if (bn) "ব্যবহৃত মডেল" else "Models"
        val head = "$used: ${parts.ifEmpty { "—" }}"
        val tail = listOf(judgeLine, "${secs}s$tok").filter { it.isNotBlank() }.joinToString(" · ")
        return "\n\n— $head" + (if (tail.isNotBlank()) " · $tail" else "")
    }
}

/**
 * AETHER's central brain: AI Router -> Provider Manager -> Model Execution -> Response Engine.
 * - SINGLE: one selected model (with key rotation and automatic failover to the next provider)
 * - AUTO: task type picks fast/reasoning/coding model; multi-step tasks use the team
 * - TEAM: all enabled brains in parallel, partial results allowed, configurable timeout,
 *   junk answers dropped, a judge merges the answers (or a clearly named fallback picks one)
 * No provider is called sequentially in TEAM mode. Duplicate in-flight request ids are rejected.
 */
class BrainOrchestrator(
    private val executor: BrainExecutor,
    val health: ProviderHealth = ProviderHealth(),
    private val rotatorFactory: ((String, List<String>) -> KeyRotator)? = null,
    private val persistKeys: (String, KeyRotator) -> Unit = { _, _ -> },
    private val concurrencyLimit: Int = 4,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val random: () -> Double = { Math.random() }
) {
    private val lock = Any()
    private val rotators = HashMap<String, KeyRotator>()
    private val active = HashSet<String>()

    private fun rotatorFor(providerId: String, keys: List<String>): KeyRotator = synchronized(lock) {
        if (rotatorFactory != null) return rotatorFactory.invoke(providerId, keys)
        val existing = rotators[providerId]
        if (existing != null && existing.all().map { it.value } == keys) return existing
        val r = KeyRotator(providerId, keys, now = clock, random = random)
        rotators[providerId] = r
        r
    }

    fun rotator(providerId: String): KeyRotator? = synchronized(lock) {
        rotators[providerId] ?: run {
            // If a factory supplies rotators, ask it for the current state without changing keys.
            null
        }
    }

    private fun saveKeys(providerId: String, rot: KeyRotator) {
        try {
            persistKeys(providerId, rot)
        } catch (e: Exception) {
            // Persistence must never break a reply.
        }
    }

    suspend fun run(
        requestId: String,
        settings: BrainSettings,
        messages: JSONArray,
        tools: JSONArray = JSONArray(),
        live: Boolean = false,
        modeOverride: BrainMode? = null,
        stream: Boolean = false,
        onDelta: ((String) -> Unit)? = null
    ): BrainReply {
        synchronized(lock) {
            if (requestId.isNotBlank() && active.contains(requestId)) throw DuplicateRequestException(requestId)
            if (requestId.isNotBlank()) active.add(requestId)
        }
        try {
            val wanted = modeOverride ?: settings.mode
            // Voice talk never wakes all four brains unless the user explicitly chose team chat only.
            val mode = if (live && wanted == BrainMode.TEAM) BrainMode.SINGLE else wanted
            return when (mode) {
                BrainMode.SINGLE -> runSingle(
                    settings, singleOrder(settings, settings.selectedProvider, settings.selectedModel),
                    messages, tools, BrainMode.SINGLE, stream, onDelta, ""
                )
                BrainMode.AUTO -> runAuto(settings, messages, tools, live, stream, onDelta)
                BrainMode.TEAM -> runTeam(settings, messages, tools)
            }
        } finally {
            synchronized(lock) { active.remove(requestId) }
        }
    }

    private fun singleOrder(settings: BrainSettings, firstId: String, firstModel: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out.add((if (firstId.isBlank()) "gemini" else firstId) to firstModel)
        for (id in BrainFacts.PRIORITY) if (id != firstId) out.add(id to "")
        for (p in settings.providers) if (p.id != firstId && p.id !in BrainFacts.PRIORITY) out.add(p.id to "")
        return out
    }

    private suspend fun runSingle(
        settings: BrainSettings,
        order: List<Pair<String, String>>,
        messages: JSONArray,
        tools: JSONArray,
        mode: BrainMode,
        stream: Boolean,
        onDelta: ((String) -> Unit)?,
        note: String
    ): BrainReply {
        val participants = ArrayList<Participant>()
        val seen = HashSet<String>()
        // Marks that an earlier attempt already started; a new attempt resets any streamed preview.
        val attempted = java.util.concurrent.atomic.AtomicBoolean(false)
        for ((pid, model) in order) {
            if (!seen.add(pid)) continue
            val st = settings.provider(pid) ?: continue
            val spec = Brains.byId(pid)
            val useModel = model.ifBlank { st.model.ifBlank { spec.defaultModel } }
            if (!st.enabled) {
                participants.add(Participant(pid, BrainFacts.name(pid), useModel, false, 0, 0, 0, "disabled"))
                continue
            }
            if (st.keys.isEmpty()) {
                participants.add(Participant(pid, BrainFacts.name(pid), useModel, false, 0, 0, 0, "no_key"))
                continue
            }
            if (!health.allow(pid)) {
                participants.add(Participant(pid, BrainFacts.name(pid), useModel, false, 0, 0, 0, "circuit_open"))
                continue
            }
            val reply = attemptProvider(st, useModel, messages, tools, settings.timeoutMs, stream, onDelta, participants, mode, note, attempted)
            if (reply != null) return reply
        }
        val reason = summarize(participants)
        throw BrainUnavailableException(reason, participants.toList())
    }

    /**
     * Tries one provider: every healthy key in round-robin order, then one fallback model when the
     * model name is missing. Records key health, provider health and one participant entry per try.
     */
    private suspend fun attemptProvider(
        st: BrainProviderState,
        modelIn: String,
        messages: JSONArray,
        tools: JSONArray,
        timeoutMs: Long,
        stream: Boolean,
        onDelta: ((String) -> Unit)?,
        participants: MutableList<Participant>,
        mode: BrainMode,
        note: String,
        attempted: java.util.concurrent.atomic.AtomicBoolean = java.util.concurrent.atomic.AtomicBoolean(false)
    ): BrainReply? {
        val spec = Brains.byId(st.id)
        val rot = rotatorFor(st.id, st.keys)
        val primary = modelIn.ifBlank { st.model.ifBlank { spec.defaultModel } }
        val models = ArrayList<String>()
        models.add(primary)
        for (m in Brains.fallbackModels(st.id)) {
            if (m.isNotBlank() && m != primary && models.size < 2) models.add(m)
        }
        for (model in models) {
            val tried = HashSet<String>()
            var lastKind: FailKind? = null
            while (true) {
                val lease = rot.next() ?: break
                if (!tried.add(lease.value)) break
                if (onDelta != null && attempted.getAndSet(true)) {
                    try { onDelta("\u0000RESET") } catch (e: Exception) {}
                }
                val t = clock()
                val outcome = try {
                    executor.call(BrainCall(st.id, st.baseUrl, lease.value, lease.tail4, model, messages, tools, timeoutMs, stream, onDelta))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    BrainOutcome.Err(0, FailKind.UNKNOWN, (e.message ?: e.javaClass.simpleName).take(120))
                }
                val ms = (clock() - t).coerceAtLeast(0L)
                when (outcome) {
                    is BrainOutcome.Ok -> {
                        health.recordSuccess(st.id, ms, outcome.tokensIn, outcome.tokensOut)
                        rot.markSuccess(lease.value, outcome.tokensIn, outcome.tokensOut)
                        saveKeys(st.id, rot)
                        participants.add(
                            Participant(st.id, BrainFacts.name(st.id), model, true, ms, outcome.tokensIn, outcome.tokensOut, "", lease.tail4)
                        )
                        return BrainReply(
                            reply = outcome.reply, providerId = st.id, model = model, mode = mode,
                            judgeProvider = "", participants = participants.toList(), latencyMs = ms,
                            tokensIn = outcome.tokensIn, tokensOut = outcome.tokensOut, fallbackNote = note
                        )
                    }
                    is BrainOutcome.Err -> {
                        rot.markFailure(lease.value, outcome.kind)
                        saveKeys(st.id, rot)
                        lastKind = outcome.kind
                        participants.add(
                            Participant(st.id, BrainFacts.name(st.id), model, false, ms, 0, 0, outcome.kind.name.lowercase(), lease.tail4)
                        )
                        // Wrong model or bad request is not a key problem: stop using other keys on this model.
                        if (!outcome.kind.keyScoped) break
                    }
                }
            }
            lastKind?.let { health.recordFailure(st.id, it) }
            if (lastKind == FailKind.MODEL_MISSING && model != models.last()) continue
            break
        }
        return null
    }

    private suspend fun runAuto(
        settings: BrainSettings,
        messages: JSONArray,
        tools: JSONArray,
        live: Boolean,
        stream: Boolean,
        onDelta: ((String) -> Unit)?
    ): BrainReply {
        val text = lastUserText(messages)
        val task = TaskClassifier.classify(text)
        if (AutoRouter.useTeam(task, live)) return runTeam(settings, messages, tools)
        val order = AutoRouter.providersFor(task).map { it to "" }
        return runSingle(settings, order, messages, tools, BrainMode.AUTO, stream, onDelta, "auto:${task.name.lowercase()}")
    }

    // ---------- AI Team (parallel, judge, partial results) ----------

    private data class TeamRaw(
        val providerId: String,
        val model: String,
        val reply: LlmClient.Reply,
        val ms: Long,
        val tokensIn: Int,
        val tokensOut: Int
    )

    private suspend fun runTeam(settings: BrainSettings, messages: JSONArray, tools: JSONArray): BrainReply {
        val started = clock()
        val states = BrainFacts.PRIORITY.mapNotNull { settings.provider(it) }
        val usable = states.filter { it.enabled && it.keys.isNotEmpty() }
        if (usable.isEmpty()) throw BrainUnavailableException("no_provider", emptyList())
        val participants = Collections.synchronizedList(ArrayList<Participant>())
        val results = Collections.synchronizedList(ArrayList<TeamRaw>())
        val sem = Semaphore(concurrencyLimit.coerceAtLeast(1))
        val timeout = settings.timeoutMs.coerceIn(1_000L, 120_000L)
        supervisorScope {
            val jobs = usable.map { st ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val spec = Brains.byId(st.id)
                        val model = st.model.ifBlank { spec.defaultModel }
                        if (!health.allow(st.id)) {
                            participants.add(Participant(st.id, BrainFacts.name(st.id), model, false, 0, 0, 0, "circuit_open"))
                            return@withPermit
                        }
                        val rot = rotatorFor(st.id, st.keys)
                        var tries = 0
                        var lastKind = FailKind.UNKNOWN
                        while (tries < 2) {
                            val lease = rot.next() ?: break
                            tries++
                            val t = clock()
                            val out = try {
                                withTimeoutOrNull(timeout) {
                                    executor.call(BrainCall(st.id, st.baseUrl, lease.value, lease.tail4, model, messages, tools, timeout, false, null))
                                } ?: BrainOutcome.Err(0, FailKind.TIMEOUT, "timeout")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                BrainOutcome.Err(0, FailKind.NETWORK, (e.message ?: e.javaClass.simpleName).take(120))
                            }
                            val ms = (clock() - t).coerceAtLeast(0L)
                            when (out) {
                                is BrainOutcome.Ok -> {
                                    health.recordSuccess(st.id, ms, out.tokensIn, out.tokensOut)
                                    rot.markSuccess(lease.value, out.tokensIn, out.tokensOut)
                                    saveKeys(st.id, rot)
                                    val hasTools = out.reply.toolCalls.isNotEmpty()
                                    if (!hasTools && !AnswerQuality.usable(out.reply.content)) {
                                        participants.add(Participant(st.id, BrainFacts.name(st.id), model, false, ms, out.tokensIn, out.tokensOut, "empty", lease.tail4))
                                        return@withPermit
                                    }
                                    participants.add(Participant(st.id, BrainFacts.name(st.id), model, true, ms, out.tokensIn, out.tokensOut, "", lease.tail4))
                                    results.add(TeamRaw(st.id, model, out.reply, ms, out.tokensIn, out.tokensOut))
                                    return@withPermit
                                }
                                is BrainOutcome.Err -> {
                                    rot.markFailure(lease.value, out.kind)
                                    saveKeys(st.id, rot)
                                    lastKind = out.kind
                                    if (!out.kind.keyScoped) break
                                }
                            }
                        }
                        health.recordFailure(st.id, lastKind)
                        participants.add(Participant(st.id, BrainFacts.name(st.id), model, false, 0, 0, 0, lastKind.name.lowercase()))
                    }
                }
            }
            for (job in jobs) {
                try {
                    job.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // One brain crashing never cancels the others (partial results stay valid).
                }
            }
        }
        val snapshot = synchronized(participants) { participants.toList() }
        val raws = synchronized(results) { results.toList() }.sortedBy { BrainFacts.rank(it.providerId) }
        val totalMs = (clock() - started).coerceAtLeast(0L)
        var tokensIn = raws.sumOf { it.tokensIn }
        var tokensOut = raws.sumOf { it.tokensOut }

        // Phone action: some brain asked for a tool. Use that brain's call (judge only merges text).
        val withTools = raws.filter { it.reply.toolCalls.isNotEmpty() }
        if (withTools.isNotEmpty()) {
            val lead = withTools.sortedWith(
                compareBy({ if (it.providerId == settings.judgeProvider) 0 else 1 }, { BrainFacts.rank(it.providerId) })
            ).first()
            return BrainReply(
                reply = lead.reply, providerId = lead.providerId, model = lead.model, mode = BrainMode.TEAM,
                judgeProvider = "", participants = snapshot, latencyMs = totalMs,
                tokensIn = tokensIn, tokensOut = tokensOut, fallbackNote = "tool_lead"
            )
        }

        val answers = raws.filter { AnswerQuality.usable(it.reply.content) }
        if (answers.isEmpty()) {
            throw BrainUnavailableException(summarize(snapshot.ifEmpty { null }), snapshot)
        }
        if (answers.size == 1) {
            val only = answers.first()
            return BrainReply(
                reply = only.reply, providerId = only.providerId, model = only.model, mode = BrainMode.TEAM,
                judgeProvider = "", participants = snapshot, latencyMs = totalMs,
                tokensIn = tokensIn, tokensOut = tokensOut, fallbackNote = "single_answer"
            )
        }

        val question = lastUserText(messages)
        val judged = judgeTeam(settings, question, answers, timeout, participants, snapshot)
        if (judged != null) {
            return judged.copy(
                participants = synchronized(participants) { participants.toList() },
                latencyMs = totalMs,
                tokensIn = tokensIn + judged.tokensIn,
                tokensOut = tokensOut + judged.tokensOut
            )
        }

        // Judge failed: clearly identified fallback — pick the best structured answer.
        val best = answers.sortedWith(
            compareByDescending<TeamRaw> { AnswerQuality.score(it.reply.content) }.thenBy { BrainFacts.rank(it.providerId) }
        ).first()
        return BrainReply(
            reply = best.reply, providerId = best.providerId, model = best.model, mode = BrainMode.TEAM,
            judgeProvider = "", participants = snapshot, latencyMs = totalMs,
            tokensIn = tokensIn, tokensOut = tokensOut, fallbackNote = "judge_failed_best_answer", judgeFailed = true
        )
    }

    private suspend fun judgeTeam(
        settings: BrainSettings,
        question: String,
        answers: List<TeamRaw>,
        teamTimeoutMs: Long,
        participants: MutableList<Participant>,
        snapshot: List<Participant>
    ): BrainReply? {
        val usableIds = BrainFacts.PRIORITY.filter { id ->
            val p = settings.provider(id)
            p != null && p.enabled && p.keys.isNotEmpty()
        }
        if (usableIds.isEmpty()) return null
        val judgeOrder = ArrayList<String>()
        if (settings.judgeProvider in usableIds) judgeOrder.add(settings.judgeProvider)
        for (id in usableIds) if (id !in judgeOrder) judgeOrder.add(id)
        val judgeMessages = buildJudgeMessages(question, answers)
        val judgeTimeout = teamTimeoutMs.coerceIn(1_000L, 30_000L)
        for (judgeId in judgeOrder) {
            val st = settings.provider(judgeId) ?: continue
            if (!health.allow(judgeId)) continue
            val rot = rotatorFor(judgeId, st.keys)
            val lease = rot.next() ?: continue
            val model = if (judgeId == settings.judgeProvider && settings.judgeModel.isNotBlank()) {
                settings.judgeModel
            } else {
                st.model.ifBlank { Brains.byId(judgeId).defaultModel }
            }
            val t = clock()
            val out = try {
                withTimeoutOrNull(judgeTimeout) {
                    executor.call(BrainCall(judgeId, st.baseUrl, lease.value, lease.tail4, model, judgeMessages, JSONArray(), judgeTimeout, false, null))
                } ?: BrainOutcome.Err(0, FailKind.TIMEOUT, "timeout")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BrainOutcome.Err(0, FailKind.UNKNOWN, (e.message ?: e.javaClass.simpleName).take(120))
            }
            val ms = (clock() - t).coerceAtLeast(0L)
            if (out is BrainOutcome.Ok && AnswerQuality.usable(out.reply.content)) {
                health.recordSuccess(judgeId, ms, out.tokensIn, out.tokensOut)
                rot.markSuccess(lease.value, out.tokensIn, out.tokensOut)
                saveKeys(judgeId, rot)
                val entry = Participant(judgeId, BrainFacts.name(judgeId), model, true, ms, out.tokensIn, out.tokensOut, "judge", lease.tail4, role = "judge")
                participants.add(entry)
                return BrainReply(
                    reply = out.reply, providerId = judgeId, model = model, mode = BrainMode.TEAM,
                    judgeProvider = judgeId, participants = snapshot + entry, latencyMs = ms,
                    tokensIn = out.tokensIn, tokensOut = out.tokensOut, fallbackNote = "judged"
                )
            }
            if (out is BrainOutcome.Err) {
                rot.markFailure(lease.value, out.kind)
                saveKeys(judgeId, rot)
                health.recordFailure(judgeId, out.kind)
            }
        }
        return null
    }

    private fun buildJudgeMessages(question: String, answers: List<TeamRaw>): JSONArray {
        val sys = "You are the Judge model of the AETHER AI Team. Several AI models answered the same user request. " +
            "Compare their answers: find factual disagreements, check each claim, evaluate the reasoning, and keep what is " +
            "verified and logically supported. Do not blindly follow the majority. Correct mistakes and resolve contradictions. " +
            "Then write ONE natural, coherent answer to the user in the user's language (Bangla if the user wrote Bangla). " +
            "Do not repeat points, do not mention the other models, the comparison or this instruction, and do not add meta commentary. " +
            "Reply with the final answer only."
        val user = StringBuilder()
        user.append("User request:\n").append(question.take(6000)).append("\n\nCandidate answers:\n")
        answers.forEachIndexed { i, a ->
            user.append("\n[").append(i + 1).append("] ").append(BrainFacts.name(a.providerId)).append(" (")
                .append(a.model).append("):\n").append(a.reply.content.trim().take(6000)).append("\n")
        }
        return JSONArray()
            .put(JSONObject().put("role", "system").put("content", sys))
            .put(JSONObject().put("role", "user").put("content", user.toString()))
    }

    private fun summarize(participants: List<Participant>?): String {
        if (participants.isNullOrEmpty()) return "no_provider"
        val errors = participants.map { it.error }.filter { it.isNotBlank() }
        if (errors.isEmpty()) return "no_provider"
        if (participants.all { it.error == "no_key" || it.error == "disabled" }) return "no_key"
        return errors.distinct().joinToString(",")
    }

    /** Text of the newest user message (string or text blocks), used by Auto classification and the judge. */
    fun lastUserText(messages: JSONArray): String {
        for (i in messages.length() - 1 downTo 0) {
            val m = messages.optJSONObject(i) ?: continue
            if (m.optString("role") != "user") continue
            val c = m.opt("content") ?: continue
            if (c is String && c.isNotBlank()) return c
            if (c is JSONArray) {
                val sb = StringBuilder()
                for (k in 0 until c.length()) {
                    val b = c.optJSONObject(k) ?: continue
                    if (b.optString("type") == "text") sb.append(b.optString("text", "")).append('\n')
                }
                if (sb.isNotBlank()) return sb.toString().trim()
            }
        }
        return ""
    }
}
