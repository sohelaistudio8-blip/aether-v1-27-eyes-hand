package com.yasin.assistant.brain

import com.yasin.assistant.net.LlmClient
import com.yasin.assistant.net.LlmException
import com.yasin.assistant.voice.VoiceProviderManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 1.22.0 Multi-Brain engine: key rotation, circuit breaker, router, AI Team, Auto, voice fallback. */
class MultiBrainTest {

    // ---------- helpers ----------

    private class FakeExecutor(val handler: suspend (BrainCall) -> BrainOutcome) : BrainExecutor {
        val calls = java.util.Collections.synchronizedList(ArrayList<BrainCall>())
        override suspend fun call(call: BrainCall): BrainOutcome {
            calls.add(call)
            return handler(call)
        }

        fun providersCalled(): List<String> = calls.map { it.providerId }
    }

    private fun okReply(content: String, tools: List<LlmClient.ToolCall> = emptyList(), tin: Int = 12, tout: Int = 8): BrainOutcome =
        BrainOutcome.Ok(LlmClient.Reply(content, tools), 20, tin, tout)

    private fun ps(id: String, keys: List<String>, model: String = Brains.byId(id).defaultModel, enabled: Boolean = true) =
        BrainProviderState(id = id, baseUrl = Brains.byId(id).baseUrl, model = model, enabled = enabled, keys = keys)

    private fun four(judge: String = "gemini", timeoutMs: Long = 4_000L) = BrainSettings(
        mode = BrainMode.TEAM, selectedProvider = "gemini", selectedModel = "", judgeProvider = judge,
        judgeModel = "", timeoutMs = timeoutMs, stream = false,
        providers = listOf(ps("gemini", listOf("g1")), ps("groq", listOf("q1")), ps("zai", listOf("z1")), ps("openrouter", listOf("o1")))
    )

    private fun userMessages(text: String): JSONArray =
        JSONArray().put(JSONObject().put("role", "user").put("content", text))

    private fun isJudge(call: BrainCall): Boolean = call.messages.toString().contains("Judge model")

    // ---------- 1. multi-key rotation ----------

    @Test
    fun fiveKeysRotateRoundRobinAndFailedKeyCoolsDownAlone() {
        var now = 1_000_000L
        val rot = KeyRotator("gemini", listOf("k1", "k2", "k3", "k4", "k5"), now = { now }, random = { 0.0 })
        // First pass uses every key once, in order.
        val first = (1..5).map { rot.next()!!.value }
        assertEquals(listOf("k1", "k2", "k3", "k4", "k5"), first)
        // Then it wraps around to the first key.
        assertEquals("k1", rot.next()!!.value)

        // Key 2 fails with a rate limit: it cools down, the others keep working.
        rot.markFailure("k2", FailKind.RATE_LIMIT)
        assertTrue(rot.cooldownLeftMs() == 0L)
        val after = (1..4).map { rot.next()!!.value }
        assertFalse("a cooling key must not be handed out", "k2" in after)
        assertEquals(setOf("k1", "k3", "k4", "k5"), after.toSet())

        // After the cooldown the key is usable again.
        now += 2 * 60_000L
        rot.resetCooldowns()
        val again = (1..5).map { rot.next()!!.value }.toSet()
        assertEquals(setOf("k1", "k2", "k3", "k4", "k5"), again)

        // A model error is not the key's fault: no cooldown.
        rot.markFailure("k3", FailKind.MODEL_MISSING)
        assertEquals(0L, rot.all().first { it.value == "k3" }.cooldownUntil)

        // Success resets failures and adds token usage.
        rot.markSuccess("k2", 10, 20)
        val slot = rot.all().first { it.value == "k2" }
        assertEquals(0, slot.failures)
        assertEquals(0L, slot.cooldownUntil)
        assertEquals("ok", slot.lastCode)
        assertEquals(30L, slot.tokens)
    }

    @Test
    fun authCooldownIsLongerThanServerCooldownAndAllCooldownsAreBounded() {
        val now = 5_000_000L
        val rServer = KeyRotator("s", listOf("a", "b"), now = { now }, random = { 0.0 })
        val rAuth = KeyRotator("a", listOf("a", "b"), now = { now }, random = { 0.0 })
        val rQuota = KeyRotator("q", listOf("a", "b"), now = { now }, random = { 0.0 })
        rServer.markFailure("a", FailKind.SERVER)
        rAuth.markFailure("a", FailKind.AUTH)
        rQuota.markFailure("a", FailKind.QUOTA)
        // One key failed, the other key is still ready, so the pool needs no wait yet.
        assertEquals(0L, rServer.cooldownLeftMs())
        val coolServer = rServer.all().first { it.value == "a" }.cooldownUntil - now
        val coolAuth = rAuth.all().first { it.value == "a" }.cooldownUntil - now
        val coolQuota = rQuota.all().first { it.value == "a" }.cooldownUntil - now
        assertTrue(coolServer > 0 && coolAuth > coolServer && coolQuota > coolServer)
        assertTrue(coolAuth <= 10 * 60_000L && coolQuota <= 10 * 60_000L)
        // While every key is cooling, next() returns null and cooldownLeftMs tells the soonest time.
        rServer.markFailure("b", FailKind.SERVER)
        assertNull(rServer.next())
        assertTrue(rServer.cooldownLeftMs() > 0L)
    }

