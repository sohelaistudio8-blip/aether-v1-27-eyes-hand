package com.yasin.assistant.brain

import com.yasin.assistant.net.LlmClient
import com.yasin.assistant.net.LlmException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException

/** Real HTTP executor for the Multi-Brain engine. Runs all network work on Dispatchers.IO. */
class NetBrainExecutor : BrainExecutor {
    override suspend fun call(call: BrainCall): BrainOutcome = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        try {
            val readMs = call.timeoutMs.coerceIn(5_000L, 180_000L).toInt()
            val reply = if (call.stream) {
                LlmClient.chatStream(call.baseUrl, call.apiKey, call.model, call.messages, call.tools, readMs, call.onDelta)
            } else {
                LlmClient.chat(call.baseUrl, call.apiKey, call.model, call.messages, call.tools, readTimeoutMs = readMs)
            }
            BrainOutcome.Ok(reply, (System.currentTimeMillis() - t0).coerceAtLeast(0L), reply.tokensIn, reply.tokensOut)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LlmException) {
            classify(e)
        } catch (e: SocketTimeoutException) {
            BrainOutcome.Err(0, FailKind.TIMEOUT, "timeout")
        } catch (e: IOException) {
            BrainOutcome.Err(0, FailKind.NETWORK, e.javaClass.simpleName)
        } catch (e: Exception) {
            BrainOutcome.Err(0, FailKind.UNKNOWN, e.javaClass.simpleName)
        }
    }

    companion object {
        /** Maps an HTTP/API failure to a failure kind (pure, unit-testable). */
        fun classify(e: LlmException): BrainOutcome.Err {
            val b = e.body.lowercase()
            val kind = when {
                e.isThoughtSignature() -> FailKind.BAD_REQUEST
                e.isAuth() -> FailKind.AUTH
                e.isRateLimit() -> if (b.contains("quota") || b.contains("resource_exhausted") || b.contains("insufficient") || b.contains("billing")) {
                    FailKind.QUOTA
                } else {
                    FailKind.RATE_LIMIT
                }
                e.isModelMissing() -> FailKind.MODEL_MISSING
                e.code == 408 -> FailKind.TIMEOUT
                e.code >= 500 -> FailKind.SERVER
                e.code == 0 -> FailKind.NETWORK
                e.code in 400..499 -> FailKind.BAD_REQUEST
                else -> FailKind.UNKNOWN
            }
            return BrainOutcome.Err(e.code, kind, (e.message ?: "").take(160))
        }
    }
}
