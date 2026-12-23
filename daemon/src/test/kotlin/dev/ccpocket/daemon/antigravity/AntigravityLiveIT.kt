package dev.ccpocket.daemon.antigravity

import dev.ccpocket.daemon.acp.AcpLiveHarness
import dev.ccpocket.daemon.agent.AgentEvent
import dev.ccpocket.daemon.agent.AgentSpec
import dev.ccpocket.protocol.ChatRole
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Opt-in. Two real local agy processes, one conversation, no relay or daemon. Consumes account quota. */
class AntigravityLiveIT {
    @Test
    fun newAndResume() {
        if (System.getenv("CC_POCKET_AGY_LIVE") != "1") return
        val dir = Files.createTempDirectory("pairlet-agy-test").toRealPath()
        val marker = "AGY" + UUID.randomUUID().toString().take(8)
        try {
            runBlocking {
                // The test JVM uses a disposable user.home. Only read the CLI index from the real account.
                val store = AntigravityStore(Path.of(System.getenv("HOME"), ".gemini"))
                val catalog = AntigravityModels.fetch()
                assertTrue(catalog.models.isNotEmpty(), catalog.error)
                suspend fun turn(spec: AgentSpec, prompt: String): String {
                    val backend = AntigravityBackend(store)
                    return AcpLiveHarness(backend, spec, "agy").start().use { harness ->
                        backend.sendPrompt(prompt, emptyList())
                        val turn = harness.turn(90_000) {
                            backend.respondPermission(it.requestId, false, false, it.input, null, null)
                        }
                        assertEquals(false, turn.result?.isError, turn.result?.finalText)
                        assertTrue(turn.text.contains(marker), "Expected the marker in the streamed reply")
                        assertTrue(turn.events.any { it is AgentEvent.AssistantUsage })
                        assertNotNull(harness.sessionId)
                    }
                }
                val id = turn(
                    AgentSpec(dir, model = catalog.models.first(), effort = "medium"),
                    "Remember this marker for my next message: $marker. Reply only with the marker. Do not use any tools.",
                )
                val backend = AntigravityBackend(store)
                val wd = dir.toString()
                assertTrue(backend.listSessions(wd).any { it.sessionId == id })
                val history = backend.replayHistory(wd, id)
                assertTrue(history.any { it.role == ChatRole.USER && marker in it.text })
                assertTrue(history.any { it.role == ChatRole.ASSISTANT && marker in it.text })
                val resumed = turn(
                    AgentSpec(dir, resumeId = id),
                    "Reply only with the marker from my previous message. Do not use any tools.",
                )
                assertEquals(id, resumed)
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