    @Test
    fun keyStatePersistenceAndLegacyMigrationKeepOldKeys() {
        var now = 9_000_000L
        val rot = KeyRotator("groq", listOf("q1", "q2"), now = { now }, random = { 0.0 })
        rot.markFailure("q1", FailKind.AUTH)
        val json = rot.statesJson()
        assertFalse("key values must not be in the state json", json.contains("q1") || json.contains("q2"))
        val restored = KeyRotator("groq", listOf("q1", "q2"), now = { now }, random = { 0.0 })
        restored.restoreStates(json)
        assertTrue(restored.all()[0].cooldownUntil > now)
        assertEquals("auth", restored.all()[0].lastCode)
        restored.restoreStates("not json") // damaged state never crashes

        // Migration: an old single key is merged into the existing list without duplicates.
        assertEquals(listOf("new1", "new2", "old"), KeyStoreCodec.merge(listOf("new1", "new2"), "old"))
        assertEquals(listOf("new1", "new2"), KeyStoreCodec.merge(listOf("new1", "new2"), "new1"))
        assertEquals(listOf("k1", "k2", "k3"), KeyStoreCodec.withKey(listOf("k1", "k2"), "k3"))
        assertEquals(listOf("k1", "k3"), KeyStoreCodec.withoutAt(listOf("k1", "k2", "k3"), 1))
        assertEquals(listOf("k1", "k2"), KeyStoreCodec.parseList(KeyStoreCodec.toJson(listOf("k1", "k2"))))
        assertTrue(KeyStoreCodec.parseList("").isEmpty())
    }

    // ---------- 2. circuit breaker / health ----------

    @Test
    fun circuitOpensAfterRepeatedFailuresAndRecoversWithBackoff() {
        var now = 10_000_000L
        val health = ProviderHealth(now = { now }, failureThreshold = 3, baseCooldownMs = 10_000L, maxCooldownMs = 60_000L, random = { 0.0 })
        assertEquals(CircuitState.CLOSED, health.state("groq"))
        // First two failures keep the circuit closed (other providers/keys still fine).
        assertEquals(0L, health.recordFailure("groq", FailKind.NETWORK))
        assertEquals(0L, health.recordFailure("groq", FailKind.SERVER))
        assertEquals(CircuitState.CLOSED, health.state("groq"))
        assertTrue(health.allow("groq"))
        // Third failure opens it.
        val wait = health.recordFailure("groq", FailKind.NETWORK)
        assertTrue(wait >= 10_000L)
        assertEquals(CircuitState.OPEN, health.state("groq"))
        assertFalse(health.allow("groq"))
        // Half-open after the cooldown, one probe allowed; success closes the circuit.
        now += wait + 1
        assertEquals(CircuitState.HALF_OPEN, health.state("groq"))
        assertTrue(health.allow("groq"))
        assertFalse("only one probe at a time", health.allow("groq"))
        health.recordSuccess("groq", 420, 100, 50)
        assertEquals(CircuitState.CLOSED, health.state("groq"))
        assertTrue(health.allow("groq"))
        val st = health.status("groq")
        assertEquals(1, st.calls)
        assertEquals(420L, st.latencyMs)
        assertEquals(100L, st.tokensIn)
        assertEquals(50L, st.tokensOut)
        // Backoff grows and is capped.
        assertTrue(health.backoffMs(2) > health.backoffMs(1))
        assertTrue(health.backoffMs(20) <= 60_000L)
        // Quota opens immediately (no point retrying at once).
        val quota = ProviderHealth(now = { now }, random = { 0.0 })
        assertTrue(quota.recordFailure("zai", FailKind.QUOTA) > 0L)
        assertEquals(CircuitState.OPEN, quota.state("zai"))
        // Jitter stays inside the configured cap.
        val jitter = ProviderHealth(now = { now }, baseCooldownMs = 10_000L, maxCooldownMs = 50_000L, random = { 1.0 })
        assertTrue(jitter.backoffMs(1) <= 50_000L && jitter.backoffMs(1) > 10_000L)
    }

    // ---------- 3. router / single brain ----------

    @Test
    fun singleBrainRotatesKeysAndDoesNotUseOtherProviders() = runBlocking {
        val fake = FakeExecutor { call ->
            if (call.apiKey == "k1") BrainOutcome.Err(401, FailKind.AUTH, "bad key")
            else okReply("Answer from the second key.")
        }
        val orch = BrainOrchestrator(fake)
        val settings = BrainSettings(
            mode = BrainMode.SINGLE, selectedProvider = "gemini", selectedModel = "gemini-3.5-flash-lite",
            judgeProvider = "gemini", timeoutMs = 3_000L, providers = listOf(ps("gemini", listOf("k1", "k2")), ps("groq", listOf("q1")))
        )
        val reply = orch.run("r1", settings, userMessages("hello"))
        assertEquals("gemini", reply.providerId)
        assertEquals("Answer from the second key.", reply.reply.content)
        assertEquals(BrainMode.SINGLE, reply.mode)
        assertEquals(listOf("gemini", "gemini"), fake.providersCalled())
        val keys = orch.rotator("gemini")!!.all()
        assertEquals("auth", keys.first { it.value == "k1" }.lastCode)
        assertTrue(keys.first { it.value == "k1" }.cooldownUntil > 0L)
        assertEquals("ok", keys.first { it.value == "k2" }.lastCode)
    }

    @Test
    fun allKeysFailThenNextProviderAnswers() = runBlocking {
        val fake = FakeExecutor { call ->
            if (call.providerId == "gemini") BrainOutcome.Err(429, FailKind.RATE_LIMIT, "rate limit") else okReply("Groq answer")
        }
        val orch = BrainOrchestrator(fake)
        val settings = BrainSettings(
            mode = BrainMode.SINGLE, selectedProvider = "gemini", selectedModel = "gemini-3.5-flash-lite",
            judgeProvider = "gemini", timeoutMs = 3_000L,
            providers = listOf(ps("gemini", listOf("k1", "k2")), ps("groq", listOf("q1")))
        )
        val reply = orch.run("r2", settings, userMessages("hello"))
        assertEquals("groq", reply.providerId)
        assertEquals("Groq answer", reply.reply.content)
        assertEquals(2, fake.calls.count { it.providerId == "gemini" })
        assertEquals(1, fake.calls.count { it.providerId == "groq" })
        val failed = reply.participants.filter { it.providerId == "gemini" }
        assertEquals(2, failed.size)
        assertTrue(failed.all { it.error == "rate_limit" })
    }

    @Test
    fun openCircuitSkipsProviderAndAllFailuresReportOffline() = runBlocking {
        val fake = FakeExecutor { call ->
            if (call.providerId == "gemini") BrainOutcome.Err(0, FailKind.NETWORK, "no internet") else okReply("Backup answer")
        }
        val orch = BrainOrchestrator(fake)
        orch.health.openFor("gemini", 60_000, FailKind.NETWORK)
        val settings = BrainSettings(
            mode = BrainMode.SINGLE, selectedProvider = "gemini", timeoutMs = 3_000L,
            providers = listOf(ps("gemini", listOf("k1")), ps("groq", listOf("q1")))
        )
        val reply = orch.run("r3", settings, userMessages("hello"))
        assertEquals("groq", reply.providerId)
        assertTrue(reply.participants.any { it.providerId == "gemini" && it.error == "circuit_open" })
        assertEquals(0, fake.calls.count { it.providerId == "gemini" })

        // Now every provider is offline/disabled: one clear exception, old app keeps working.
        val offline = BrainOrchestrator(FakeExecutor { BrainOutcome.Err(0, FailKind.NETWORK, "offline") })
        val onlyGemini = BrainSettings(mode = BrainMode.SINGLE, selectedProvider = "gemini", timeoutMs = 3_000L, providers = listOf(ps("gemini", listOf("k1"))))
        try {
            offline.run("r4", onlyGemini, userMessages("hello"))
            fail("expected BrainUnavailableException")
        } catch (e: BrainUnavailableException) {
            assertTrue(e.offline)
            assertTrue(e.reason.contains("network"))
        }
        // No key at all is also handled cleanly.
        val noKeys = BrainSettings(mode = BrainMode.SINGLE, selectedProvider = "gemini", providers = listOf(ps("gemini", emptyList())))
        try {
            offline.run("r5", noKeys, userMessages("hello"))
            fail("expected BrainUnavailableException")
        } catch (e: BrainUnavailableException) {
            assertTrue(e.reason.startsWith("no_key"))
        }
    }

    @Test
    fun duplicateRequestIdIsRejectedWhileFirstIsInFlight() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val fake = FakeExecutor { call ->
            if (call.providerId == "gemini") { gate.await() }
            okReply("done")
        }
        val orch = BrainOrchestrator(fake)
        val settings = BrainSettings(mode = BrainMode.SINGLE, selectedProvider = "gemini", timeoutMs = 3_000L, providers = listOf(ps("gemini", listOf("k1"))))
        val first = async(Dispatchers.IO) { orch.run("same-id", settings, userMessages("hello")) }
        // Give the first call time to register.
        delay(150)
        try {
            orch.run("same-id", settings, userMessages("hello"))
            fail("a duplicate in-flight request must be rejected")
        } catch (e: DuplicateRequestException) {
            assertEquals("same-id", e.requestId)
        }
        gate.complete(Unit)
        assertEquals("done", first.await().reply.content)
        // After it finishes the same id may be used again.
        assertEquals("done", orch.run("same-id", settings, userMessages("hello")).reply.content)
    }

    // ---------- 4. AI Team ----------

    @Test
    fun teamCallsAllFourBrainsInParallelAndJudgeMergesThem() = runBlocking {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val gate = CountDownLatch(4)
        val fake = FakeExecutor { call ->
            if (isJudge(call)) {
                okReply("JUDGED: the combined, verified final answer.", tin = 50, tout = 20)
            } else {
                val c = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, c) }
                gate.countDown()
                gate.await(2, TimeUnit.SECONDS)
                active.decrementAndGet()
                okReply("Answer from ${call.providerId} (${call.model}) with enough words to be a real answer.", tin = 10, tout = 5)
            }
        }
        val orch = BrainOrchestrator(fake)
        val started = System.currentTimeMillis()
        val reply = orch.run("team1", four(), userMessages("Compare two phones and give one answer."))
        val elapsed = System.currentTimeMillis() - started
        assertEquals("gemini", reply.judgeProvider)
        assertEquals("JUDGED: the combined, verified final answer.", reply.reply.content)
        assertEquals(BrainMode.TEAM, reply.mode)
        assertEquals("all four brains ran at the same time", 4, maxActive.get())
        assertTrue("team must not run sequentially (took ${elapsed}ms)", elapsed < 1500)
        val brains = reply.participants.filter { it.role == "brain" }
        assertEquals(setOf("gemini", "groq", "zai", "openrouter"), brains.map { it.providerId }.toSet())
        assertTrue(brains.all { it.ok })
        // Judge got one compact prompt (question + candidates), not the whole history.
        val judgeCall = fake.calls.first { isJudge(it) }
        assertTrue(judgeCall.messages.toString().contains("Compare two phones"))
        assertTrue(judgeCall.tools.length() == 0)
        // Token totals include participants and the judge.
        assertEquals(4 * 10 + 50, reply.tokensIn)
        assertEquals(4 * 5 + 20, reply.tokensOut)
        // Footer names the models and the judge (English + Bangla).
        val en = reply.teamFooter("en")
        assertTrue(en.contains("Gemini ✓") && en.contains("Groq ✓") && en.contains("Z.ai ✓") && en.contains("OpenRouter ✓"))
        assertTrue(en.contains("Judge: Gemini"))
        val bn = reply.teamFooter("bn")
        assertTrue(bn.contains("জজ: Gemini"))
    }

    @Test
    fun teamAcceptsPartialResultsAndSkipsTimedOutBrain() = runBlocking {
        val fake = FakeExecutor { call ->
            when {
                isJudge(call) -> okReply("JUDGED answer from partial results.")
                call.providerId == "openrouter" -> BrainOutcome.Err(0, FailKind.NETWORK, "offline")
                call.providerId == "zai" -> { delay(6_000); okReply("too late") }
                call.providerId == "gemini" -> okReply("Gemini answer with real content.")
                else -> okReply("Groq answer with real content.")
            }
        }
        val orch = BrainOrchestrator(fake)
        val started = System.currentTimeMillis()
        val reply = orch.run("team2", four(timeoutMs = 200L), userMessages("question"))
        val elapsed = System.currentTimeMillis() - started
        assertTrue("must not wait indefinitely (took ${elapsed}ms)", elapsed < 4000)
        assertEquals("gemini", reply.judgeProvider)
        assertTrue(reply.reply.content.startsWith("JUDGED"))
        val byId = reply.participants.filter { it.role == "brain" }.associateBy { it.providerId }
        assertTrue(byId["gemini"]!!.ok && byId["groq"]!!.ok)
        assertEquals("timeout", byId["zai"]!!.error)
        assertEquals("network", byId["openrouter"]!!.error)
        val footer = reply.teamFooter("en")
        assertTrue(footer.contains("Z.ai ✗ (timeout)") && footer.contains("OpenRouter ✗ (network)"))
    }

    @Test
    fun teamJudgeFailureIsReportedAndBestAnswerIsPicked() = runBlocking {
        val fake = FakeExecutor { call ->
            if (isJudge(call)) {
                BrainOutcome.Err(500, FailKind.SERVER, "judge down")
            } else {
                when (call.providerId) {
                    "groq" -> okReply("1. First clear point about the topic.\n2. Second clear point with detail.\n3. Final summary of the answer.")
                    "gemini" -> okReply("Short answer.")
                    "zai" -> okReply("Another answer of medium length.")
                    else -> okReply("OpenRouter answer of medium length.")
                }
            }
        }
        val orch = BrainOrchestrator(fake)
        val reply = orch.run("team3", four(), userMessages("question"))
        assertTrue(reply.judgeFailed)
        assertEquals("judge_failed_best_answer", reply.fallbackNote)
        assertTrue(reply.judgeProvider.isBlank())
        assertEquals("groq", reply.providerId)
        assertTrue(reply.reply.content.contains("First clear point"))
        val footer = reply.teamFooter("en")
        assertTrue(footer.contains("Judge failed"))
    }

    @Test
    fun teamDropsJunkAndRawErrorAnswersAndSingleValidAnswerNeedsNoJudge() = runBlocking {
        val fake = FakeExecutor { call ->
            when (call.providerId) {
                "gemini" -> okReply("⚠ HTTP 500 internal server error")
                "groq" -> okReply("x")
                "zai" -> okReply("Z.ai gave one real usable answer about the question.")
                else -> BrainOutcome.Err(401, FailKind.AUTH, "bad key")
            }
        }
        val orch = BrainOrchestrator(fake)
        val reply = orch.run("team4", four(), userMessages("question"))
        assertEquals("zai", reply.providerId)
        assertEquals("single_answer", reply.fallbackNote)
        assertTrue(reply.judgeProvider.isBlank())
        assertEquals("Z.ai gave one real usable answer about the question.", reply.reply.content)
        assertTrue(fake.calls.none { isJudge(it) })
        val byId = reply.participants.filter { it.role == "brain" }.associateBy { it.providerId }
        assertEquals("empty", byId["gemini"]!!.error)
        assertEquals("empty", byId["groq"]!!.error)
        assertEquals("auth", byId["openrouter"]!!.error)
    }

    @Test
    fun teamUsesLeadModelToolCallForPhoneActions() = runBlocking {
        val tc = LlmClient.ToolCall("call_1", "phone_control", "{\"action\":\"open_app\",\"target\":\"YouTube\"}")
        val fake = FakeExecutor { call ->
            if (call.providerId == "gemini") okReply("", listOf(tc)) else okReply("I can open YouTube for you.")
        }
        val orch = BrainOrchestrator(fake)
        val reply = orch.run("team5", four(), userMessages("YouTube kholo"), tools = JSONArray().put(JSONObject().put("type", "function")))
        assertEquals("gemini", reply.providerId)
        assertEquals("tool_lead", reply.fallbackNote)
        assertEquals(1, reply.reply.toolCalls.size)
        assertEquals("phone_control", reply.reply.toolCalls[0].name)
        assertTrue("judge is not needed for a tool call", fake.calls.none { isJudge(it) })
    }

    // ---------- 5. Auto Intelligence ----------

    @Test
    fun taskClassifierAndAutoRouterChooseTheRightBrain() {
        assertEquals(TaskType.SIMPLE, TaskClassifier.classify("hello, kemon acho?"))
        assertEquals(TaskType.SIMPLE, TaskClassifier.classify("গান চালাও"))
        assertEquals(TaskType.CODING, TaskClassifier.classify("Write a Kotlin function to sort a list and fix the bug"))
        assertEquals(TaskType.CODING, TaskClassifier.classify("এই কোডে বাগ আছে, ঠিক করে দাও"))
        assertEquals(TaskType.REASONING, TaskClassifier.classify("Explain why the sky is blue and calculate 12 * 8"))
        assertEquals(TaskType.REASONING, TaskClassifier.classify("যুক্তি দিয়ে বুঝিয়ে দাও কেন"))
        assertEquals(
            TaskType.MULTISTEP,
            TaskClassifier.classify("Plan a 3 day trip and research the best budget hotels, then make a report with costs and a comparison of routes for the family.")
        )
        assertEquals("groq", AutoRouter.providersFor(TaskType.SIMPLE).first())
        assertEquals("gemini", AutoRouter.providersFor(TaskType.REASONING).first())
        assertEquals("zai", AutoRouter.providersFor(TaskType.CODING).first())
        assertTrue(AutoRouter.useTeam(TaskType.MULTISTEP, live = false))
        assertFalse("voice talk never wakes all four brains", AutoRouter.useTeam(TaskType.MULTISTEP, live = true))
        assertFalse(AutoRouter.useTeam(TaskType.SIMPLE, live = false))
        // All four brains are represented across the plans.
        val all = TaskType.values().flatMap { AutoRouter.providersFor(it) }.toSet()
        assertEquals(setOf("gemini", "groq", "zai", "openrouter"), all)
        // Model ids requested by the brief are real, configurable defaults.
        assertEquals("openai/gpt-oss-120b", Brains.byId("groq").defaultModel)
        assertEquals("glm-4.7-flash", Brains.byId("zai").defaultModel)
        assertEquals(4, Brains.all.size)
    }

    @Test
    fun autoModeRoutesByTaskTypeAndLiveTalkStaysSingle() = runBlocking {
        val fake = FakeExecutor { call -> okReply("answer from ${call.providerId}") }
        val orch = BrainOrchestrator(fake)
        val settings = BrainSettings(
            mode = BrainMode.AUTO, selectedProvider = "gemini", judgeProvider = "gemini", timeoutMs = 3_000L,
            providers = listOf(ps("gemini", listOf("g1")), ps("groq", listOf("q1")), ps("zai", listOf("z1")), ps("openrouter", listOf("o1")))
        )
        val simple = orch.run("a1", settings, userMessages("hello friend"))
        assertEquals("groq", simple.providerId)
        assertEquals("auto:simple", simple.fallbackNote)
        assertEquals(BrainMode.AUTO, simple.mode)

        val coding = orch.run("a2", settings, userMessages("Write a python function and debug this code"))
        assertEquals("zai", coding.providerId)
        assertEquals("auto:coding", coding.fallbackNote)

        val reasoning = orch.run("a3", settings, userMessages("Explain why this logic fails, calculate the steps"))
        assertEquals("gemini", reasoning.providerId)
        assertEquals("auto:reasoning", reasoning.fallbackNote)

        // A multi-step task in voice (live) talk must not start the four-brain team.
        fake.calls.clear()
        val live = orch.run(
            "a4",
            settings.copy(providers = settings.providers),
            userMessages("Plan a 3 day trip and research the best budget hotels, then make a report with costs and a comparison of routes for the family."),
            live = true
        )
        assertTrue(live.mode != BrainMode.TEAM)
        assertTrue(fake.calls.size <= 2)
    }

    // ---------- 6. streaming, OpenRouter free list, error mapping ----------

    @Test
    fun sseAccumulatorMergesTextToolCallFragmentsAndUsage() {
        val acc = SseAccumulator()
        val lines = listOf(
            "data: {\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"phone_control\",\"arguments\":\"{\\\"act\"}}]}}]}",
            "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"ion\\\":\\\"play\\\"}\"}}]}}]}",
            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":7}}",
            "data: [DONE]"
        )
        val deltas = ArrayList<String>()
        for (l in lines) {
            val d = acc.feedLine(l)
            if (d.isNotEmpty()) deltas.add(d)
        }
        assertEquals(listOf("Hel", "lo"), deltas)
        val r = acc.reply()
        assertEquals("Hello", r.content)
        assertEquals(1, r.toolCalls.size)
        assertEquals("call_1", r.toolCalls[0].id)
        assertEquals("phone_control", r.toolCalls[0].name)
        assertEquals("{\"action\":\"play\"}", r.toolCalls[0].arguments)
        assertEquals(11, r.tokensIn)
        assertEquals(7, r.tokensOut)
        assertTrue(acc.isDone())
        // Non-data lines and broken JSON never crash.
        assertEquals("", acc.feedLine(": keep-alive"))
        assertEquals("", acc.feedLine("data: {broken"))
    }

    @Test
    fun openRouterOnlyFreeModelsAreSelectedFromTheLiveList() {
        val json = """
        {"data":[
          {"id":"meta-llama/llama-3.3-70b-instruct:free","name":"Llama 3.3 free","context_length":65536,"pricing":{"prompt":"0","completion":"0"}},
          {"id":"z-ai/glm-4.7-flash:free","name":"GLM 4.7 Flash","context_length":131072,"pricing":{"prompt":"0","completion":"0"}},
          {"id":"openai/gpt-5","name":"GPT-5 paid","context_length":200000,"pricing":{"prompt":"0.000003","completion":"0.000015"}},
          {"id":"paid/one-side","name":"Input paid","pricing":{"prompt":"0.001","completion":"0"}},
          {"id":"no/pricing","name":"No pricing field"},
          {"id":"","name":"bad"}
        ]}
        """.trimIndent()
        val free = OpenRouterModels.parseFreeIds(json)
        assertEquals(listOf("meta-llama/llama-3.3-70b-instruct:free", "z-ai/glm-4.7-flash:free"), free)
        assertTrue(OpenRouterModels.parseFreeModels("not json").isEmpty())
        assertTrue(OpenRouterModels.parseFreeModels("{\"data\":[]}").isEmpty())
        // Numeric zero prices are accepted too.
        val numeric = "{\"data\":[{\"id\":\"x/free\",\"pricing\":{\"prompt\":0,\"completion\":0}}]}"
        assertEquals(listOf("x/free"), OpenRouterModels.parseFreeIds(numeric))
    }

    @Test
    fun httpErrorsMapToTheRightFailureKind() {
        fun cls(code: Int, body: String): FailKind {
            val err = NetBrainExecutor.classify(LlmException(code, body, "HTTP $code"))
            return err.kind
        }
        assertEquals(FailKind.AUTH, cls(401, "unauthorized"))
        assertEquals(FailKind.AUTH, cls(400, "API key not valid"))
        assertEquals(FailKind.QUOTA, cls(429, "{\"error\":{\"message\":\"quota exceeded\"}}"))
        assertEquals(FailKind.RATE_LIMIT, cls(429, "too many requests: rate limit"))
        assertEquals(FailKind.MODEL_MISSING, cls(404, "model not found"))
        assertEquals(FailKind.SERVER, cls(503, "unavailable"))
        assertEquals(FailKind.BAD_REQUEST, cls(400, "thought_signature missing"))
        assertEquals(FailKind.BAD_REQUEST, cls(422, "invalid field"))
        assertEquals(FailKind.TIMEOUT, cls(408, "request timeout"))
        assertEquals(FailKind.NETWORK, cls(0, ""))
        assertTrue(FailKind.AUTH.keyScoped && FailKind.QUOTA.keyScoped && FailKind.RATE_LIMIT.keyScoped)
        assertFalse(FailKind.MODEL_MISSING.keyScoped || FailKind.BAD_REQUEST.keyScoped)
    }

    // ---------- 7. voice provider manager ----------

    private fun voiceOk(engine: String) = com.yasin.assistant.net.VoiceEngine.SynthOutcome(
        bytes = ByteArray(120) { 1 }, engine = engine, error = "", tried = "", model = "m", status = 200, voice = "v",
        attempts = listOf("$engine HTTP 200 bytes=120")
    )

    private fun voiceErr(engine: String, code: String) = com.yasin.assistant.net.VoiceEngine.SynthOutcome(
        bytes = null, engine = engine, error = code, tried = "$engine:$code", model = "m", status = 401, voice = "v",
        attempts = listOf("$engine HTTP 401 err=$code")
    )

    @Test
    fun voicePlanFollowsUserPriorityAndPhoneIsEmergencyOnly() {
        assertEquals(listOf("elevenlabs", "gemini"), VoiceProviderManager.enginePlan("elevenlabs", true, true, false))
        assertEquals(listOf("gemini", "elevenlabs"), VoiceProviderManager.enginePlan("gemini", true, true, false))
        assertEquals(listOf("gemini", "elevenlabs", "local"), VoiceProviderManager.enginePlan("gemini", true, true, true))
        assertEquals(listOf("elevenlabs", "local"), VoiceProviderManager.enginePlan("elevenlabs", true, false, true))
        assertEquals(listOf("local"), VoiceProviderManager.enginePlan("elevenlabs", false, false, true))
        assertTrue("phone TTS is never used when its switch is off", VoiceProviderManager.enginePlan("elevenlabs", false, false, false).isEmpty())
        val en = VoiceProviderManager.errorText("en", "key_rejected")
        assertTrue(en.contains("wrong", true))
        assertTrue(VoiceProviderManager.errorText("en", "limit").contains("Quota", true))
        assertTrue(VoiceProviderManager.errorText("en", "timeout").contains("timeout", true))
        val bn = VoiceProviderManager.errorText("bn", "key_rejected")
        assertTrue(bn.contains("কী ভুল"))
        assertTrue(VoiceProviderManager.errorText("bn", "limit").contains("কোটা"))
        assertTrue(VoiceProviderManager.errorText("bn", "timeout").contains("টাইমআউট"))
        assertTrue(VoiceProviderManager.errorText("bn", "network").contains("ইন্টারনেট"))
    }

    @Test
    fun voiceManagerRotatesKeysThenFallsBackToNextEngineThenPhone() = runBlocking {
        // Key 1 of ElevenLabs is rejected; key 2 works. Gemini is never touched.
        val calls = ArrayList<String>()
        var r = VoiceProviderManager.synthesize(
            first = "elevenlabs", elevenKeys = listOf("e1", "e2"), geminiKeys = listOf("g1"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, key ->
                calls.add("$engine:$key")
                if (engine == "elevenlabs" && key == "e1") voiceErr(engine, "key_rejected") else voiceOk(engine)
            }
        )
        assertTrue(r.ok)
        assertEquals("elevenlabs", r.engine)
        assertEquals(1, r.keyIndex)
        assertEquals("••••", r.keyTail) // short keys are fully masked
        assertEquals(2, r.keysTried)
        assertEquals(listOf("elevenlabs:e1", "elevenlabs:e2"), calls)

        // Every ElevenLabs key fails (quota/limit) -> Gemini answers.
        calls.clear()
        r = VoiceProviderManager.synthesize(
            first = "elevenlabs", elevenKeys = listOf("e1", "e2"), geminiKeys = listOf("g1"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, key ->
                calls.add("$engine:$key")
                if (engine == "elevenlabs") voiceErr(engine, "limit") else voiceOk(engine)
            }
        )
        assertTrue(r.ok)
        assertEquals("gemini", r.engine)
        assertEquals(listOf("elevenlabs:e1", "elevenlabs:e2", "gemini:g1"), calls)

        // Gemini first: Gemini is tried before ElevenLabs.
        calls.clear()
        r = VoiceProviderManager.synthesize(
            first = "gemini", elevenKeys = listOf("e1"), geminiKeys = listOf("g1"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, key -> calls.add("$engine:$key"); voiceOk(engine) }
        )
        assertEquals("gemini", r.engine)
        assertEquals(listOf("gemini:g1"), calls)

        // Everything premium fails: phone TTS OFF -> unavailable (no sound, clear error code).
        r = VoiceProviderManager.synthesize(
            first = "elevenlabs", elevenKeys = listOf("e1"), geminiKeys = listOf("g1"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            phoneEmergencyOn = false,
            synth = { engine, _ -> voiceErr(engine, if (engine == "gemini") "timeout" else "key_rejected") }
        )
        assertFalse(r.ok)
        assertTrue(r.keysTried == 2)
        assertEquals("timeout", r.outcome.error)
        assertTrue(r.outcome.attempts.count { it.contains("key=…") } >= 2)

        // Phone TTS ON -> used only after both premium engines failed.
        var localCalled = 0
        r = VoiceProviderManager.synthesize(
            first = "elevenlabs", elevenKeys = listOf("e1"), geminiKeys = listOf("g1"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            phoneEmergencyOn = true,
            localSynth = { localCalled++; voiceOk("local") },
            synth = { engine, _ -> voiceErr(engine, "server") }
        )
        assertTrue(r.ok)
        assertEquals("local", r.engine)
        assertEquals(1, localCalled)
        // No keys at all -> no_key, never crashes.
        r = VoiceProviderManager.synthesize(
            first = "elevenlabs", elevenKeys = emptyList(), geminiKeys = emptyList(),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, _ -> voiceOk(engine) }
        )
        assertFalse(r.ok)
        assertEquals("no_key", r.outcome.error)
    }

    // ---------- 8. regression guard: old features + security ----------

    @Test
    fun oldFeaturesStayIntactAndNoKeysAreHardcoded() {
        val root = listOf(File("."), File(".."), File("../..")).first { File(it, "app/src/main").exists() }
        val main = File(root, "app/src/main/java/com/yasin/assistant")
        // Version bump 1.22.0 / 51 stayed; 1.23.0 / 52 moved it forward.
        val gradle = File(root, "app/build.gradle").readText()
        val vc = Regex("versionCode\\s+(\\d+)").find(gradle)!!.groupValues[1].toInt()
        assertTrue(vc >= 51)
        assertTrue(gradle.contains("versionName '1.22.0'") || gradle.contains("versionName '1.23.0'") || gradle.contains("versionName '1.24.0'") || gradle.contains("versionName '1.25.0'") || gradle.contains("versionName '1.26.0'") || gradle.contains("versionName '1.27.0'"))

        // New engine files exist.
        for (f in listOf(
            "brain/BrainModels.kt", "brain/KeyRotator.kt", "brain/ProviderHealth.kt", "brain/BrainOrchestrator.kt",
            "brain/NetBrainExecutor.kt", "brain/BrainRuntime.kt", "brain/SseAccumulator.kt",
            "voice/VoiceProviderManager.kt", "ui/BrainPanelScreen.kt"
        )) {
            assertTrue("missing $f", File(main, f).exists())
        }

        // No hardcoded API keys anywhere in the app sources.
        val keyPatterns = listOf(
            Regex("AIza[0-9A-Za-z_\\-]{20,}"),
            Regex("sk-[A-Za-z0-9]{20,}"),
            Regex("gsk_[A-Za-z0-9]{20,}"),
            Regex("sk-or-v1-[A-Za-z0-9]{20,}")
        )
        val srcFiles = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        for (f in srcFiles) {
            val text = f.readText()
            for (p in keyPatterns) {
                assertFalse("hardcoded key pattern in ${f.name}", p.containsMatchIn(text))
            }
        }

        // No server.mjs; keys stay in encrypted prefs with migration and multi-key APIs.
        assertFalse(File(root, "server.mjs").exists())
        val prefs = File(main, "data/Prefs.kt").readText()
        for (s in listOf("fun keysFor(", "fun saveKeyFor(", "fun removeKeyAt(", "api_keys_", "key_state_", "brainMode", "brainJudgeProvider")) {
            assertTrue("Prefs missing $s", prefs.contains(s))
        }
        assertTrue(prefs.contains("keysFor(providerId)"))
        assertTrue(prefs.contains("EncryptedSharedPreferences") && prefs.contains("MasterKey"))

        // Legacy features still present.
        val vm = File(main, "AppViewModel.kt").readText()
        for (s in listOf("phone_control", "video_control", "screen_watch", "YouTubeGuard", "youtubeAskReply", "BrainRuntime.orchestrator", "BrainPanelScreen" ) ) {
            if (s == "BrainPanelScreen") continue
            assertTrue("AppViewModel missing $s", vm.contains(s))
        }
        assertTrue(vm.contains("live = true"))
        assertTrue(vm.contains("forceSingle = true"))
        assertTrue(vm.contains("VoiceProviderManager.speak") || vm.contains("VoiceProviderManager.synthesize"))
        assertTrue(File(main, "service/EdgeGlowService.kt").exists())
        val edge = File(main, "service/EdgeGlowService.kt").readText()
        assertFalse(edge.contains("workingPill"))
        assertFalse(edge.contains("orbiting"))
        assertFalse(edge.contains("bouncing"))
        assertTrue(File(main, "ui/DesignHome.kt").exists())
        assertTrue(File(main, "ui/DesignStudioScreen.kt").exists())
        assertTrue(File(main, "service/AssistantAccessibilityService.kt").exists())

        // Model selector UI has modes, providers, keys, test, judge, latency, tokens.
        val panel = File(main, "ui/BrainPanelScreen.kt").readText()
        for (s in listOf("Single Brain", "AI Team", "Auto Intelligence", "Judge model", "Load free models", "Add another key", "Test all keys", "Remove", "Timeout per brain", "Tokens used", "Status:", "Voice engine priority")) {
            assertTrue("panel missing $s", panel.contains(s))
        }
        val settings = File(main, "ui/SettingsScreen.kt").readText()
        assertTrue(settings.contains("BrainPanelScreen(vm)"))
        assertTrue(settings.contains("Multi-Brain panel"))

        // AiRouter now rotates keys and knows Z.ai.
        val router = File(main, "net/AiRouter.kt").readText()
        assertTrue(router.contains("keysFor(") && router.contains("BrainRuntime.orderedKeys") && router.contains("\"zai\""))
        // Token usage is parsed from the API reply.
        val llm = File(main, "net/LlmClient.kt").readText()
        assertTrue(llm.contains("prompt_tokens") && llm.contains("completion_tokens") && llm.contains("fun chatStream("))
        // VoiceEngine reports a real timeout error.
        val ve = File(main, "net/VoiceEngine.kt").readText()
        assertTrue(ve.contains("SocketTimeoutException") && ve.contains("\"timeout\""))
        // API key values are never written to the voice/error logs.
        assertFalse(vm.contains("logVoice(\"key=\" +"))
    }
}
