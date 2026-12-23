package dev.ccpocket.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.assertFailsWith
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pre-#119 `pocket/sessions` body shape (no `groups`) — used to prove an old app skips a populated
 *  `groups` array-of-objects via ignoreUnknownKeys. A top-level @Serializable so the plugin generates its serializer. */
@kotlinx.serialization.Serializable
private data class OldSessions(val workdir: String, val items: List<SessionSummary> = emptyList())

/** The pre-#201 `pocket/ask` body shape (no `noAutoDeny`) — proves an already-shipped phone skips the new
 *  flag and still reads `timeoutSec`, so it draws a correct-if-slow ring instead of dropping the frame. */
@Serializable
private data class OldPermissionAsk(
    val convoId: String,
    val askId: String,
    val tool: String,
    val inputPreview: String,
    val timeoutSec: Int? = null,
)

/** The pre-#183 model-list shape — proves an already-shipped client skips the new nested capability rows. */
@Serializable
private data class OldModelsList(
    val agent: AgentKind = AgentKind.CLAUDE,
    val models: List<String> = emptyList(),
    val error: String? = null,
    val gatewayModels: List<String> = emptyList(),
)

/** The pre-catalog-cache `pocket/models.fetch` shape (no `forceRefresh`/`requestId`) — an older daemon's view of a
 *  new app's request. */
@Serializable
private data class OldFetchModels(val agent: AgentKind = AgentKind.CLAUDE, val workdir: String? = null)

/** The pre-catalog-cache capability row (no display/visibility/upgrade facts). */
@Serializable
private data class OldModelCapabilities(
    val model: String,
    val reasoningEfforts: List<String> = emptyList(),
    val defaultReasoningEffort: String? = null,
    val serviceTiers: List<ModelServiceTier> = emptyList(),
)

/** The pre-catalog-cache list shape WITH capability rows (post-#183, pre-2026-10): an already-shipped phone that
 *  reconciles preferences from the rows must still decode a new daemon's frame row by row. */
@Serializable
private data class OldCapabilityModelsList(
    val agent: AgentKind = AgentKind.CLAUDE,
    val models: List<String> = emptyList(),
    val error: String? = null,
    val modelCapabilities: List<OldModelCapabilities> = emptyList(),
)

/** The pre-#332 tool-event shape — proves an already-shipped client skips the new images array. */
@Serializable
private data class OldToolEvent(
    val convoId: String,
    val seq: Long,
    val phase: ToolPhase,
    val tool: String,
    val inputPreview: String? = null,
    val ok: Boolean? = null,
    val toolUseId: String? = null,
    val parentToolUseId: String? = null,
    val output: String? = null,
)

@Serializable
private data class OldDirectories(val entries: List<DirectoryEntry>, val root: String? = null)

@Serializable
private data class OldListDirectories(val root: String? = null)

class SerializationRoundTripTest {
    @Test fun homeHistoryIsOptInAndDirectoryFramesRemainReadableByOldPeers() {
        assertFalse(PocketJson.decodeFromString<ClientCaps>("{}").supportsSessionProgress)
        val legacy = PocketJson.decodeFromString<Directories>("""{"entries":[], "root":"/repo"}""")
        assertFalse(legacy.homeHistoryAvailable)
        assertTrue(legacy.updates.isEmpty())
        assertTrue(PocketJson.decodeFromString<ListDirectories>("{}").follow.isEmpty())

        val thread = HomeThread("/repo", AgentKind.CODEX, "session")
        val progress = SessionProgress("done", 12, completed = true, userAt = 10)
        val listing = legacy.copy(updates = listOf(HomeUpdate(thread, progress)), homeHistoryAvailable = true)
        val request = ListDirectories("/repo", follow = listOf(thread))
        assertEquals(OldDirectories(emptyList(), "/repo"),
            PocketJson.decodeFromString<OldDirectories>(PocketJson.encodeToString(listing)))
        assertEquals(OldListDirectories("/repo"),
            PocketJson.decodeFromString<OldListDirectories>(PocketJson.encodeToString(request)))

        val query = ListHomeHistory("q", known = listOf(thread))
        val page = HomeHistoryPage("q", listOf(HomeHistoryRow(thread, "title", progress)), nextCursor = "next")
        for ((wireName, body) in listOf("pocket/home.list" to query, "pocket/home.page" to page)) {
            val frame = Envelope(id = "history", ts = 13, body = body)
            val wire = PocketJson.encodeToString(frame)
            assertTrue("\"t\":\"$wireName\"" in wire, wire)
            assertEquals(frame, PocketJson.decodeFromString<Envelope>(wire))
        }
    }


    @Test fun compactMetadataPreservesEnvelopesAndUnknownNestedFields() {
        val oldBody = """{"t":"pocket/session.live","convoId":"c","workdir":"/w"}"""
        val oldEnvelope = """{"id":"fixture","ts":0,"body":$oldBody}"""
        assertEquals(SessionLive("c", "/w"), PocketJson.decodeFromString<Envelope>(oldEnvelope).body)
        val unknown = oldBody.dropLast(1) + """, "futureCompact":{"items":[{"nested":true},null]}}"""
        assertEquals(SessionLive("c", "/w"), PocketJson.decodeFromString<Envelope>(
            """{"id":"fixture","ts":0,"body":$unknown}""").body)
        for (body in listOf<Frame>(
            SessionLive("c", "/w", contextUsedAuthoritative = true, compactSummary = "summary"),
            ConvoHistory("c", listOf(HistoryMessage(ChatRole.USER, "summary", compactSummary = true))),
        )) {
            val env = Envelope("fixture", 0, body = body)
            assertEquals(env, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(env)))
        }
    }

    @Test fun diagnosticTailFieldsKeepEveryOldEnvelopeAndUnknownNestedSkipPath() {
        val context = DiagnosticContext("1234567890abcdef1234567890abcdef", 1, "1234567890abcdef")
        val cases = listOf<Triple<String, Frame, Frame>>(
            Triple("""{"t":"pocket/session.open","workdir":"/w"}""", OpenSession("/w"), OpenSession("/w", diagnostic = context)),
            Triple("""{"t":"pocket/prompt","convoId":"c","text":"fixture"}""", SendPrompt("c", "fixture"), SendPrompt("c", "fixture", diagnostic = context)),
            Triple("""{"t":"pocket/verdict","convoId":"c","askId":"a","decision":"allow"}""", PermissionVerdict("c", "a", Decision.ALLOW), PermissionVerdict("c", "a", Decision.ALLOW, diagnostic = context)),
            Triple("""{"t":"pocket/file.read","workdir":"/w","sessionId":"s","path":"f"}""", ReadFile("/w", "s", "f"), ReadFile("/w", "s", "f", diagnostic = context)),
            Triple("""{"t":"pocket/file.export","convoId":"c","workdir":"/w","sessionId":"s","path":"f"}""", ExportFile("c", "/w", "s", "f"), ExportFile("c", "/w", "s", "f", diagnostic = context)),
            Triple("""{"t":"pocket/session.live","convoId":"c","workdir":"/w"}""", SessionLive("c", "/w"), SessionLive("c", "/w", diagnostic = context)),
            Triple("""{"t":"pocket/history","convoId":"c","messages":[]}""", ConvoHistory("c", emptyList()), ConvoHistory("c", emptyList(), diagnostic = context)),
            Triple("""{"t":"pocket/file.content","workdir":"/w","sessionId":"s","path":"f"}""", FileContent("/w", "s", "f"), FileContent("/w", "s", "f", diagnostic = context)),
            Triple("""{"t":"pocket/file.content.chunk","workdir":"/w","sessionId":"s","path":"f","idx":0,"last":true,"base64":"AAAA"}""", FileContentChunk("/w", "s", "f", 0, true, "AAAA"), FileContentChunk("/w", "s", "f", 0, true, "AAAA", diagnostic = context)),
        )
        for ((body, legacy, populated) in cases) {
            val raw = """{"id":"fixture","ts":0,"body":$body}"""
            assertEquals(legacy, PocketJson.decodeFromString<Envelope>(raw).body, body)
            assertFalse("\"diagnostic\"" in PocketJson.encodeToString(Envelope("fixture", 0, body = legacy)), body)
            val encoded = PocketJson.encodeToString(Envelope("fixture", 0, body = populated))
            assertEquals(populated, PocketJson.decodeFromString<Envelope>(encoded).body)
            val futureBody = body.dropLast(1) + """, "futureRows":[{"items":[1,{"nested":true}]}],"futureMap":{"key":{"values":[1,2]}}}"""
            assertEquals(legacy, PocketJson.decodeFromString<Envelope>("""{"id":"fixture","ts":0,"body":$futureBody}""").body)
        }
        val attached = PocketJson.encodeToString<Frame>(Attached(Role.DAEMON, "a"))
        assertFalse("connectionId" in attached)
        assertFalse("peerConnectionId" in attached)
        assertFalse("connectionId" in PocketJson.encodeToString<Frame>(PeerPresence(true)))
    }


    @Test
    fun openSession_discriminator_defaults_and_null_omission() {
        val env = Envelope(id = "1", ts = 7, body = OpenSession(workdir = "/x"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/session.open\"" in json, json)
        assertTrue("\"to\":\"PEER\"" in json, json)        // encodeDefaults
        assertTrue("\"mode\":\"default\"" in json, json)   // encodeDefaults
        assertFalse("resumeId" in json, json)              // explicitNulls=false
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun backend_native_session_settings_are_additive_and_legacy_safe() {
        val open = OpenSession(
            workdir = "/x",
            effort = "ultra",
            permissionMode = CLAUDE_PERMISSION_MODE_AUTO,
            serviceTier = "priority",
            thinking = false,
        )
        val openJson = PocketJson.encodeToString(open)
        assertTrue("\"mode\":\"default\"" in openJson, openJson) // old daemon keeps its safe fallback
        assertTrue("\"permissionMode\":\"auto\"" in openJson, openJson)
        assertTrue("\"serviceTier\":\"priority\"" in openJson, openJson)
        assertTrue("\"thinking\":false" in openJson, openJson) // #345: rides alongside, effort untouched
        assertEquals(open, PocketJson.decodeFromString<OpenSession>(openJson))

        val live = SessionLive(
            "c1",
            "/x",
            "sid",
            title = "Authoritative session title",
            mode = PermissionMode.DEFAULT,
            effort = "max",
            permissionMode = CLAUDE_PERMISSION_MODE_AUTO,
            serviceTier = "priority",
            thinking = false,
        )
        val liveJson = PocketJson.encodeToString(live)
        assertTrue("\"title\":\"Authoritative session title\"" in liveJson, liveJson)
        assertTrue("\"thinking\":false" in liveJson, liveJson)
        assertEquals(live, PocketJson.decodeFromString<SessionLive>(liveJson))

        // Frames sent before #183 omit both native fields and continue to decode to null.
        val legacy = """{"workdir":"/x","mode":"default","effort":"high"}"""
        assertEquals(
            OpenSession(workdir = "/x", effort = "high"),
            PocketJson.decodeFromString<OpenSession>(legacy),
        )
    }

    @Test
    fun backend_native_switches_roundtrip_and_keep_legacy_defaults() {
        val mode = Envelope(
            id = "mode",
            ts = 1,
            body = SwitchMode("c1", PermissionMode.DEFAULT, CLAUDE_PERMISSION_MODE_AUTO),
        )
        val modeJson = PocketJson.encodeToString(mode)
        assertTrue("\"t\":\"pocket/mode.switch\"" in modeJson, modeJson)
        assertTrue("\"permissionMode\":\"auto\"" in modeJson, modeJson)
        assertEquals(mode, PocketJson.decodeFromString<Envelope>(modeJson))
        assertEquals(
            SwitchMode("c1", PermissionMode.DEFAULT),
            PocketJson.decodeFromString<SwitchMode>("""{"convoId":"c1","mode":"default"}"""),
        )
        assertFalse("permissionMode" in PocketJson.encodeToString(SwitchMode("c1", PermissionMode.DEFAULT)))

        val tier = Envelope(id = "tier", ts = 2, body = SwitchServiceTier("c1", "priority"))
        val tierJson = PocketJson.encodeToString(tier)
        assertTrue("\"t\":\"pocket/serviceTier.switch\"" in tierJson, tierJson)
        assertEquals(tier, PocketJson.decodeFromString<Envelope>(tierJson))
        assertEquals(
            SwitchServiceTier("c1"),
            PocketJson.decodeFromString<SwitchServiceTier>("""{"convoId":"c1"}"""),
        )
        assertFalse("serviceTier" in PocketJson.encodeToString(SwitchServiceTier("c1")))
        val off = SwitchServiceTier("c1", STANDARD_SERVICE_TIER)
        assertEquals(off, PocketJson.decodeFromString<SwitchServiceTier>(PocketJson.encodeToString(off)))
    }

    @Test
    fun modelsList_roundtrips_dynamic_backend_capabilities() {
        val fast = ModelServiceTier("priority", "Fast", "Lower latency")
        val models = ModelsList(
            agent = AgentKind.CODEX,
            models = listOf("gpt-5.6-sol"),
            configuredModel = "gpt-5.6-sol",
            supportsStandardSpeed = true,
            supportedEfforts = listOf("low", "medium", "high", "xhigh", "max", "ultra"),
            permissionModes = listOf(CLAUDE_PERMISSION_MODE_AUTO),
            modelCapabilities = listOf(
                ModelCapabilities(
                    model = "gpt-5.6-sol",
                    reasoningEfforts = listOf("low", "medium", "high", "xhigh", "max", "ultra"),
                    defaultReasoningEffort = "medium",
                    serviceTiers = listOf(fast),
                ),
            ),
        )
        assertEquals(models, PocketJson.decodeFromString<ModelsList>(PocketJson.encodeToString(models)))

        val legacy = """{"agent":"codex","models":["gpt-5.5"]}"""
        assertEquals(
            ModelsList(agent = AgentKind.CODEX, models = listOf("gpt-5.5")),
            PocketJson.decodeFromString<ModelsList>(legacy),
        )

        // An old phone's concrete serializer must skip the populated array-of-objects, not merely
        // tolerate an unknown scalar field.
        assertEquals(
            OldModelsList(agent = AgentKind.CODEX, models = listOf("gpt-5.6-sol")),
            PocketJson.decodeFromString<OldModelsList>(PocketJson.encodeToString(models)),
        )
    }

    @Test
    fun modelCatalogMeta_and_display_facts_are_additive_and_legacy_safe() {
        // Codex catalog cache (2026-10): provenance rides a trailing optional object; display facts ride
        // trailing defaults on the capability row. Full round-trip first.
        val list = ModelsList(
            agent = AgentKind.CODEX,
            models = listOf("gpt-6-astra", "gpt-6-sol"),
            modelCapabilities = listOf(
                ModelCapabilities(
                    "gpt-6-astra", listOf("low", "high"), "medium", listOf(ModelServiceTier("priority", "Fast", "2x")),
                    displayName = "GPT-6-Astra", isDefault = true,
                ),
                ModelCapabilities("gpt-5.5", hidden = true, upgradeTo = "gpt-6-astra", defaultServiceTier = "priority"),
            ),
            catalog = ModelCatalogMeta(
                source = MODEL_CATALOG_SOURCE_DYNAMIC, scope = "0123456789abcdef", contentVersion = "fedcba9876543210",
                checkedAt = 1_700_000_000_000, changedAt = 1_699_000_000_000, upstreamAt = null, refreshing = true, cliVersion = "0.155.1",
            ),
        )
        val json = PocketJson.encodeToString(list)
        assertEquals(list, PocketJson.decodeFromString<ModelsList>(json))
        assertTrue("\"refreshing\":true" in json, json)
        assertFalse("upstreamAt" in json, "an unknown upstream time stays OFF the wire (explicitNulls=false), never reads as 'now'")

        // an older daemon's frame: no catalog → null = compatibility mode; sparse capability rows keep their defaults
        val legacy = PocketJson.decodeFromString<ModelsList>("""{"agent":"codex","models":["gpt-5.5"],"modelCapabilities":[{"model":"gpt-5.5"}]}""")
        assertNull(legacy.catalog)
        assertEquals(ModelCapabilities("gpt-5.5"), legacy.modelCapabilities.single())

        // a FUTURE daemon's source label is a tolerant string, not an enum — it decodes, the client renders "unknown"
        val future = PocketJson.decodeFromString<ModelCatalogMeta>("""{"source":"quantum-sync","scope":"x","novelField":1}""")
        assertEquals("quantum-sync", future.source)
        assertFalse(future.refreshing)

        // an already-shipped phone's concrete serializer skips the populated object and the new row fields
        assertEquals(
            OldModelsList(agent = AgentKind.CODEX, models = listOf("gpt-6-astra", "gpt-6-sol")),
            PocketJson.decodeFromString<OldModelsList>(json),
        )

        // the refresh request flag: default false, omitted-by-old-app decodes false, old daemon ignores it
        val legacyRequest = PocketJson.decodeFromString<FetchModels>("""{"agent":"codex"}""")
        assertFalse(legacyRequest.forceRefresh)
        assertNull(legacyRequest.requestId, "an already-shipped app sends no requestId — the daemon's one-frame path")
        val forced = FetchModels(agent = AgentKind.CODEX, forceRefresh = true, requestId = "r-7", workdir = "/w")
        assertTrue("\"forceRefresh\":true" in PocketJson.encodeToString(forced))
        assertTrue("\"requestId\":\"r-7\"" in PocketJson.encodeToString(forced))
        assertEquals(forced, PocketJson.decodeFromString<FetchModels>(PocketJson.encodeToString(forced)))

        // the echo: absent from an older daemon / an untagged request, carried verbatim otherwise, skipped by an old app
        assertNull(legacy.requestId)
        val echoed = list.copy(requestId = "r-7", catalog = list.catalog?.copy(source = MODEL_CATALOG_SOURCE_DYNAMIC_UNCONFIRMED))
        val echoedJson = PocketJson.encodeToString(echoed)
        assertEquals(echoed, PocketJson.decodeFromString<ModelsList>(echoedJson))
        assertFalse("requestId" in json, "no request id → no key on the wire")
        assertEquals(OldModelsList(agent = AgentKind.CODEX, models = listOf("gpt-6-astra", "gpt-6-sol")), PocketJson.decodeFromString<OldModelsList>(echoedJson))

        // ① an OLD DAEMON decodes a new app's request (token + flag present) as the plain request it knows
        assertEquals(
            OldFetchModels(agent = AgentKind.CODEX, workdir = "/w"),
            PocketJson.decodeFromString<OldFetchModels>(PocketJson.encodeToString(forced)),
        )
        // ② an OLD APP's capability-row serializer skips the new display/visibility/upgrade fields row by row
        assertEquals(
            OldCapabilityModelsList(
                agent = AgentKind.CODEX, models = listOf("gpt-6-astra", "gpt-6-sol"),
                modelCapabilities = listOf(
                    OldModelCapabilities("gpt-6-astra", listOf("low", "high"), "medium", listOf(ModelServiceTier("priority", "Fast", "2x"))),
                    OldModelCapabilities("gpt-5.5"),
                ),
            ),
            PocketJson.decodeFromString<OldCapabilityModelsList>(echoedJson),
        )
        // ③ a list without provenance (any non-Codex backend, an untagged answer) puts NO catalog/requestId key on the wire
        val plainJson = PocketJson.encodeToString(ModelsList(agent = AgentKind.CLAUDE, models = listOf("fable")))
        assertFalse("catalog" in plainJson, plainJson)
        assertFalse("requestId" in plainJson, plainJson)
        assertNull(PocketJson.decodeFromString<ModelsList>(plainJson).catalog)
    }

    @Test
    fun agentPresets_are_additive_and_legacy_safe() {
        // issue #333: a third axis next to modePresets/models — DeepSeek Harness agent presets
        val advertised = ModelsList(
            agent = AgentKind.DSH,
            models = listOf("deepseek-v4-flash", "deepseek-v4-pro"),
            agentPresets = listOf(
                AgentPresetInfo("standard", "Standard", recommended = true),
                AgentPresetInfo("minimal", "Minimal", "Fewer tools, terse replies"),
                AgentPresetInfo("my-reviewer", "My reviewer", custom = true),
            ),
        )
        assertEquals(advertised, PocketJson.decodeFromString<ModelsList>(PocketJson.encodeToString(advertised)))

        // an old daemon's frame (no field) decodes to empty = "not advertised"
        assertEquals(
            emptyList<AgentPresetInfo>(),
            PocketJson.decodeFromString<ModelsList>("""{"agent":"dsh","models":["deepseek-v4-flash"]}""").agentPresets,
        )
        // a sparse row (future daemon sending only the id) still decodes, label falls back to the id
        assertEquals(
            AgentPresetInfo("ptc"),
            PocketJson.decodeFromString<AgentPresetInfo>("""{"id":"ptc"}"""),
        )
        // an already-shipped phone's concrete serializer skips the populated rows entirely
        assertEquals(
            OldModelsList(agent = AgentKind.DSH, models = listOf("deepseek-v4-flash", "deepseek-v4-pro")),
            PocketJson.decodeFromString<OldModelsList>(PocketJson.encodeToString(advertised)),
        )

        // the chosen preset rides OpenSession/SessionLive as trailing optionals, omitted when null
        val open = OpenSession(workdir = "/x", agent = AgentKind.DSH, agentPreset = "minimal")
        val openJson = PocketJson.encodeToString(open)
        assertTrue("\"agentPreset\":\"minimal\"" in openJson, openJson)
        assertEquals(open, PocketJson.decodeFromString<OpenSession>(openJson))
        assertFalse("agentPreset" in PocketJson.encodeToString(OpenSession(workdir = "/x")))
        assertEquals(
            OpenSession(workdir = "/x", agent = AgentKind.DSH),
            PocketJson.decodeFromString<OpenSession>("""{"workdir":"/x","agent":"dsh"}"""),
        )
        val live = SessionLive(convoId = "c", workdir = "/x", agent = AgentKind.DSH, agentPreset = "minimal")
        assertEquals(live, PocketJson.decodeFromString<SessionLive>(PocketJson.encodeToString(live)))
        assertNull(PocketJson.decodeFromString<SessionLive>("""{"convoId":"c","workdir":"/x"}""").agentPreset)
    }

    @Test
    fun toolEvent_images_are_additive_and_legacy_safe() {
        // issue #332: a RESULT-phase tool event carrying a downscaled screenshot
        val ev = ToolEvent(
            convoId = "c", seq = 9, phase = ToolPhase.RESULT, tool = "mcp__playwright__browser_take_screenshot",
            ok = true, toolUseId = "tu1", output = "Took the viewport screenshot",
            images = listOf(ImageData("image/jpeg", "aGVsbG8=")),
        )
        assertEquals(ev, PocketJson.decodeFromString<ToolEvent>(PocketJson.encodeToString(ev)))
        // an old daemon's frame (no key) decodes to empty — the pre-#332 card
        assertEquals(
            emptyList<ImageData>(),
            PocketJson.decodeFromString<ToolEvent>("""{"convoId":"c","seq":1,"phase":"result","tool":"Agent","output":"done"}""").images,
        )
        // an old client's concrete serializer skips the populated array
        assertEquals(
            OldToolEvent("c", 9, ToolPhase.RESULT, "mcp__playwright__browser_take_screenshot", ok = true, toolUseId = "tu1", output = "Took the viewport screenshot"),
            PocketJson.decodeFromString<OldToolEvent>(PocketJson.encodeToString(ev)),
        )
        // a TOOL history row may now carry images too — same field, same shape as the USER row
        val row = HistoryMessage(role = ChatRole.TOOL, text = "", tool = "Bash", images = listOf(ImageData("image/png", "AA==")))
        assertEquals(row, PocketJson.decodeFromString<HistoryMessage>(PocketJson.encodeToString(row)))
    }

    @Test
    fun toolEvent_outcomeOnly_and_clientCaps_supportsToolOutcomes_are_additive_and_legacy_safe() {
        // issue #380 live folding: the bare outcome RESULT
        val ev = ToolEvent(convoId = "c", seq = 3, phase = ToolPhase.RESULT, tool = "Bash", ok = true, toolUseId = "tu2", outcomeOnly = true)
        assertEquals(ev, PocketJson.decodeFromString<ToolEvent>(PocketJson.encodeToString(ev)))
        // an old daemon's frame (no key) is not an outcome-only frame
        assertEquals(false, PocketJson.decodeFromString<ToolEvent>("""{"convoId":"c","seq":1,"phase":"result","tool":"Agent","output":"done"}""").outcomeOnly)
        // an old client's concrete serializer skips the flag and still reads a plain RESULT that patches ok
        assertEquals(
            OldToolEvent("c", 3, ToolPhase.RESULT, "Bash", ok = true, toolUseId = "tu2"),
            PocketJson.decodeFromString<OldToolEvent>(PocketJson.encodeToString(ev)),
        )
        // the capability bit is trailing-optional: absent = false, and it round-trips
        assertEquals(false, PocketJson.decodeFromString<ClientCaps>("""{"supportsAgents":["kimi"]}""").supportsToolOutcomes)
        val caps = ClientCaps(supportsAgents = listOf("kimi"), supportsToolOutcomes = true)
        assertEquals(caps, PocketJson.decodeFromString<ClientCaps>(PocketJson.encodeToString(caps)))
    }

    @Test
    fun daemonInfo_quotaAgents_is_additive_and_absent_means_legacy_claude_only() {
        val info = DaemonInfo(daemonVersion = "1.9.7", quotaAgents = listOf("claude", "codex"))
        assertEquals(info, PocketJson.decodeFromString<DaemonInfo>(PocketJson.encodeToString(info)))
        assertEquals(emptyList<String>(), PocketJson.decodeFromString<DaemonInfo>("""{"daemonVersion":"1.9.6"}""").quotaAgents)
    }

    @Test
    fun modePresets_are_additive_and_legacy_safe() {
        // round-trip with the full row shape, including a hypothetical FUTURE preset the App doesn't know
        val advertised = ModelsList(
            agent = AgentKind.CODEX,
            models = listOf("gpt-5.6-sol"),
            modePresets = listOf(
                AgentModePreset(PermissionMode.DEFAULT, "balanced", "Balanced", recommended = true),
                AgentModePreset(PermissionMode.BYPASS_PERMISSIONS, "full", "Full access", danger = true),
                AgentModePreset(PermissionMode.ACCEPT_EDITS, "yolo-sandboxed", "Sandboxed auto", "New in codex 0.150"),
            ),
        )
        assertEquals(advertised, PocketJson.decodeFromString<ModelsList>(PocketJson.encodeToString(advertised)))

        // an old daemon's frame (no field) decodes to empty = "not advertised", the App's fallback signal
        assertEquals(
            emptyList<AgentModePreset>(),
            PocketJson.decodeFromString<ModelsList>("""{"agent":"codex","models":["gpt-5.5"]}""").modePresets,
        )

        // a FUTURE daemon's unknown mode value coerces to the declared default instead of hard-failing
        // the whole frame on a shipped phone (coerceInputValues + the field default — wire-compat review)
        assertEquals(
            AgentModePreset(PermissionMode.DEFAULT, "quantum", "Quantum", danger = true),
            PocketJson.decodeFromString<AgentModePreset>(
                """{"mode":"some-future-mode","id":"quantum","label":"Quantum","danger":true}""",
            ),
        )

        // an already-shipped phone's concrete serializer skips the populated rows entirely
        assertEquals(
            OldModelsList(agent = AgentKind.CODEX, models = listOf("gpt-5.6-sol")),
            PocketJson.decodeFromString<OldModelsList>(PocketJson.encodeToString(advertised)),
        )
    }

    @Test
    fun thinking_toggle_is_additive_and_legacy_safe() {
        // #345: the daemon advertises; absent field on an old daemon decodes to false = "don't show the switch"
        val advertised = ModelsList(agent = AgentKind.CLAUDE, models = listOf("opus"), supportsThinkingToggle = true)
        assertTrue(
            "\"supportsThinkingToggle\":true" in PocketJson.encodeToString(advertised),
            "a new daemon must announce the toggle explicitly",
        )
        // encodeDefaults emits the false default explicitly (same wire shape as gatewayModels:[]) —
        // what matters is that it reads back as not-advertised, never as a claim
        assertTrue(
            "\"supportsThinkingToggle\":false" in PocketJson.encodeToString(ModelsList(agent = AgentKind.CLAUDE, models = listOf("opus"))),
            "an unadvertised backend encodes the explicit false default",
        )
        assertEquals(
            false,
            PocketJson.decodeFromString<ModelsList>("""{"agent":"claude","models":["opus"]}""").supportsThinkingToggle,
            "an old daemon's frame (no field) reads as not-advertised",
        )
        // and an already-shipped phone skips the unknown key without failing the frame
        assertEquals(
            OldModelsList(agent = AgentKind.CLAUDE, models = listOf("opus")),
            PocketJson.decodeFromString<OldModelsList>(PocketJson.encodeToString(advertised)),
        )
    }

    @Test
    fun all_permission_modes_roundtrip() {
        val expected = mapOf(
            PermissionMode.DEFAULT to "default",
            PermissionMode.ACCEPT_EDITS to "acceptEdits",
            PermissionMode.PLAN to "plan",
            PermissionMode.BYPASS_PERMISSIONS to "bypassPermissions",
        )
        for ((mode, name) in expected) {
            assertEquals("\"$name\"", PocketJson.encodeToString(mode))
            assertEquals(mode, PocketJson.decodeFromString<PermissionMode>("\"$name\""))
        }
    }

    @Test
    fun decision_serializes_lowercase() {
        assertEquals("\"allow\"", PocketJson.encodeToString(Decision.ALLOW))
        assertEquals("\"deny\"", PocketJson.encodeToString(Decision.DENY))
    }

    @Test
    fun assistantChunk_with_text_piece_roundtrips() {
        val env = Envelope(id = "2", ts = 0, body = AssistantChunk("c1", 3, StreamPiece.Text("hi")))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/chunk\"" in json, json)
        assertTrue("\"t\":\"text\"" in json, json) // nested StreamPiece discriminator
        val back = PocketJson.decodeFromString<Envelope>(json)
        assertEquals(env, back)
        assertTrue((back.body as AssistantChunk).piece is StreamPiece.Text)
    }

    @Test
    fun unknown_keys_are_tolerated() {
        val json =
            """{"id":"9","ts":0,"to":"PEER","body":{"t":"pocket/prompt","convoId":"c","text":"hey","future":123}}"""
        val back = PocketJson.decodeFromString<Envelope>(json)
        assertEquals(SendPrompt("c", "hey"), back.body)
        // structured unknown keys too — the exact skip path an OLD peer takes over a NEW peer's
        // added array-of-objects/map fields (e.g. PermissionAsk.questions, PermissionVerdict.answers)
        val structured =
            """{"id":"10","ts":0,"to":"PEER","body":{"t":"pocket/verdict","convoId":"c","askId":"a","decision":"allow",
               "future":[{"q":"x","opts":[{"a":1}]}],"futureMap":{"k":"v"}}}"""
        assertEquals(PermissionVerdict("c", "a", Decision.ALLOW), PocketJson.decodeFromString<Envelope>(structured).body)
    }

    @Test
    fun permissionAsk_questions_roundtrip_and_are_absent_by_default() {
        // AskUserQuestion: a new daemon attaches the structured questions
        val ask = PermissionAsk(
            convoId = "c1", askId = "a1", tool = "AskUserQuestion", inputPreview = "Which color?",
            questions = listOf(
                AskQuestion("Which color?", header = "Color", options = listOf(AskOption("Red", "r"), AskOption("Blue"))),
                AskQuestion("Which sections?", multiSelect = true),
            ),
        )
        val env = Envelope(id = "q1", ts = 0, body = ask)
        val json = PocketJson.encodeToString(env)
        assertTrue("\"questions\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
        // an ordinary ask omits the field entirely (explicitNulls=false) — old daemons' frames decode as-is
        val plain = PocketJson.encodeToString(Envelope(id = "q2", ts = 0, body = PermissionAsk("c1", "a2", "Bash", "ls")))
        assertFalse("questions" in plain, plain)
        // an OLD-daemon-shaped ask (no questions key) decodes on a new phone with questions == null
        val fromOld = PocketJson.decodeFromString<Envelope>(plain)
        assertEquals(PermissionAsk("c1", "a2", "Bash", "ls"), fromOld.body)
    }

    @Test
    fun permissionAsk_neverRemember_roundtrips_and_oneOff_falls_back_for_old_daemons() {
        // a new daemon flags one-off decisions explicitly
        val flagged = PermissionAsk("c1", "a1", "ExitPlanMode", "plan text", neverRemember = true)
        val json = PocketJson.encodeToString(Envelope(id = "n1", ts = 0, body = flagged))
        assertTrue("\"neverRemember\":true" in json, json)
        val back = PocketJson.decodeFromString<Envelope>(json).body as PermissionAsk
        assertTrue(back.neverRemember)
        assertTrue(back.oneOff)
        // an OLD-daemon-shaped plan ask (no neverRemember key) still reads as one-off via the tool-name fallback
        val old = """{"id":"n2","ts":0,"to":"PEER","body":{"t":"pocket/ask","convoId":"c1","askId":"a2","tool":"ExitPlanMode","inputPreview":"plan"}}"""
        val fromOld = PocketJson.decodeFromString<Envelope>(old).body as PermissionAsk
        assertFalse(fromOld.neverRemember)
        assertTrue(fromOld.oneOff)
        // an ordinary ask is neither flagged nor one-off
        assertFalse(PermissionAsk("c1", "a3", "Bash", "ls").oneOff)
    }

    @Test
    fun askWithdrawn_roundtrips() {
        val env = Envelope(id = "w1", ts = 0, body = AskWithdrawn("c1", "a1"))
        assertEquals(env, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(env)))
    }

    @Test
    fun shareEnded_roundtrips_with_trailing_optional_defaults() {
        // issue #115 follow-up: the guest-facing ending notice. Full form round-trips…
        val env = Envelope(id = "s1", ts = 0, body = ShareEnded(ShareEnded.REASON_EXPIRED, ownerLabel = "Pandas-MacBook"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/share.ended\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        // …the default omits ownerLabel entirely (explicitNulls=false) and carries reason=revoked (encodeDefaults)
        val plain = PocketJson.encodeToString(Envelope(id = "s2", ts = 0, body = ShareEnded()))
        assertTrue("\"reason\":\"revoked\"" in plain, plain)
        assertFalse("ownerLabel" in plain, plain)

        // a MINIMAL frame (a future daemon that omits everything) decodes with both trailing optionals defaulted
        val minimal = """{"id":"s3","ts":0,"to":"PEER","body":{"t":"pocket/share.ended"}}"""
        assertEquals(ShareEnded(ShareEnded.REASON_REVOKED, null), PocketJson.decodeFromString<Envelope>(minimal).body)

        // a NEWER daemon's extra fields are skipped, not fatal — the old-app tolerance this frame relies on
        val future = """{"id":"s4","ts":0,"to":"PEER","body":{"t":"pocket/share.ended","reason":"revoked","ownerLabel":"x","futureField":{"k":1}}}"""
        assertEquals(ShareEnded(ShareEnded.REASON_REVOKED, "x"), PocketJson.decodeFromString<Envelope>(future).body)
    }

    @Test
    fun askWithdrawn_reason_roundtrips_and_old_frames_default_withdrawn() {
        // issue #100: the retire-reason is a trailing optional. new daemon → new phone: TIMED_OUT rides along
        val timed = Envelope(id = "w2", ts = 0, body = AskWithdrawn("c1", "a1", AskWithdrawnReason.TIMED_OUT))
        val json = PocketJson.encodeToString(timed)
        assertTrue("\"reason\":\"timed_out\"" in json, json)
        assertEquals(timed, PocketJson.decodeFromString<Envelope>(json))

        // encodeDefaults puts reason on EVERY withdrawal — the plain (agent-cancel) one carries "withdrawn"
        assertTrue("\"reason\":\"withdrawn\"" in PocketJson.encodeToString(Envelope(id = "w3", ts = 0, body = AskWithdrawn("c1", "a2"))))

        // an OLD daemon's frame (no reason key) decodes to WITHDRAWN — every phone keeps today's plain dismiss
        val old = """{"id":"w4","ts":0,"to":"PEER","body":{"t":"pocket/ask.withdrawn","convoId":"c1","askId":"a3"}}"""
        assertEquals(AskWithdrawn("c1", "a3", AskWithdrawnReason.WITHDRAWN), PocketJson.decodeFromString<Envelope>(old).body)

        // a reason only a NEWER daemon knows degrades to UNKNOWN (phone just dismisses) instead of the
        // runCatching-at-decode dropping the whole frame and stranding the card
        val future = """{"id":"w5","ts":0,"to":"PEER","body":{"t":"pocket/ask.withdrawn","convoId":"c1","askId":"a4","reason":"superseded"}}"""
        assertEquals(AskWithdrawnReason.UNKNOWN, (PocketJson.decodeFromString<Envelope>(future).body as AskWithdrawn).reason)
    }

    @Test
    fun permissionAsk_timeoutSec_roundtrips_and_defaults_null_for_old_daemons() {
        // issue #100: a new daemon stamps its real approval window so the phone counts its local fallback against it
        val ask = PermissionAsk("c1", "a1", "Write", "…", timeoutSec = 600)
        val json = PocketJson.encodeToString(Envelope(id = "ts1", ts = 0, body = ask))
        assertTrue("\"timeoutSec\":600" in json, json)
        assertEquals(ask, PocketJson.decodeFromString<Envelope>(json).body)

        // a plain ask omits it (explicitNulls=false) — byte-identical to a pre-#100 daemon's frame
        assertFalse("timeoutSec" in PocketJson.encodeToString(Envelope(id = "ts2", ts = 0, body = PermissionAsk("c1", "a2", "Bash", "ls"))))
        // an OLD daemon's ask (no timeoutSec key) decodes to null → the phone falls back to its legacy 30s countdown
        val old = """{"id":"ts3","ts":0,"to":"PEER","body":{"t":"pocket/ask","convoId":"c1","askId":"a3","tool":"Bash","inputPreview":"ls"}}"""
        assertEquals(null, (PocketJson.decodeFromString<Envelope>(old).body as PermissionAsk).timeoutSec)
    }

    @Test
    fun pendingApprovals_request_and_snapshot_roundtrip_with_optional_context() {
        val request = Envelope(id = "pa1", ts = 0, body = ListPendingApprovals)
        val requestJson = PocketJson.encodeToString(request)
        assertTrue("\"t\":\"pocket/approvals.list\"" in requestJson, requestJson)
        assertEquals(ListPendingApprovals, PocketJson.decodeFromString<Envelope>(requestJson).body)

        val ask = PermissionAsk("c1", "a1", "FeishuRequest", "run tests", neverRemember = true, timeoutSec = 600)
        val snapshot = Envelope(
            id = "pa2", ts = 0,
            body = PendingApprovals(
                listOf(PendingApproval(ask, expiresAt = 123_456, workdir = "/repo", sessionId = "s1", origin = "feishu-bot")),
            ),
        )
        val snapshotJson = PocketJson.encodeToString(snapshot)
        assertTrue("\"t\":\"pocket/approvals\"" in snapshotJson, snapshotJson)
        assertEquals(snapshot, PocketJson.decodeFromString<Envelope>(snapshotJson))

        // Sources that cannot provide provenance stay useful; a newer daemon's future row keys are skipped.
        val minimal = """{"id":"pa3","ts":0,"to":"PEER","body":{"t":"pocket/approvals","items":[{"ask":{"convoId":"c2","askId":"a2","tool":"Bash","inputPreview":"ls","title":"","danger":false,"neverRemember":false},"future":{"x":1}}]}}"""
        val row = (PocketJson.decodeFromString<Envelope>(minimal).body as PendingApprovals).items.single()
        assertEquals("a2", row.ask.askId)
        assertEquals(null, row.expiresAt)
        assertEquals(null, row.workdir)
        assertEquals(null, row.sessionId)
    }

    @Test
    fun permissionVerdict_answers_roundtrip_and_old_frames_still_decode() {
        val v = PermissionVerdict(
            "c1", "a1", Decision.ALLOW,
            answers = mapOf("Which color?" to "Red", "Which sections?" to "Intro, Conclusion"),
            response = null,
        )
        val env = Envelope(id = "v1", ts = 0, body = v)
        val json = PocketJson.encodeToString(env)
        assertTrue("\"answers\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
        // a frame from an OLD phone (no answers/response fields) decodes with null defaults
        val old = """{"id":"v2","ts":0,"to":"PEER","body":{"t":"pocket/verdict","convoId":"c1","askId":"a1","decision":"allow","remember":false}}"""
        val back = PocketJson.decodeFromString<Envelope>(old)
        assertEquals(PermissionVerdict("c1", "a1", Decision.ALLOW), back.body)
    }

    @Test
    fun usage_hours_and_date_roundtrip_and_old_frames_default() {
        // new daemon → new app: the Today range carries 24 hourly buckets (no date — today is implied)
        // and every day bucket an ISO date
        val u = Usage(
            days = listOf(UsageDay("Mon", 100, date = "2026-07-06"), UsageDay("Tue", 200, date = "2026-07-07")),
            hours = listOf(UsageDay("00:00", 0), UsageDay("14:00", 500)),
            tokensToday = 500,
        )
        val env = Envelope(id = "u1", ts = 0, body = u)
        val json = PocketJson.encodeToString(env)
        assertTrue("\"hours\"" in json, json)
        assertTrue("\"date\":\"2026-07-06\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        // a 7d/30d usage omits hours (explicitNulls=false) — byte-identical to a peer that never sets it
        val ranged = PocketJson.encodeToString(Envelope(id = "u2", ts = 0, body = Usage(days = listOf(UsageDay("Mon", 1, date = "2026-07-06")))))
        assertFalse("hours" in ranged, ranged)

        // an OLD daemon's usage (no hours key, day buckets carry no date) decodes with null defaults
        val old = """{"id":"u3","ts":0,"to":"PEER","body":{"t":"pocket/usage","days":[{"label":"Mon","tokens":100}],
            "models":[],"tokensToday":100,"requestsToday":2}}"""
        val back = PocketJson.decodeFromString<Envelope>(old).body as Usage
        assertEquals(null, back.hours)
        assertEquals(null, back.days.single().date)
        assertEquals(100, back.days.single().tokens)
    }

    @Test
    fun usage_prevWindowTokens_is_a_trailing_optional() {
        // new daemon → new app: the previous equal-width window rides along for the hero delta (issue #128)
        val env = Envelope(id = "u4", ts = 0, body = Usage(days = listOf(UsageDay("Mon", 100, date = "2026-07-06")), prevWindowTokens = 1200))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"prevWindowTokens\":1200" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        // new app ← OLD daemon (no key) → null default, the app just shows no delta
        val old = """{"id":"u5","ts":0,"to":"PEER","body":{"t":"pocket/usage","days":[{"label":"Mon","tokens":100}],"models":[],"tokensToday":100,"requestsToday":2}}"""
        assertEquals(null, (PocketJson.decodeFromString<Envelope>(old).body as Usage).prevWindowTokens)

        // unset (null) is omitted on the wire (explicitNulls=false) — byte-identical to an old daemon's frame
        val unset = PocketJson.encodeToString(Envelope(id = "u6", ts = 0, body = Usage(days = listOf(UsageDay("Mon", 1)))))
        assertFalse("prevWindowTokens" in unset, unset)
    }

    @Test
    fun usage_window_sub_metrics_are_trailing_optionals() {
        // new daemon → new app: the same-window requests / cache-hit / cost ride along (issue #174)
        val env = Envelope(
            id = "u7", ts = 0,
            body = Usage(
                days = listOf(UsageDay("Mon", 100, date = "2026-07-06")),
                requestsWindow = 428, cacheHitPctWindow = 73, costUsdWindow = 4.2,
            ),
        )
        val json = PocketJson.encodeToString(env)
        assertTrue("\"requestsWindow\":428" in json, json)
        assertTrue("\"cacheHitPctWindow\":73" in json, json)
        assertTrue("\"costUsdWindow\":4.2" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        // new app ← OLD daemon (no keys) → null defaults; the app falls back to the today values + "· today"
        val old = """{"id":"u8","ts":0,"to":"PEER","body":{"t":"pocket/usage","days":[{"label":"Mon","tokens":100}],"models":[],"tokensToday":100,"requestsToday":2}}"""
        val back = PocketJson.decodeFromString<Envelope>(old).body as Usage
        assertEquals(null, back.requestsWindow)
        assertEquals(null, back.cacheHitPctWindow)
        assertEquals(null, back.costUsdWindow)

        // costUsdWindow keeps costUsdToday's null-means-unknown semantics: a window with requests but no recorded
        // cost omits ONLY costUsdWindow (subscriptions/Codex), while requests/cache-hit still ride the wire
        val noCost = PocketJson.encodeToString(Envelope(id = "u9", ts = 0, body = Usage(days = listOf(UsageDay("Mon", 1)), requestsWindow = 5, cacheHitPctWindow = 60)))
        assertTrue("\"requestsWindow\":5" in noCost, noCost)
        assertFalse("costUsdWindow" in noCost, noCost)

        // unset (all null) is omitted on the wire (explicitNulls=false) — byte-identical to an old daemon's frame
        val unset = PocketJson.encodeToString(Envelope(id = "u10", ts = 0, body = Usage(days = listOf(UsageDay("Mon", 1)))))
        assertFalse("requestsWindow" in unset, unset)
        assertFalse("cacheHitPctWindow" in unset, unset)
        assertFalse("costUsdWindow" in unset, unset)
    }

    /**
     * issue #323: the raw cache-hit numerator/denominator are TRAILING optionals. The App only draws the
     * "traced back to these tokens" line when it has BOTH, so the compatibility requirement is the usual
     * one — an old daemon's frame, which has no such keys, must decode with both null rather than throw
     * (a throw would drop the whole usage frame and blank a page that used to work).
     */
    @Test
    fun usage_cache_raw_tokens_are_trailing_optionals() {
        // new daemon → new app: the two accumulators ride alongside the percentage they produced
        val env = Envelope(
            id = "u11", ts = 0,
            body = Usage(
                days = listOf(UsageDay("Mon", 100, date = "2026-07-06")),
                requestsWindow = 428, cacheHitPctWindow = 97,
                cacheReadTokensWindow = 4_388_842_059, cacheBaseTokensWindow = 4_389_087_518,
            ),
        )
        val json = PocketJson.encodeToString(env)
        assertTrue("\"cacheReadTokensWindow\":4388842059" in json, json)
        assertTrue("\"cacheBaseTokensWindow\":4389087518" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        // new app ← OLD daemon (no keys at all): everything around them still decodes and both read null,
        // so the card keeps its percentage and simply omits the traceability line
        val old = """{"id":"u12","ts":0,"to":"PEER","body":{"t":"pocket/usage","days":[{"label":"Mon","tokens":100}],
            "models":[],"tokensToday":100,"requestsToday":2,"requestsWindow":2,"cacheHitPctWindow":50}}"""
        val back = PocketJson.decodeFromString<Envelope>(old).body as Usage
        assertEquals(50, back.cacheHitPctWindow, "the neighbouring window fields must survive untouched")
        assertNull(back.cacheReadTokensWindow)
        assertNull(back.cacheBaseTokensWindow)

        // unset (null) is omitted on the wire (explicitNulls=false) — byte-identical to an old daemon's frame,
        // so a daemon with no cache sample sends exactly what a daemon that never knew the field sends
        val unset = PocketJson.encodeToString(Envelope(id = "u13", ts = 0, body = Usage(days = listOf(UsageDay("Mon", 1)))))
        assertFalse("cacheReadTokensWindow" in unset, unset)
        assertFalse("cacheBaseTokensWindow" in unset, unset)
    }

    @Test
    fun sessionGone_roundtrips() {
        val env = Envelope(id = "3", ts = 0, body = SessionGone("c9"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/session.gone\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun stopBackgroundJob_roundtrips() {
        // issue #80: the phone's panel "stop" — a brand-new message type. It round-trips new↔new; an old
        // daemon can't decode the unknown "t" and drops it (see unknown_frame_discriminator_throws), so
        // the stop no-ops there instead of breaking the socket.
        val env = Envelope(id = "j1", ts = 0, body = StopBackgroundJob("c1", "toolu_7"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/job.stop\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun deviceRevoked_roundtrips() {
        val env = Envelope(id = "7", ts = 0, to = Route.RELAY, body = DeviceRevoked("devX"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/device.revoked\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun lanHello_roundtrips() {
        val env = Envelope(id = "4", ts = 0, body = LanHello("devA"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/lan.hello\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun sessionFiles_pair_roundtrips_with_wire_safe_defaults() {
        // request: agent defaults to CLAUDE like OpenSession (an app predating Codex sends none)
        val req = Envelope(id = "f1", ts = 0, body = ListSessionFiles("/w", "sid"))
        val reqJson = PocketJson.encodeToString(req)
        assertTrue("\"t\":\"pocket/files.list\"" in reqJson, reqJson)
        assertTrue("\"agent\":\"claude\"" in reqJson, reqJson) // encodeDefaults
        assertEquals(req, PocketJson.decodeFromString<Envelope>(reqJson))

        val resp = Envelope(id = "f2", ts = 0, body = SessionFiles("/w", "sid", listOf(ChangedFile("/w/a.md", "write", 2))))
        val respJson = PocketJson.encodeToString(resp)
        assertTrue("\"t\":\"pocket/files\"" in respJson, respJson)
        assertEquals(resp, PocketJson.decodeFromString<Envelope>(respJson))
    }

    @Test
    fun fileContent_roundtrips_and_omits_null_payloads() {
        val req = Envelope(id = "f3", ts = 0, body = ReadFile("/w", "sid", "/w/a.md"))
        assertTrue("\"t\":\"pocket/file.read\"" in PocketJson.encodeToString(req))

        val ok = Envelope(id = "f4", ts = 0, body = FileContent("/w", "sid", "/w/a.md", text = "# hi", totalBytes = 4))
        val okJson = PocketJson.encodeToString(ok)
        assertTrue("\"t\":\"pocket/file.content\"" in okJson, okJson)
        assertFalse("base64" in okJson, okJson) // explicitNulls=false — image fields absent on a text reply
        assertEquals(ok, PocketJson.decodeFromString<Envelope>(okJson))

        val err = FileContent("/w", "sid", "/w/x", ok = false, error = "not a file this session changed")
        assertEquals(err, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(Envelope(id = "f5", ts = 0, body = err))).body)
    }

    @Test
    fun readFile_allowChunks_is_a_trailing_optional() {
        // issue #134: a NEW client opts into chunked replies; the flag rides along and round-trips
        val req = Envelope(id = "rc1", ts = 0, body = ReadFile("/w", "sid", "/w/report.xlsx", allowChunks = true))
        val json = PocketJson.encodeToString(req)
        assertTrue("\"allowChunks\":true" in json, json)
        assertEquals(req, PocketJson.decodeFromString<Envelope>(json))
        // an OLD client's frame (no key) decodes with false — the daemon stays single-frame for it
        // (and an OLD daemon skips the unknown key via ignoreUnknownKeys — the generic contract
        // unknown_keys_are_tolerated pins)
        val old = """{"id":"rc2","ts":0,"to":"PEER","body":{"t":"pocket/file.read","workdir":"/w","sessionId":"sid","path":"/w/a.md"}}"""
        val back = PocketJson.decodeFromString<Envelope>(old).body as ReadFile
        assertFalse(back.allowChunks)
        assertEquals(AgentKind.CLAUDE, back.agent)
    }

    @Test
    fun openSession_lastEventSeq_is_a_trailing_optional() {
        // issue #147: a NEW client sends its transcript cursor; the field rides along and round-trips
        val req = Envelope(id = "iq1", ts = 0, body = OpenSession("/w", resumeId = "sid", lastEventSeq = 1234))
        val json = PocketJson.encodeToString(req)
        assertTrue("\"lastEventSeq\":1234" in json, json)
        assertEquals(req, PocketJson.decodeFromString<Envelope>(json))
        // an OLD client's frame (no key) decodes with null — the daemon replays in full, exactly today
        // (and an OLD daemon skips the unknown key via ignoreUnknownKeys — unknown_keys_are_tolerated)
        val old = """{"id":"iq2","ts":0,"to":"PEER","body":{"t":"pocket/session.open","workdir":"/w","resumeId":"sid"}}"""
        val back = PocketJson.decodeFromString<Envelope>(old).body as OpenSession
        assertEquals(null, back.lastEventSeq)
        // explicitNulls=false byte-identity: a cursor-less open encodes WITHOUT the key — on the wire
        // it is indistinguishable from a pre-#147 client's frame
        val noCursor = PocketJson.encodeToString(Envelope(id = "iq3", ts = 0, body = OpenSession("/w", resumeId = "sid")))
        assertFalse("lastEventSeq" in noCursor, noCursor)
    }

    @Test
    fun convoHistory_147_cursor_fields_are_trailing_optionals() {
        // a NEW daemon's delta frame round-trips with all four fields
        val delta = Envelope(
            id = "ih1", ts = 0,
            body = ConvoHistory("c1", listOf(HistoryMessage(ChatRole.ASSISTANT, "tail")), lastSeq = 40, firstSeq = 38, delta = true, hasMore = false),
        )
        val json = PocketJson.encodeToString(delta)
        assertTrue("\"delta\":true" in json, json)
        assertEquals(delta, PocketJson.decodeFromString<Envelope>(json))
        // an OLD daemon's frame (pre-#147 shape) decodes with the wire-safe defaults: no cursor
        // (the client never asks for a delta), not a delta (full-replace semantics), no paging
        val old = """{"id":"ih2","ts":0,"to":"PEER","body":{"t":"pocket/history","convoId":"c1","messages":[{"role":"user","text":"hi"}]}}"""
        val back = PocketJson.decodeFromString<Envelope>(old).body as ConvoHistory
        assertEquals(null, back.lastSeq)
        assertEquals(null, back.firstSeq)
        assertFalse(back.delta)
        assertFalse(back.hasMore)
        // explicitNulls=false: null cursors are OMITTED (the booleans ride via encodeDefaults, ~30B)
        val bare = PocketJson.encodeToString(Envelope(id = "ih3", ts = 0, body = ConvoHistory("c1", emptyList())))
        assertFalse("lastSeq" in bare, bare)
        assertFalse("firstSeq" in bare, bare)
        assertTrue("\"delta\":false" in bare, bare)
    }

    @Test
    fun fetchHistoryPage_and_convoHistoryPage_roundtrip() {
        // issue #147 paging pair: BRAND-NEW message types, so an old peer DROPS them (undecodable
        // discriminator, same contract unknown_frame_discriminator_throws pins) instead of mis-acting
        val req = Envelope(id = "hp1", ts = 0, body = FetchHistoryPage("c1", beforeSeq = 38))
        val reqJson = PocketJson.encodeToString(req)
        assertTrue("\"t\":\"pocket/history.page\"" in reqJson, reqJson)
        assertTrue("\"limit\":100" in reqJson, reqJson) // encodeDefaults: the daemon-side clamp still applies
        assertEquals(req, PocketJson.decodeFromString<Envelope>(reqJson))
        val page = Envelope(
            id = "hp2", ts = 0,
            body = ConvoHistoryPage("c1", listOf(HistoryMessage(ChatRole.USER, "older")), firstSeq = 12, hasMore = true),
        )
        val pageJson = PocketJson.encodeToString(page)
        assertTrue("\"t\":\"pocket/history.older\"" in pageJson, pageJson)
        assertEquals(page, PocketJson.decodeFromString<Envelope>(pageJson))
        // a minimal page (empty tail) decodes with wire-safe defaults
        val minimal = """{"id":"hp3","ts":0,"to":"PEER","body":{"t":"pocket/history.older","convoId":"c1","messages":[]}}"""
        val backPage = PocketJson.decodeFromString<Envelope>(minimal).body as ConvoHistoryPage
        assertEquals(null, backPage.firstSeq)
        assertFalse(backPage.hasMore)
    }

    @Test
    fun fileContentChunk_roundtrips_with_stateless_defaults_and_a_concatenable_chunk_size() {
        // issue #134: the read-direction chunk stream. Full form round-trips…
        val chunk = Envelope(
            id = "cc1", ts = 0,
            body = FileContentChunk("/w", "sid", "/w/report.xlsx", idx = 2, last = true, base64 = "UEsD", mediaType = "application/zip", totalBytes = 2_000_000),
        )
        val json = PocketJson.encodeToString(chunk)
        assertTrue("\"t\":\"pocket/file.content.chunk\"" in json, json)
        assertEquals(chunk, PocketJson.decodeFromString<Envelope>(json))
        // …and a minimal frame decodes with the wire-safe defaults stateless reassembly relies on
        val minimal = """{"id":"cc2","ts":0,"to":"PEER","body":{"t":"pocket/file.content.chunk","workdir":"/w","sessionId":"sid","path":"/w/a.bin","idx":0,"last":false,"base64":"QQ=="}}"""
        val back = PocketJson.decodeFromString<Envelope>(minimal).body as FileContentChunk
        assertEquals(null, back.mediaType)
        assertEquals(0L, back.totalBytes)
        // the concat-without-decode contract: the shared raw chunk size must stay a multiple of 3
        // (base64 of every non-final chunk then carries no padding), and the caps must stay ordered
        assertEquals(0, READ_CHUNK_RAW_BYTES % 3)
        assertTrue(MAX_CHUNKED_READ_BYTES > READ_CHUNK_RAW_BYTES.toLong())
    }

    @Test
    fun exportFile_roundtrips_carries_convoId_and_defaults_agent() {
        // issue #67 v2 / #79: the approval-gated export of a non-changed file. Distinct discriminator from
        // ReadFile so an old daemon DROPS it (can't serve past the changed-set) instead of mis-serving.
        val req = Envelope(id = "x1", ts = 0, body = ExportFile("c1", "/w", "sid", "/w/report.xlsx"))
        val reqJson = PocketJson.encodeToString(req)
        assertTrue("\"t\":\"pocket/file.export\"" in reqJson, reqJson)
        assertTrue("\"convoId\":\"c1\"" in reqJson, reqJson) // routes the approval to the live conversation
        assertTrue("\"agent\":\"claude\"" in reqJson, reqJson) // encodeDefaults, like ReadFile
        assertEquals(req, PocketJson.decodeFromString<Envelope>(reqJson))
        // reply rides the SAME FileContent channel as ReadFile (served, or ok=false on refuse/deny)
        val served = FileContent("/w", "sid", "/w/report.xlsx", base64 = "UEsD", mediaType = "application/zip", totalBytes = 3)
        assertEquals(served, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(Envelope(id = "x2", ts = 0, body = served))).body)
        // a frame WITHOUT the agent key (hand-written, or a client that omits defaults) decodes to CLAUDE
        val noAgent = PocketJson.decodeFromString<Envelope>(
            """{"id":"x3","ts":0,"body":{"t":"pocket/file.export","convoId":"c1","workdir":"/w","sessionId":"sid","path":"/w/report.xlsx"}}""",
        )
        assertEquals(ExportFile("c1", "/w", "sid", "/w/report.xlsx"), noAgent.body)
    }

    @Test
    fun fileDiff_pair_roundtrips_and_stats_stay_optional() {
        val req = Envelope(id = "d1", ts = 0, body = ReadFileDiff("/w", "sid", "/w/a.kt"))
        val reqJson = PocketJson.encodeToString(req)
        assertTrue("\"t\":\"pocket/diff.read\"" in reqJson, reqJson)
        assertTrue("\"agent\":\"claude\"" in reqJson, reqJson) // encodeDefaults, like ListSessionFiles
        assertEquals(req, PocketJson.decodeFromString<Envelope>(reqJson))

        val ok = Envelope(id = "d2", ts = 0, body = FileDiff("/w", "sid", "/w/a.kt", diff = "@@ -1,2 +1,3 @@\n ctx\n+new", adds = 1, dels = 0))
        val okJson = PocketJson.encodeToString(ok)
        assertTrue("\"t\":\"pocket/diff.content\"" in okJson, okJson)
        assertEquals(ok, PocketJson.decodeFromString<Envelope>(okJson))

        val err = FileDiff("/w", "sid", "/w/x", ok = false, error = "not a file this session changed")
        assertEquals(err, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(Envelope(id = "d3", ts = 0, body = err))).body)

        // ChangedFile from an OLD daemon (no adds/dels on the wire) must decode with null stats,
        // and a stats-bearing row must round-trip — the list UI keys "show counts" off null.
        val legacy = PocketJson.decodeFromString<ChangedFile>("""{"path":"/w/a.md","op":"edit","edits":3}""")
        assertEquals(ChangedFile("/w/a.md", "edit", 3, adds = null, dels = null), legacy)
        val statted = ChangedFile("/w/a.md", "edit", 3, adds = 12, dels = 4)
        assertEquals(statted, PocketJson.decodeFromString<ChangedFile>(PocketJson.encodeToString(statted)))
    }

    @Test
    fun models_and_caps_frames_roundtrip_with_pinned_discriminators() {
        val fetch = Envelope(id = "m1", ts = 0, body = FetchModels(agent = AgentKind.OPENCODE, workdir = "/w"))
        val fetchJson = PocketJson.encodeToString(fetch)
        assertTrue("\"t\":\"pocket/models.fetch\"" in fetchJson, fetchJson)
        assertEquals(fetch, PocketJson.decodeFromString<Envelope>(fetchJson))

        val list = Envelope(id = "m2", ts = 0, body = ModelsList(agent = AgentKind.OPENCODE, models = listOf("opencode/a", "zhipuai/b")))
        val listJson = PocketJson.encodeToString(list)
        assertTrue("\"t\":\"pocket/models.list\"" in listJson, listJson)
        assertFalse("error" in listJson, listJson) // explicitNulls=false — null error stays off the wire
        assertEquals(list, PocketJson.decodeFromString<Envelope>(listJson))

        // #167 ②: the gateway's authoritative id list rides in a trailing, defaulted field.
        val gw = Envelope(id = "m2b", ts = 0, body = ModelsList(models = listOf("opus"), gatewayModels = listOf("glm-4.7")))
        val gwJson = PocketJson.encodeToString(gw)
        assertTrue("\"gatewayModels\":[\"glm-4.7\"]" in gwJson, gwJson)
        assertEquals(gw, PocketJson.decodeFromString<Envelope>(gwJson))

        // MIXED VERSIONS, the direction that matters: an OLDER daemon never sends the field at all.
        // Decoding must yield an EMPTY list (→ client keeps using its built-in seed table), not throw.
        val legacy = """{"t":"pocket/models.list","agent":"claude","models":["opus"]}"""
        assertEquals(emptyList(), PocketJson.decodeFromString<ModelsList>(legacy).gatewayModels)

        val caps = Envelope(id = "m3", ts = 0, body = ClientCaps(supportsAgents = listOf(AGENT_WIRE_OPENCODE)))
        val capsJson = PocketJson.encodeToString(caps)
        assertTrue("\"t\":\"pocket/client.caps\"" in capsJson, capsJson)
        assertEquals(caps, PocketJson.decodeFromString<Envelope>(capsJson))

        // bare frames (an old peer omitting everything) decode to the Claude-keeping defaults
        assertEquals(FetchModels(), PocketJson.decodeFromString<FetchModels>("""{}"""))
        assertEquals(AgentKind.CLAUDE, PocketJson.decodeFromString<ModelsList>("""{}""").agent)
    }

    @Test
    fun kimi_agent_kind_and_caps_pin_wire_names() {
        // issue #206: KIMI's @SerialName is the wire contract both ends agree on. A rename would silently
        // desync daemon and app, so pin it.
        val list = ModelsList(agent = AgentKind.KIMI, models = listOf("kimi-k2"))
        val listJson = PocketJson.encodeToString(list)
        assertTrue("\"agent\":\"kimi\"" in listJson, listJson)
        assertEquals(list, PocketJson.decodeFromString<ModelsList>(listJson))

        assertEquals("kimi", AGENT_WIRE_KIMI)
        val caps = ClientCaps(supportsAgents = listOf(AGENT_WIRE_OPENCODE, AGENT_WIRE_KIMI))
        assertEquals(caps, PocketJson.decodeFromString<ClientCaps>(PocketJson.encodeToString(caps)))

        // a KIMI session row round-trips whole (the app declares supportsAgents=[opencode,kimi])
        val row = SessionSummary("s1", "t", "p", 1, "/w", 1, agent = AgentKind.KIMI)
        assertEquals(row, PocketJson.decodeFromString<SessionSummary>(PocketJson.encodeToString(row)))
    }

    @Test
    fun zcode_agent_kind_and_caps_pin_wire_names() {
        val list = ModelsList(agent = AgentKind.ZCODE, models = listOf("zai/glm-5"))
        val listJson = PocketJson.encodeToString(list)
        assertTrue("\"agent\":\"zcode\"" in listJson, listJson)
        assertEquals(list, PocketJson.decodeFromString<ModelsList>(listJson))

        assertEquals("zcode", AGENT_WIRE_ZCODE)
        val caps = ClientCaps(
            supportsAgents = listOf(AGENT_WIRE_OPENCODE, AGENT_WIRE_KIMI, AGENT_WIRE_ZCODE),
        )
        assertEquals(caps, PocketJson.decodeFromString<ClientCaps>(PocketJson.encodeToString(caps)))

        val row = SessionSummary("s1", "t", "p", 1, "/w", 1, agent = AgentKind.ZCODE)
        assertEquals(row, PocketJson.decodeFromString<SessionSummary>(PocketJson.encodeToString(row)))
    }

    @Test
    fun dsh_agent_kind_and_caps_pin_wire_names() {
        // issue #255: DSH is the newest post-baseline agent, appended at the TAIL of AgentKind so no
        // existing constant's ordinal moves. Same contract as kimi/zcode above — the @SerialName IS the
        // cross-build agreement, and DAEMON_SUPPORTED_AGENT_WIRES must advertise it or a newer App would
        // send `agent:"dsh"` to an older daemon that silently coerces the open back to Claude.
        // TAIL INSERTION, pinned rather than merely documented. A new AgentKind must be APPENDED: the
        // enum's ordinals are what an ordinal-based encoder (and any peer that ever compares by index)
        // relies on, so inserting in the middle silently renumbers every later constant. Whoever adds the
        // NEXT agent has to edit this line, which is exactly the moment to be reminded of the rule.
        assertEquals(AgentKind.ANTIGRAVITY, AgentKind.entries.last())
        assertEquals(5, AgentKind.DSH.ordinal)
        assertEquals(AgentKind.entries.size, AGENT_DISPLAY_ORDER.size)
        assertEquals(AgentKind.entries.toSet(), AGENT_DISPLAY_ORDER.toSet())
        assertEquals(
            listOf(AgentKind.CLAUDE, AgentKind.CODEX, AgentKind.ANTIGRAVITY),
            AGENT_DISPLAY_ORDER.take(3),
            "display order puts Antigravity right after Claude and Codex without shifting enum ordinals",
        )
        assertTrue(AGENT_WIRE_ANTIGRAVITY in DAEMON_SUPPORTED_AGENT_WIRES)
        assertEquals("\"antigravity\"", PocketJson.encodeToString(AgentKind.ANTIGRAVITY))

        val list = ModelsList(agent = AgentKind.DSH, models = listOf("deepseek-chat"))
        val listJson = PocketJson.encodeToString(list)
        assertTrue("\"agent\":\"dsh\"" in listJson, listJson)
        assertEquals(list, PocketJson.decodeFromString<ModelsList>(listJson))

        assertEquals("dsh", AGENT_WIRE_DSH)
        assertTrue(AGENT_WIRE_DSH in DAEMON_SUPPORTED_AGENT_WIRES, DAEMON_SUPPORTED_AGENT_WIRES.toString())
        val caps = ClientCaps(
            supportsAgents = listOf(AGENT_WIRE_OPENCODE, AGENT_WIRE_KIMI, AGENT_WIRE_ZCODE, AGENT_WIRE_DSH),
        )
        assertEquals(caps, PocketJson.decodeFromString<ClientCaps>(PocketJson.encodeToString(caps)))

        val row = SessionSummary("s1", "t", "p", 1, "/w", 1, agent = AgentKind.DSH)
        assertEquals(row, PocketJson.decodeFromString<SessionSummary>(PocketJson.encodeToString(row)))
    }

    @Test
    fun unknown_agent_kind_value_degrades_to_default_instead_of_failing_the_frame() {
        // THE wire hazard of adding an AgentKind constant: a peer built before it receives
        // `"agent":"<new>"` inside frames it already understands. coerceInputValues + the per-field
        // defaults must degrade the ROW (agent -> default), never fail the whole Envelope — a failed
        // Envelope is silently dropped by every ingress and the user loses the entire list. This is
        // the regression pin for the NEXT agent addition; for peers shipped before coerceInputValues
        // the daemon additionally capability-gates via ClientCaps (that part can't be unit-tested here).
        val row = PocketJson.decodeFromString<SessionSummary>(
            """{"sessionId":"s1","title":"t","firstPrompt":"p","messageCount":1,"cwd":"/w","lastModified":1,"agent":"some-future-agent"}""",
        )
        assertEquals(null, row.agent) // nullable default — degrades to "assume Claude" rendering

        val active = PocketJson.decodeFromString<ActiveSession>("""{"sessionId":"c1","agent":"some-future-agent"}""")
        assertEquals(AgentKind.CLAUDE, active.agent)

        val sessions = Envelope(
            id = "s", ts = 0,
            body = Sessions("/w", listOf(SessionSummary("s1", "t", "p", 1, "/w", 1, agent = AgentKind.OPENCODE))),
        )
        // the whole-frame path: an envelope carrying a KNOWN agent round-trips unchanged
        assertEquals(sessions, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(sessions)))
    }

    /**
     * The test above pins what a peer built from THIS release forward does. It cannot speak for the
     * peers actually in the field, because it decodes with the current `AgentKind` — which knows
     * `"opencode"`, so nothing is unknown to it and no coercion is exercised.
     *
     * This one replicates a shipped v1.4.0 peer properly: an enum WITHOUT the new constant, decoded by a
     * Json WITHOUT `coerceInputValues` (that flag is new in this release — the builds already installed
     * do not have it). It asserts the decode HARD-FAILS, which is the entire reason `ClientCaps` exists.
     * Note `SessionLive.agent` being nullable does NOT rescue it, and the failure takes the whole
     * Envelope with it — every ingress wraps decode in `runCatching{}.getOrNull()`, so the user's
     * symptom is a silently vanished frame, not an error.
     *
     * If this ever stops throwing, the capability gate has become dead weight and can be retired.
     */
    @Serializable
    private enum class LegacyAgentKind {
        @SerialName("claude") CLAUDE,
        @SerialName("codex") CODEX,
    }

    @Serializable
    private data class LegacySessionLive(val convoId: String, val agent: LegacyAgentKind? = null)

    @Test
    fun a_peer_shipped_before_this_release_hard_fails_on_the_new_agent_value() {
        // v1.4.0's Json: lenient + ignoreUnknownKeys, but NO coerceInputValues
        val legacyJson = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

        assertFailsWith<SerializationException> {
            legacyJson.decodeFromString<LegacySessionLive>("""{"convoId":"c1","agent":"opencode"}""")
        }
        // nullability is not a rescue: the field being `AgentKind?` does not make an unknown value null
        assertFailsWith<SerializationException> {
            legacyJson.decodeFromString<LegacySessionLive>("""{"convoId":"c1","agent":"opencode"}""")
        }
        // and a value it DOES know still decodes — the failure is specific to the new constant, not
        // to the shape, so the gate only has to withhold opencode rows rather than the whole message
        assertEquals(
            LegacySessionLive("c1", LegacyAgentKind.CLAUDE),
            legacyJson.decodeFromString<LegacySessionLive>("""{"convoId":"c1","agent":"claude"}"""),
        )
    }

    @Test
    fun unknown_frame_discriminator_throws() {
        // The invariant the whole forward-compat story rests on: an unknown "t" must THROW (each decode
        // site wraps in runCatching and drops the frame). A default polymorphic deserializer added later
        // would silently break that contract — this test pins it.
        val json = """{"id":"9","ts":0,"to":"PEER","body":{"t":"pocket/from.the.future","x":1}}"""
        assertTrue(runCatching { PocketJson.decodeFromString<Envelope>(json) }.isFailure)
    }

    @Test
    fun daemonInfo_roundtrips_and_omits_null_lanUrl() {
        val with = Envelope(id = "5", ts = 0, body = DaemonInfo("ws://192.168.1.2:8765/v1/ws"))
        val json = PocketJson.encodeToString(with)
        assertTrue("\"t\":\"pocket/daemon.info\"" in json, json)
        assertEquals(with, PocketJson.decodeFromString<Envelope>(json))
        // null lanUrl (listener disabled) is omitted on the wire and decodes back to null
        val without = PocketJson.encodeToString(Envelope(id = "6", ts = 0, body = DaemonInfo(null)))
        assertFalse("lanUrl" in without, without)
        assertEquals(DaemonInfo(null), PocketJson.decodeFromString<Envelope>(without).body)
    }

    @Test
    fun daemonInfo_hostname_is_optional_and_back_compatible() {
        // hostname (issue #62) is a trailing optional field: round-trips when set, omitted when null, and an
        // old daemon's frame that predates it decodes to a null hostname (no throw). The four-direction
        // wire-compat contract for adding a field to a daemon -> phone frame.
        val named = Envelope(id = "7", ts = 0, body = DaemonInfo("ws://192.168.1.2:8765/v1/ws", "Pandas-MacBook-Pro"))
        val json = PocketJson.encodeToString(named)
        assertTrue("\"hostname\":\"Pandas-MacBook-Pro\"" in json, json)
        assertEquals(named, PocketJson.decodeFromString<Envelope>(json))
        // null hostname is omitted on the wire (explicitNulls=false) — byte-identical to the pre-#62 shape
        assertFalse("hostname" in PocketJson.encodeToString(Envelope(id = "8", ts = 0, body = DaemonInfo("ws://x/v1/ws"))))
        // an old daemon's frame (no hostname key) decodes to a null hostname — the accountId-hash name stands
        val legacy = """{"id":"9","ts":0,"to":"PEER","body":{"t":"pocket/daemon.info","lanUrl":"ws://x/v1/ws"}}"""
        assertEquals(DaemonInfo("ws://x/v1/ws", null), PocketJson.decodeFromString<Envelope>(legacy).body)
    }

    @Test
    fun daemonInfo_gatewayBaseUrl_is_optional_and_back_compatible() {
        // gatewayBaseUrl (issue #139) is a trailing optional field with the same four-direction
        // wire-compat contract as hostname: round-trips when set, omitted when null (byte-identical
        // to the pre-#139 shape), and an old daemon's frame decodes to null (no throw).
        val gw = Envelope(id = "g1", ts = 0, body = DaemonInfo("ws://x/v1/ws", "Host", "https://gw.example.com/api"))
        val json = PocketJson.encodeToString(gw)
        assertTrue("\"gatewayBaseUrl\":\"https://gw.example.com/api\"" in json, json)
        assertEquals(gw, PocketJson.decodeFromString<Envelope>(json))
        // null is omitted on the wire — an OLD app sees exactly the frame it always saw
        assertFalse("gatewayBaseUrl" in PocketJson.encodeToString(Envelope(id = "g2", ts = 0, body = DaemonInfo("ws://x/v1/ws", "Host"))))
        // an OLD daemon's frame (no gatewayBaseUrl key) decodes to null — the app shows no gateway hint
        val legacy = """{"id":"g3","ts":0,"to":"PEER","body":{"t":"pocket/daemon.info","lanUrl":"ws://x/v1/ws","hostname":"Host"}}"""
        assertEquals(DaemonInfo("ws://x/v1/ws", "Host", null), PocketJson.decodeFromString<Envelope>(legacy).body)
    }

    @Test
    fun daemonInfo_bridgeControl_is_optional_and_back_compatible() {
        // bridgeControl (issue #91) is a trailing optional capability bit: round-trips when set, and an OLD
        // daemon's frame (no key) decodes to false — so the phone treats "silent about bridges" as "no bridge
        // control plane" and shows "update the daemon" up front instead of waiting for a fetch to time out.
        val on = Envelope(id = "b1", ts = 0, body = DaemonInfo("ws://x/v1/ws", "Host", null, bridgeControl = true))
        val json = PocketJson.encodeToString(on)
        assertTrue("\"bridgeControl\":true" in json, json)
        assertEquals(on, PocketJson.decodeFromString<Envelope>(json))
        // an OLD daemon's frame (no bridgeControl key) decodes to false — the safe deny-by-omission default
        val legacy = """{"id":"b2","ts":0,"to":"PEER","body":{"t":"pocket/daemon.info","lanUrl":"ws://x/v1/ws"}}"""
        assertEquals(false, (PocketJson.decodeFromString<Envelope>(legacy).body as DaemonInfo).bridgeControl)
    }

    @Test
    fun sessionSummary_omits_null_gitBranch() {
        val s = SessionSummary(
            sessionId = "s", title = "t", firstPrompt = "p",
            messageCount = 1, cwd = "/x", lastModified = 0,
        )
        val json = PocketJson.encodeToString(s)
        assertFalse("gitBranch" in json, json)
        assertEquals(s, PocketJson.decodeFromString<SessionSummary>(json))
    }

    @Test
    fun sessionSummary_model_roundtrips_and_defaults_for_old_daemons() {
        val s = SessionSummary(
            sessionId = "s", title = "t", firstPrompt = "p",
            messageCount = 1, cwd = "/x", lastModified = 0, model = "claude-opus-4-8",
        )
        assertEquals(s, PocketJson.decodeFromString<SessionSummary>(PocketJson.encodeToString(s)))
        // an old daemon's summary has no `model` key → decodes to null, not an error
        val old = """{"sessionId":"s","title":"t","firstPrompt":"p","messageCount":1,"cwd":"/x","lastModified":0}"""
        assertEquals(null, PocketJson.decodeFromString<SessionSummary>(old).model)
    }

    @Test
    fun tokenUsage_contextTokens_is_computed_not_serialized() {
        // occupancy = prompt (fresh + cached) + the reply just written; a getter, so it must never
        // appear on the wire (older peers would reject or double-count a baked field)
        val u = TokenUsage(inputTokens = 10, outputTokens = 5, cacheCreationInputTokens = 100, cacheReadInputTokens = 1000)
        assertEquals(1115L, u.contextTokens)
        assertFalse("contextTokens" in PocketJson.encodeToString(u))
    }

    @Test
    fun audioChunk_roundtrips() {
        val env = Envelope(id = "4", ts = 0, body = AudioChunk("c1", "cap-1", 0, last = true, mediaType = "audio/mp4", base64 = "QUFB"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/audio.chunk\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun audioCancel_roundtrips() {
        val env = Envelope(id = "5", ts = 0, body = AudioCancel("c1", "cap-1"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/audio.cancel\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun fileChunk_roundtrips_and_totalBytes_defaults_for_hand_rolled_frames() {
        // issue #90: the chunked file-upload stream. idx 0 carries the full size for early over-cap refusal
        val first = Envelope(
            id = "fc1", ts = 0,
            body = FileChunk("c1", "cap-1", 0, last = false, name = "report.pdf", mediaType = "application/pdf", base64 = "QUFB", totalBytes = 2_400_000),
        )
        val json = PocketJson.encodeToString(first)
        assertTrue("\"t\":\"pocket/file.chunk\"" in json, json)
        assertTrue("\"totalBytes\":2400000" in json, json)
        assertEquals(first, PocketJson.decodeFromString<Envelope>(json))

        // later chunks ride the default 0 (encodeDefaults puts it on the wire; a differently-defaulting
        // peer still reads intent), and a frame WITHOUT the key decodes to 0 = unknown
        val tail = FileChunk("c1", "cap-1", 3, last = true, name = "report.pdf", mediaType = "application/pdf", base64 = "QUJD")
        assertEquals(tail, PocketJson.decodeFromString<FileChunk>(PocketJson.encodeToString(tail)))
        val minimal = """{"convoId":"c1","captureId":"cap-1","idx":1,"last":false,"name":"a.csv","mediaType":"text/csv","base64":"QQ=="}"""
        assertEquals(0L, PocketJson.decodeFromString<FileChunk>(minimal).totalBytes)
    }

    @Test
    fun fileUploadCancel_roundtrips() {
        val env = Envelope(id = "fc2", ts = 0, body = FileUploadCancel("c1", "cap-1"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/file.cancel\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun fileUploaded_success_and_error_variants_roundtrip() {
        // success: the landing path rides along; error is omitted (explicitNulls=false)
        val ok = Envelope(
            id = "fu1", ts = 0,
            body = FileUploaded("c1", "cap-1", path = ".ccpocket/inbox/cap-1/report.pdf", name = "report.pdf", size = 2_400_000),
        )
        val okJson = PocketJson.encodeToString(ok)
        assertTrue("\"t\":\"pocket/file.uploaded\"" in okJson, okJson)
        assertFalse("error" in okJson, okJson)
        assertEquals(ok, PocketJson.decodeFromString<Envelope>(okJson))

        // failure: nothing landed — path/name absent, error present
        val err = FileUploaded("c1", "cap-2", ok = false, error = "file too large — the limit is 200 MB")
        val errJson = PocketJson.encodeToString<FileUploaded>(err)
        assertTrue("\"ok\":false" in errJson, errJson)
        assertFalse("path" in errJson, errJson)
        assertEquals(err, PocketJson.decodeFromString<FileUploaded>(errJson))

        // a minimal frame (only the required keys) reads as a pathless success — pins default semantics
        val minimal = """{"convoId":"c1","captureId":"cap-3"}"""
        val back = PocketJson.decodeFromString<FileUploaded>(minimal)
        assertTrue(back.ok)
        assertEquals(null, back.path)
        assertEquals(0L, back.size)
    }

    @Test
    fun fileChunk_is_undecodable_to_old_peers_by_design() {
        // The #90 downgrade story: an OLD daemon can't decode "pocket/file.chunk" (unknown discriminator
        // throws → runCatching at its decode site drops the frame silently), so a NEW app must arm an
        // upload timeout instead of waiting on a FileUploaded that will never come. Same contract the
        // generic unknown_frame_discriminator_throws pins, restated on this exact frame so a future
        // default-deserializer change can't quietly break the timeout-based degradation.
        val json = PocketJson.encodeToString(Envelope(id = "fc3", ts = 0, body = FileChunk("c", "cap", 0, true, "a.txt", "text/plain", "QQ==")))
        assertTrue("\"t\":\"pocket/file.chunk\"" in json, json)
        // simulate the old peer: a codec whose sealed hierarchy doesn't know the type ≈ unknown "t" here
        val unknownT = json.replace("pocket/file.chunk", "pocket/file.chunk-from-the-future")
        assertTrue(runCatching { PocketJson.decodeFromString<Envelope>(unknownT) }.isFailure)
    }

    @Test
    fun transcript_ok_defaults_and_error_variant() {
        val ok = Envelope(id = "6", ts = 0, body = Transcript("c1", "cap-1", text = "hello world"))
        val okJson = PocketJson.encodeToString(ok)
        assertTrue("\"t\":\"pocket/transcript\"" in okJson, okJson)
        assertFalse("error" in okJson, okJson) // explicitNulls=false
        assertEquals(ok, PocketJson.decodeFromString<Envelope>(okJson))

        val err = Transcript("c1", "cap-2", ok = false, error = "whisper-cli not found")
        val errJson = PocketJson.encodeToString<Transcript>(err)
        assertTrue("\"ok\":false" in errJson, errJson)
        assertEquals(err, PocketJson.decodeFromString<Transcript>(errJson))
    }

    @Test
    fun sessionLive_carries_mode_and_omits_it_when_unknown() {
        val controlled = Envelope(id = "7", ts = 0, body = SessionLive("c1", "/x", "sid", mode = PermissionMode.ACCEPT_EDITS, executing = true))
        val json = PocketJson.encodeToString(controlled)
        assertTrue("\"mode\":\"acceptEdits\"" in json, json)
        assertTrue("\"executing\":true" in json, json)
        assertEquals(controlled, PocketJson.decodeFromString<Envelope>(json))

        val observed = SessionLive("c2", "/y", "sid2", observing = true) // terminal session: mode unknown
        val obsJson = PocketJson.encodeToString<SessionLive>(observed)
        assertFalse("mode" in obsJson, obsJson) // explicitNulls=false
        assertFalse("executing" in obsJson, obsJson) // absent = unknown -> the phone keeps local state
        assertEquals(observed, PocketJson.decodeFromString<SessionLive>(obsJson))

        // a frame from a pre-executing peer still decodes (field defaults to null)
        val legacy = """{"convoId":"c3","workdir":"/z","sessionId":"sid3"}"""
        assertEquals(SessionLive("c3", "/z", "sid3"), PocketJson.decodeFromString<SessionLive>(legacy))
    }

    @Test
    fun runShellCommand_roundtrips_with_default_timeout() {
        val env = Envelope(id = "8", ts = 0, body = RunShellCommand("c1", "git status", "/repo"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/shell.run\"" in json, json)
        assertTrue("\"timeoutMs\":30000" in json, json) // encodeDefaults
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun shellResult_roundtrips_and_omits_null_error() {
        val ok = Envelope(id = "9", ts = 0, body = ShellResult("c1", "node -v", exitCode = 0, stdout = "v22.0.0\n"))
        val json = PocketJson.encodeToString(ok)
        assertTrue("\"t\":\"pocket/shell.result\"" in json, json)
        assertFalse("error" in json, json) // explicitNulls=false
        assertEquals(ok, PocketJson.decodeFromString<Envelope>(json))

        val denied = ShellResult("c1", "rm -rf /", exitCode = -1, denied = true)
        val deniedJson = PocketJson.encodeToString<ShellResult>(denied)
        assertTrue("\"denied\":true" in deniedJson, deniedJson)
        assertEquals(denied, PocketJson.decodeFromString<ShellResult>(deniedJson))
    }

    @Test
    fun pairBegin_roundtrips() {
        val env = Envelope(id = "3", ts = 0, to = Route.RELAY, body = PairBegin("daemon-e2e-pub"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/pair.begin\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun pairBegin_headless_roundtrips_and_old_frames_default_false() {
        // issue #91: the authoritative bridge marker rides PairBegin from the minting daemon
        val bridge = Envelope(id = "pb1", ts = 0, to = Route.RELAY, body = PairBegin("pub", headless = true))
        val json = PocketJson.encodeToString(bridge)
        assertTrue("\"headless\":true" in json, json)
        assertEquals(bridge, PocketJson.decodeFromString<Envelope>(json))
        // an OLD daemon's PairBegin (no headless key) decodes to false — the relay mints a phone ticket
        val old = """{"id":"pb2","ts":0,"to":"RELAY","body":{"t":"pocket/pair.begin","e2ePub":"pub"}}"""
        assertEquals(PairBegin("pub"), PocketJson.decodeFromString<Envelope>(old).body as PairBegin)
    }

    @Test
    fun auth_objects_and_state_roundtrip() {
        // argless requests are data objects — encode as bare {"t": …} and decode back to the singleton
        for ((body, tag) in listOf<Pair<Frame, String>>(
            FetchAuthStatus to "pocket/auth.fetch",
            AuthLoginCancel to "pocket/auth.login.cancel",
            AuthLogout to "pocket/auth.logout",
        )) {
            val json = PocketJson.encodeToString(Envelope(id = "a", ts = 0, body = body))
            assertTrue("\"t\":\"$tag\"" in json, json)
            assertEquals(body, PocketJson.decodeFromString<Envelope>(json).body)
        }

        val login = Envelope(id = "a1", ts = 0, body = AuthLogin())
        val loginJson = PocketJson.encodeToString(login)
        assertTrue("\"console\":false" in loginJson, loginJson) // encodeDefaults
        assertEquals(login, PocketJson.decodeFromString<Envelope>(loginJson))

        val state = Envelope(
            id = "a2", ts = 0,
            body = AuthState(loggedIn = true, email = "a@b.c", orgName = "Org", subscriptionType = "max", authMethod = "claude.ai"),
        )
        val stateJson = PocketJson.encodeToString(state)
        assertTrue("\"t\":\"pocket/auth.state\"" in stateJson, stateJson)
        assertFalse("loginUrl" in stateJson, stateJson) // explicitNulls=false
        assertFalse("error" in stateJson, stateJson)
        assertEquals(state, PocketJson.decodeFromString<Envelope>(stateJson))
    }

    @Test
    fun authLogin_and_closeSession_force_roundtrip_and_old_frames_default_false() {
        // new client → new daemon: the flag rides along
        val forced = Envelope(id = "a3", ts = 0, body = AuthLogin(force = true))
        val forcedJson = PocketJson.encodeToString(forced)
        assertTrue("\"force\":true" in forcedJson, forcedJson)
        assertEquals(forced, PocketJson.decodeFromString<Envelope>(forcedJson))
        // an OLD client's frame (no force key) decodes with force=false — the refusal semantics stand
        val oldLogin = """{"id":"a4","ts":0,"to":"PEER","body":{"t":"pocket/auth.login","console":false}}"""
        assertEquals(AuthLogin(), PocketJson.decodeFromString<Envelope>(oldLogin).body)

        val close = Envelope(id = "a5", ts = 0, body = CloseSession("c1", force = true))
        val closeJson = PocketJson.encodeToString(close)
        assertTrue("\"force\":true" in closeJson, closeJson)
        assertEquals(close, PocketJson.decodeFromString<Envelope>(closeJson))
        // an OLD client's close (no force key) keeps the busy keep-alive shield (force=false)
        val oldClose = """{"id":"a6","ts":0,"to":"PEER","body":{"t":"pocket/session.close","convoId":"c1"}}"""
        assertEquals(CloseSession("c1"), PocketJson.decodeFromString<Envelope>(oldClose).body)
    }

    @Test
    fun authState_blockers_roundtrip_old_frames_default_and_future_reason_degrades() {
        // new daemon → new app: the structured blocker list rides along and round-trips
        val state = Envelope(
            id = "b1", ts = 0,
            body = AuthState(
                loggedIn = true, error = "busy",
                blockers = listOf(
                    AuthBlocker("c1", "s1", cwd = "/w/api-server", reason = AuthBlockReason.EXECUTING),
                    AuthBlocker("c2", cwd = "/w/web", reason = AuthBlockReason.BACKGROUND_JOBS, jobLabels = listOf("npm run dev")),
                ),
            ),
        )
        val json = PocketJson.encodeToString(state)
        assertTrue("\"reason\":\"executing\"" in json, json)
        assertTrue("\"reason\":\"background_jobs\"" in json, json)
        assertEquals(state, PocketJson.decodeFromString<Envelope>(json))

        // an OLD daemon's state (no blockers key) decodes to an empty list — the error string stands alone
        val old = """{"id":"b2","ts":0,"to":"PEER","body":{"t":"pocket/auth.state","loggedIn":true,"error":"busy"}}"""
        assertEquals(emptyList(), (PocketJson.decodeFromString<Envelope>(old).body as AuthState).blockers)

        // an OLD app's skip path over the new array-of-objects field: a same-shaped unknown key must not throw
        val skipped = """{"id":"b3","ts":0,"to":"PEER","body":{"t":"pocket/auth.state","loggedIn":true,
            "futureBlockers":[{"convoId":"c","cwd":"/x","reason":"executing","jobLabels":["a"]}]}}"""
        assertTrue((PocketJson.decodeFromString<Envelope>(skipped).body as AuthState).loggedIn)

        // a reason value only a NEWER daemon knows degrades to UNKNOWN instead of failing the whole frame
        // (which runCatching at the decode sites would silently drop — a login button that goes dead)
        val future = """{"id":"b4","ts":0,"to":"PEER","body":{"t":"pocket/auth.state","loggedIn":true,
            "blockers":[{"convoId":"c","cwd":"/x","reason":"pending_ask"}]}}"""
        val degraded = PocketJson.decodeFromString<Envelope>(future).body as AuthState
        assertEquals(AuthBlockReason.UNKNOWN, degraded.blockers.single().reason)
    }

    @Test
    fun authState_apiKeySource_roundtrips_and_defaults_null_on_old_frames() {
        // new daemon → new app: the API-key source rides along and round-trips (issue #73)
        val keyed = Envelope(
            id = "k1", ts = 0,
            body = AuthState(loggedIn = true, authMethod = "claude.ai", apiKeySource = "ANTHROPIC_API_KEY"),
        )
        val keyedJson = PocketJson.encodeToString(keyed)
        assertTrue("\"apiKeySource\":\"ANTHROPIC_API_KEY\"" in keyedJson, keyedJson)
        assertEquals(keyed, PocketJson.decodeFromString<Envelope>(keyedJson))

        // an OAuth login (null apiKeySource) omits the key — a plain login frame stays byte-identical to the old shape
        val oauthJson = PocketJson.encodeToString(Envelope(id = "k2", ts = 0, body = AuthState(loggedIn = true, authMethod = "claude.ai")))
        assertFalse("apiKeySource" in oauthJson, oauthJson)

        // an OLD daemon's state (no apiKeySource key) decodes to null → the new client falls back to the normal account pane
        val old = """{"id":"k3","ts":0,"to":"PEER","body":{"t":"pocket/auth.state","loggedIn":true,"authMethod":"claude.ai"}}"""
        assertEquals(null, (PocketJson.decodeFromString<Envelope>(old).body as AuthState).apiKeySource)
    }

    @Test
    fun pushPrefs_set_and_state_roundtrip() {
        // query form: enabled stays null and is omitted on the wire (explicitNulls=false)
        val query = Envelope(id = "p1", ts = 0, body = SetPushPrefs())
        val queryJson = PocketJson.encodeToString(query)
        assertTrue("\"t\":\"pocket/push.prefs.set\"" in queryJson, queryJson)
        assertFalse("enabled" in queryJson, queryJson)
        assertEquals(query, PocketJson.decodeFromString<Envelope>(queryJson))

        val set = Envelope(id = "p2", ts = 0, body = SetPushPrefs(enabled = false))
        assertEquals(set, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(set)))

        val state = Envelope(id = "p3", ts = 0, body = PushPrefs(enabled = true))
        val stateJson = PocketJson.encodeToString(state)
        assertTrue("\"t\":\"pocket/push.prefs\"" in stateJson, stateJson)
        assertEquals(state, PocketJson.decodeFromString<Envelope>(stateJson))
    }

    @Test
    fun approvalPrefs_set_and_state_roundtrip() {
        // issue #201, same shape as the push toggle: null field = query, omitted on the wire
        val query = Envelope(id = "ap1", ts = 0, body = SetApprovalPrefs())
        val queryJson = PocketJson.encodeToString(query)
        assertTrue("\"t\":\"pocket/approval.prefs.set\"" in queryJson, queryJson)
        assertFalse("noAutoDeny" in queryJson, queryJson)
        assertEquals(query, PocketJson.decodeFromString<Envelope>(queryJson))

        val set = Envelope(id = "ap2", ts = 0, body = SetApprovalPrefs(noAutoDeny = true))
        assertEquals(set, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(set)))

        val state = Envelope(id = "ap3", ts = 0, body = ApprovalPrefs(noAutoDeny = true))
        val stateJson = PocketJson.encodeToString(state)
        assertTrue("\"t\":\"pocket/approval.prefs\"" in stateJson, stateJson)
        assertEquals(state, PocketJson.decodeFromString<Envelope>(stateJson))
    }

    @Test
    fun approvalPrefs_fullControlExpiry_roundtrips_and_defaults_for_old_peers() {
        // issue #220 trailing optionals. New→new: the chosen duration survives both directions.
        val set = Envelope(id = "fce1", ts = 0, body = SetApprovalPrefs(fullControlExpiryMs = 3_600_000L))
        val setJson = PocketJson.encodeToString(set)
        assertTrue("\"fullControlExpiryMs\":3600000" in setJson, setJson)
        assertEquals(set, PocketJson.decodeFromString<Envelope>(setJson))

        val state = Envelope(id = "fce2", ts = 0, body = ApprovalPrefs(noAutoDeny = false, fullControlExpiryMs = 1_800_000L))
        assertEquals(state, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(state)))

        // OLD client → new daemon: SetApprovalPrefs with no expiry key ⇒ null (leave unchanged).
        val oldSet = PocketJson.decodeFromString<SetApprovalPrefs>("""{"noAutoDeny":true}""")
        assertEquals(null, oldSet.fullControlExpiryMs)

        // OLD daemon → new client: ApprovalPrefs with no expiry key ⇒ 0L (= never expires, the sane default).
        val oldState = PocketJson.decodeFromString<ApprovalPrefs>("""{"noAutoDeny":true}""")
        assertEquals(0L, oldState.fullControlExpiryMs)
    }

    @Test
    fun permissionAsk_noAutoDeny_roundtrips_and_defaults_off_for_old_daemons() {
        // issue #201 trailing optional. New→new: the flag survives.
        val ask = PermissionAsk("c1", "a1", "Bash", "git status", timeoutSec = 86_400, noAutoDeny = true)
        val json = PocketJson.encodeToString(Envelope(id = "n1", ts = 0, body = ask))
        assertTrue("\"noAutoDeny\":true" in json, json)
        assertEquals(ask, (PocketJson.decodeFromString<Envelope>(json).body as PermissionAsk))

        // OLD daemon → new app: no key at all ⇒ false ⇒ byte-for-byte the pre-#201 card (a real countdown).
        val legacy = """{"convoId":"c1","askId":"a1","tool":"Bash","inputPreview":"git status","timeoutSec":600}"""
        val old = PocketJson.decodeFromString<PermissionAsk>(legacy)
        assertFalse(old.noAutoDeny)
        assertEquals(600, old.timeoutSec)
    }

    @Test
    fun old_app_skips_noAutoDeny_and_still_reads_the_window() {
        // new daemon → OLD app: the unknown key is skipped, and because timeoutSec still carries the
        // CURRENT renewal window the old client draws a 24h ring rather than nothing — slow, but honest,
        // and the daemon re-emits the same ask on every renewal so it keeps refreshing in place.
        val newFrame = """{"convoId":"c1","askId":"a1","tool":"Bash","inputPreview":"rm -rf x","timeoutSec":86400,"noAutoDeny":true}"""
        val back = PocketJson.decodeFromString<OldPermissionAsk>(newFrame)
        assertEquals("a1", back.askId)
        assertEquals(86_400, back.timeoutSec)
    }

    @Test
    fun directoryEntry_activeSessions_roundtrip_and_old_daemon_defaults() {
        // new daemon → new app: the per-session list rides along and round-trips
        val entry = DirectoryEntry(
            path = "/p", name = "p", isDir = true, open = true, executing = true,
            activeSessionId = "s1", activeSessionTitle = "fix bug",
            activeSessions = listOf(
                ActiveSession("s1", "fix bug", executing = true, gitBranch = "main", executingAuthoritative = true),
                ActiveSession("s2", "write docs", busy = true, agent = AgentKind.CODEX),
            ),
        )
        val json = PocketJson.encodeToString(entry)
        assertEquals(entry, PocketJson.decodeFromString<DirectoryEntry>(json))
        assertTrue(PocketJson.decodeFromString<DirectoryEntry>(json).activeSessions.first().executingAuthoritative)

        // old daemon → new app: no activeSessions key at all → empty list, legacy single fields intact
        val old = """{"path":"/p","name":"p","isDir":true,"open":true,"activeSessionId":"s1","activeSessionTitle":"fix bug"}"""
        val back = PocketJson.decodeFromString<DirectoryEntry>(old)
        assertEquals(emptyList(), back.activeSessions)
        assertEquals("s1", back.activeSessionId)

        val oldActive = PocketJson.decodeFromString<ActiveSession>("""{"sessionId":"terminal","executing":true}""")
        assertTrue(oldActive.executing)
        assertFalse(oldActive.executingAuthoritative, "old daemons fail closed for completion inference")
    }

    @Test
    fun promptAck_and_promptId_roundtrip_and_old_peers_default() {
        // issue #66: new app ↔ new daemon
        val env = Envelope(id = "9", ts = 0, body = SendPrompt("c1", "hi", promptId = "ab12"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"promptId\":\"ab12\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        val ack = Envelope(id = "10", ts = 0, body = PromptAck("c1", "ab12"))
        assertEquals(ack, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(ack)))

        // old app → new daemon: no promptId key → null (no ack expected)
        val legacySend = """{"convoId":"c1","text":"hi"}"""
        assertEquals(SendPrompt("c1", "hi"), PocketJson.decodeFromString<SendPrompt>(legacySend))
        // new app (no promptId minted) → frame omits the key entirely (explicitNulls=false)
        assertFalse("promptId" in PocketJson.encodeToString<SendPrompt>(SendPrompt("c1", "hi")))
    }

    @Test
    fun turnDone_error_and_sessionLive_degraded_roundtrip_and_old_frames_default() {
        // issue #65: a failed turn carries its error; a healthy one omits the key
        val failed = TurnDone("c1", finalText = "No response requested.", error = "API request failed")
        val fj = PocketJson.encodeToString<TurnDone>(failed)
        assertTrue("\"error\":\"API request failed\"" in fj, fj)
        assertEquals(failed, PocketJson.decodeFromString<TurnDone>(fj))
        assertFalse("error" in PocketJson.encodeToString<TurnDone>(TurnDone("c1", "ok")))

        // old daemon → new app: no error/degraded keys → null/false, nothing renders differently
        assertEquals(TurnDone("c1", "ok"), PocketJson.decodeFromString<TurnDone>("""{"convoId":"c1","finalText":"ok"}"""))
        val legacyLive = """{"convoId":"c3","workdir":"/z","sessionId":"sid3"}"""
        assertFalse(PocketJson.decodeFromString<SessionLive>(legacyLive).degraded)

        val degraded = SessionLive("c1", "/x", "sid", degraded = true)
        val dj = PocketJson.encodeToString<SessionLive>(degraded)
        assertTrue("\"degraded\":true" in dj, dj)
        assertEquals(degraded, PocketJson.decodeFromString<SessionLive>(dj))
        // encodeDefaults=true puts "degraded":false on EVERY healthy announce — old apps must (and do,
        // via ignoreUnknownKeys) skip it; pin that on-wire shape here
        assertTrue("\"degraded\":false" in PocketJson.encodeToString<SessionLive>(SessionLive("c1", "/x", "sid")))

        // history: a synthetic placeholder carries error=true; old records default to false
        val hist = HistoryMessage(ChatRole.ASSISTANT, "No response requested.", error = true)
        assertEquals(hist, PocketJson.decodeFromString<HistoryMessage>(PocketJson.encodeToString(hist)))
        val legacyHist = """{"role":"assistant","text":"hi"}"""
        assertFalse(PocketJson.decodeFromString<HistoryMessage>(legacyHist).error)
    }

    @Test
    fun pathEntries_pair_roundtrips() {
        // composer @-file completion (issue #75): request + a populated reply survive the wire
        val req = Envelope(id = "pe1", ts = 0, body = ListPathEntries("/w", subPath = "src/app"))
        val reqJson = PocketJson.encodeToString(req)
        assertTrue("\"t\":\"pocket/path.list\"" in reqJson, reqJson)
        assertTrue("\"limit\":500" in reqJson, reqJson) // encodeDefaults — a differently-defaulting peer reads intent
        assertEquals(req, PocketJson.decodeFromString<Envelope>(reqJson))

        val resp = Envelope(
            id = "pe2", ts = 0,
            body = PathEntries("/w", "src/app", entries = listOf(PathEntry("main", true), PathEntry("Main.kt", false)), truncated = true),
        )
        val respJson = PocketJson.encodeToString(resp)
        assertTrue("\"t\":\"pocket/path.entries\"" in respJson, respJson)
        assertEquals(resp, PocketJson.decodeFromString<Envelope>(respJson))
    }

    @Test
    fun pathEntries_minimal_frame_decodes_with_default_semantics() {
        // a minimal frame (only t/workdir/subPath) must read as a SUCCESSFUL EMPTY listing — pins the
        // default semantics a hand-rolled or field-dropping peer relies on
        val minimal = """{"id":"pe3","ts":0,"to":"PEER","body":{"t":"pocket/path.entries","workdir":"/w","subPath":""}}"""
        val back = PocketJson.decodeFromString<Envelope>(minimal).body as PathEntries
        assertEquals(emptyList(), back.entries)
        assertTrue(back.ok)
        assertFalse(back.truncated)
        assertEquals(null, back.error)
    }

    @Test
    fun pathEntries_success_frame_omits_null_error() {
        // explicitNulls=false: a successful reply never carries an "error" key on the wire
        val ok = Envelope(id = "pe4", ts = 0, body = PathEntries("/w", "", entries = listOf(PathEntry("src", true))))
        val json = PocketJson.encodeToString(ok)
        assertFalse("\"error\"" in json, json)
        assertEquals(ok, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun subagent_tool_fields_roundtrip_and_old_frames_default() {
        // issue #77: the sub-agent extras are OPTIONAL on ToolEvent/HistoryMessage — a new daemon and
        // an old app (or the reverse) keep talking
        val start = ToolEvent("c1", 1, ToolPhase.START, "Agent", "general-purpose: add", toolUseId = "t1", parentToolUseId = null)
        assertEquals(start, PocketJson.decodeFromString<ToolEvent>(PocketJson.encodeToString(start)))
        val child = ToolEvent("c1", 2, ToolPhase.START, "Bash", "expr 2 + 3", toolUseId = "t2", parentToolUseId = "t1")
        assertEquals(child, PocketJson.decodeFromString<ToolEvent>(PocketJson.encodeToString(child)))
        val result = ToolEvent("c1", 3, ToolPhase.RESULT, "Agent", ok = true, toolUseId = "t1", output = "5")
        val rj = PocketJson.encodeToString(result)
        assertTrue("\"output\":\"5\"" in rj, rj)
        assertEquals(result, PocketJson.decodeFromString<ToolEvent>(rj))

        // a plain (non-subagent) tool frame stays byte-identical to the pre-#77 wire: the new keys
        // are null and explicitNulls=false omits them
        val plainJson = PocketJson.encodeToString(ToolEvent("c1", 4, ToolPhase.START, "Bash", "ls"))
        assertFalse("toolUseId" in plainJson, plainJson)
        assertFalse("parentToolUseId" in plainJson, plainJson)
        assertFalse("output" in plainJson, plainJson)

        // old daemon → new app: no ids/output → nulls, the flat card of today
        val legacyTool = """{"convoId":"c1","seq":4,"phase":"start","tool":"Bash","inputPreview":"ls"}"""
        val decoded = PocketJson.decodeFromString<ToolEvent>(legacyTool)
        assertEquals(null, decoded.toolUseId)
        assertEquals(null, decoded.parentToolUseId)
        assertEquals(null, decoded.output)

        // history: a completed sub-agent card keeps ok/output; old records default to null
        val card = HistoryMessage(ChatRole.TOOL, "general-purpose: add", tool = "Agent", ok = true, output = "5")
        assertEquals(card, PocketJson.decodeFromString<HistoryMessage>(PocketJson.encodeToString(card)))
        val legacyCard = PocketJson.decodeFromString<HistoryMessage>("""{"role":"tool","text":"x","tool":"Task"}""")
        assertEquals(null, legacyCard.ok)
        assertEquals(null, legacyCard.output)

        // the shared alias predicate both sides key card rendering/tracking on
        assertTrue(isSubagentTool("Task"))
        assertTrue(isSubagentTool("Agent"))
        assertFalse(isSubagentTool("Bash"))
    }

    @Test
    fun history_question_answers_roundtrip_and_old_frames_default() {
        // issue #110: `answers` is OPTIONAL on HistoryMessage — a new daemon and an old app (or the
        // reverse) keep talking; only an AskUserQuestion row a replay resolved ever carries it
        val answered = HistoryMessage(
            ChatRole.TOOL, "Which color do you prefer?", tool = "AskUserQuestion",
            answers = listOf(QuestionAnswer("Which color do you prefer?", "Red"), QuestionAnswer("", "surprise me")),
        )
        val aj = PocketJson.encodeToString(answered)
        assertTrue("\"answers\"" in aj, aj)
        assertEquals(answered, PocketJson.decodeFromString<HistoryMessage>(aj))

        // old daemon → new app: no answers key → null, the plain tool card of today
        val legacy = PocketJson.decodeFromString<HistoryMessage>("""{"role":"tool","text":"{\"questions\":[…]}","tool":"AskUserQuestion"}""")
        assertEquals(null, legacy.answers)

        // any plain TOOL row stays byte-identical to the pre-#110 wire: answers is null and
        // explicitNulls=false omits the key
        val plainJson = PocketJson.encodeToString(HistoryMessage(ChatRole.TOOL, "ls", tool = "Bash"))
        assertFalse("answers" in plainJson, plainJson)
    }

    @Test
    fun workflowUpdate_roundtrips_and_null_previews_are_omitted() {
        val env = Envelope(
            id = "w1", ts = 0,
            body = WorkflowUpdate(
                convoId = "c1",
                run = WorkflowRun(
                    runId = "wf_8f3a21c0-abc",
                    name = "release-pipeline",
                    status = WorkflowRunStatus.RUNNING,
                    toolUseId = "toolu_1",
                    phases = listOf(WorkflowPhaseInfo(1, "resolve"), WorkflowPhaseInfo(2, "analyze")),
                    agents = listOf(
                        WorkflowAgentSnap(1, "scan module-auth", WorkflowAgentState.RUNNING, phaseIndex = 2, startedAt = 5, lastToolName = "Grep"),
                        WorkflowAgentSnap(2, "scan module-core", WorkflowAgentState.DONE, phaseIndex = 2, durationMs = 72_000, resultPreview = "no issues"),
                        WorkflowAgentSnap(3, "test auth.expiry", WorkflowAgentState.FAILED, phaseIndex = 2, error = "AssertionError: expected refresh"),
                        WorkflowAgentSnap(4, "package dist", WorkflowAgentState.QUEUED, phaseIndex = 2, queuedAt = 9),
                    ),
                    startedAt = 1,
                ),
            ),
        )
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/workflow\"" in json, json)
        assertTrue("\"status\":\"running\"" in json, json)
        assertTrue("\"state\":\"queued\"" in json, json)
        assertTrue("\"state\":\"failed\"" in json, json)
        assertFalse("finalResult" in json, json)  // explicitNulls=false — terminal-only fields stay off the live frame
        assertFalse("\"durationMs\":null" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun workflow_future_enum_values_degrade_to_unknown_not_a_dropped_frame() {
        // a state/status only a NEWER daemon knows must not fail the decode — runCatching at the
        // client's decode site would silently drop the frame and the card would freeze mid-run
        val future = """{"id":"w2","ts":0,"to":"PEER","body":{"t":"pocket/workflow","convoId":"c1","run":{
            "runId":"wf_1","name":"n","status":"paused","agents":[
            {"index":1,"label":"a","state":"skipped"}]}}}"""
        val run = (PocketJson.decodeFromString<Envelope>(future).body as WorkflowUpdate).run
        assertEquals(WorkflowRunStatus.UNKNOWN, run.status)
        assertEquals(WorkflowAgentState.UNKNOWN, run.agents.single().state)
    }

    @Test
    fun workflowAgentDetail_request_response_roundtrip_and_old_frames_default() {
        val req = Envelope(id = "w3", ts = 0, body = GetWorkflowAgentDetail("c1", "wf_1", 7, agentId = "a1"))
        val reqJson = PocketJson.encodeToString(req)
        assertTrue("\"t\":\"pocket/workflow.agent.fetch\"" in reqJson, reqJson)
        assertEquals(req, PocketJson.decodeFromString<Envelope>(reqJson))

        val resp = Envelope(id = "w4", ts = 0, body = WorkflowAgentDetail("c1", "wf_1", 7, prompt = "Investigate…", result = "patched"))
        assertEquals(resp, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(resp)))

        // a daemon that predates optional agentId still decodes our request minus the hint
        val oldReq = """{"id":"w5","ts":0,"to":"PEER","body":{"t":"pocket/workflow.agent.fetch","convoId":"c1","runId":"wf_1","agentIndex":7}}"""
        assertEquals(null, (PocketJson.decodeFromString<Envelope>(oldReq).body as GetWorkflowAgentDetail).agentId)
    }

    @Test
    fun historyMessage_workflowRunId_trails_and_workflow_tool_predicate() {
        // new daemon → new app: the Workflow tool row carries its run id for card binding
        val row = HistoryMessage(ChatRole.TOOL, "probe", tool = "Workflow", ok = true, workflowRunId = "wf_1")
        assertEquals(row, PocketJson.decodeFromString<HistoryMessage>(PocketJson.encodeToString(row)))

        // old daemon's row (no key) → null; the card renders as a plain tool row
        val legacy = PocketJson.decodeFromString<HistoryMessage>("""{"role":"tool","text":"x","tool":"Workflow"}""")
        assertEquals(null, legacy.workflowRunId)

        // old client skips the unknown key without throwing
        val skipped = PocketJson.decodeFromString<HistoryMessage>(
            """{"role":"tool","text":"x","tool":"Workflow","workflowRunId":"wf_9","futureKey":1}""",
        )
        assertEquals("wf_9", skipped.workflowRunId)

        assertTrue(isWorkflowTool("Workflow"))
        assertFalse(isWorkflowTool("Task"))
        assertFalse(isWorkflowTool("Agent"))
    }

    @Test
    fun historyMessage_prompt_images_trail_and_old_peers_stay_compatible() {
        // issue #254. new daemon → new app: a replayed USER turn carries its attachments plus the
        // "some were shed by the frame budget" flag, both surviving a full round trip
        val row = HistoryMessage(
            ChatRole.USER, "what is wrong here?",
            images = listOf(ImageData("image/png", "AAA"), ImageData("image/jpeg", "BBB")),
            imagesTruncated = true,
        )
        assertEquals(row, PocketJson.decodeFromString<HistoryMessage>(PocketJson.encodeToString(row)))

        // old daemon → new app: neither key is on the wire, so the app sees today's text-only replay.
        // (encodeDefaults means OUR encoder always writes images:[] — this pins the DECODE direction,
        // which is the one an old peer exercises.)
        val legacy = PocketJson.decodeFromString<HistoryMessage>("""{"role":"user","text":"hi"}""")
        assertTrue(legacy.images.isEmpty())
        assertFalse(legacy.imagesTruncated)

        // new daemon → old app: an unknown key is skipped without throwing — including a structured
        // ARRAY-OF-OBJECTS shape, the form a future attachment field would most likely take, since
        // that is what a naive skipper is most likely to choke on
        val skipped = PocketJson.decodeFromString<HistoryMessage>(
            """{"role":"user","text":"hi","images":[{"mediaType":"image/png","base64":"AAA"}],""" +
                """"imagesTruncated":true,"futureAttachments":[{"k":1},{"k":2}]}""",
        )
        assertEquals(listOf(ImageData("image/png", "AAA")), skipped.images)
        assertTrue(skipped.imagesTruncated)
    }

    // ── API presets (issue #113) ─────────────────────────────────────────

    @Test
    fun presets_requests_roundtrip_and_token_is_write_only_plus_redacted() {
        // create: the plaintext token rides client → daemon as a plain JSON string (E2E protects transport)
        val save = Envelope(
            id = "s1", ts = 0,
            body = SavePreset(
                name = "Work proxy", baseUrl = "https://api.example-proxy.com/v1",
                tokenVar = PresetEnv.API_KEY, token = Secret("sk-live-9f2a4c8e3f9a"),
                model = "gpt-4o", smallFastModel = "gpt-4o-mini",
            ),
        )
        val saveJson = PocketJson.encodeToString(save)
        assertTrue("\"t\":\"pocket/presets.save\"" in saveJson, saveJson)
        assertTrue("\"token\":\"sk-live-9f2a4c8e3f9a\"" in saveJson, saveJson) // inline value class = bare string
        assertFalse("\"id\":\"" in saveJson.substringAfter("body"), saveJson)  // null id (create) omitted
        assertEquals(save, PocketJson.decodeFromString<Envelope>(saveJson))

        // …but the frame's toString (accidental logging) redacts the secret
        val printed = save.toString()
        assertFalse("sk-live-9f2a4c8e3f9a" in printed, printed)
        assertTrue("«redacted»" in printed, printed)

        // edit keeping the stored token: null token omitted on the wire ("leave blank to keep")
        val keep = PocketJson.encodeToString(Envelope(id = "s2", ts = 0, body = SavePreset(id = "p1", name = "n", baseUrl = "https://x")))
        assertFalse("\"token\":" in keep, keep)

        // activate / deactivate / delete round-trip; activate-null omits id
        val act = Envelope(id = "a1", ts = 0, body = ActivatePreset(id = "p1", force = true))
        assertEquals(act, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(act)))
        val deact = PocketJson.encodeToString(Envelope(id = "a2", ts = 0, body = ActivatePreset()))
        assertTrue("\"t\":\"pocket/presets.activate\"" in deact, deact)
        assertFalse("\"id\":" in deact.substringAfter("body"), deact)
        val del = Envelope(id = "d1", ts = 0, body = DeletePreset("p1"))
        assertEquals(del, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(del)))
    }

    @Test
    fun presetsState_masks_only_and_decodes_tolerantly() {
        val state = Envelope(
            id = "ps1", ts = 0,
            body = PresetsState(
                presets = listOf(
                    PresetSummary("p1", "Work proxy", "https://api.example-proxy.com/v1", PresetEnv.AUTH_TOKEN, "sk-…••••3f9a", model = "gpt-4o"),
                    PresetSummary("p2", "Personal key", "https://api.anthropic.com", PresetEnv.API_KEY, "sk-…••••a71c"),
                ),
                activeId = "p1",
            ),
        )
        val json = PocketJson.encodeToString(state)
        assertTrue("\"t\":\"pocket/presets.state\"" in json, json)
        assertTrue("sk-…••••3f9a" in json, json) // the mask IS the only token-shaped thing on this wire
        assertEquals(state, PocketJson.decodeFromString<Envelope>(json))

        // refusal carries blockers in the same shape as AuthState (shared client card)
        val blocked = PresetsState(
            presets = emptyList(), activeId = null,
            error = "Sessions on this computer are still working",
            blockers = listOf(AuthBlocker(convoId = "c1", cwd = "/w/acme-web", reason = AuthBlockReason.EXECUTING)),
        )
        val bj = PocketJson.encodeToString(Envelope(id = "ps2", ts = 0, body = blocked))
        assertEquals(blocked, PocketJson.decodeFromString<Envelope>(bj).body as PresetsState)

        // a NEWER daemon's summary (extra key + unknown tokenVar) still decodes: ignoreUnknownKeys +
        // tokenVar-as-string keep a future var name from failing the whole pane
        val future = """{"id":"f1","ts":0,"to":"PEER","body":{"t":"pocket/presets.state","presets":[
            {"id":"p9","name":"n","baseUrl":"https://x","tokenVar":"ANTHROPIC_FANCY_TOKEN","tokenMask":"••••","shiny":true}],"activeId":"p9"}}"""
        val dec = PocketJson.decodeFromString<Envelope>(future).body as PresetsState
        assertEquals("ANTHROPIC_FANCY_TOKEN", dec.presets.single().tokenVar)

        // a minimal old-shape state (empty object) decodes to safe defaults — tail-append compatibility
        val minimal = PocketJson.decodeFromString<Envelope>("""{"id":"f2","ts":0,"to":"PEER","body":{"t":"pocket/presets.state"}}""").body as PresetsState
        assertEquals(emptyList(), minimal.presets)
        assertEquals(null, minimal.activeId)
        assertEquals(null, minimal.fieldError)
    }

    @Test
    fun bridge_origin_fields_roundtrip_and_old_frames_default_null() {
        // issue #91: SessionLive.origin — a bridge-opened conversation names its trigger source
        val bridged = SessionLive("c1", "/x", "sid", origin = "feishu-bot")
        val bj = PocketJson.encodeToString<SessionLive>(bridged)
        assertTrue("\"origin\":\"feishu-bot\"" in bj, bj)
        assertEquals(bridged, PocketJson.decodeFromString<SessionLive>(bj))
        // an interactive session's frame stays byte-identical to the pre-#91 wire (explicitNulls=false)
        assertFalse("origin" in PocketJson.encodeToString<SessionLive>(SessionLive("c1", "/x", "sid")))
        // an OLD daemon's frame (no origin key) decodes to null — no label rendered
        val legacy = """{"convoId":"c3","workdir":"/z","sessionId":"sid3"}"""
        assertEquals(null, PocketJson.decodeFromString<SessionLive>(legacy).origin)

        // ActiveSession.origin — the project list's live row label, same four-direction contract
        val row = ActiveSession("s1", "review MR", executing = true, origin = "feishu-bot")
        assertEquals(row, PocketJson.decodeFromString<ActiveSession>(PocketJson.encodeToString(row)))
        assertFalse("origin" in PocketJson.encodeToString(ActiveSession("s1")))
        assertEquals(null, PocketJson.decodeFromString<ActiveSession>("""{"sessionId":"s1"}""").origin)
    }

    @Test
    fun pairRedeem_headless_roundtrips_and_old_shapes_default_false() {
        // issue #91: the REST redeem body — a bridge declares itself headless
        val headless = PairRedeem("tkt", "pub", headless = true)
        val hj = PocketJson.encodeToString(headless)
        assertTrue("\"headless\":true" in hj, hj)
        assertEquals(headless, PocketJson.decodeFromString<PairRedeem>(hj))
        // an OLD app's redeem (no headless key) decodes as an interactive device on a NEW relay
        assertEquals(PairRedeem("tkt", "pub"), PocketJson.decodeFromString<PairRedeem>("""{"ticket":"tkt","devicePubKey":"pub"}"""))
        // an OLD relay skips the unknown key the usual ignoreUnknownKeys way — pin the skip shape
        // (kotlin has no "old decoder" here; the unknown-key tolerance test above covers the mechanism)
        assertTrue("\"headless\":false" in PocketJson.encodeToString(PairRedeem("tkt", "pub")), "encodeDefaults keeps the flag explicit")

        // DaemonHello.protoV: a NEW daemon announces PROTO_V_HEADLESS; an old relay ignores the value
        val hello = DaemonHello("acct", "edpub", protoV = PROTO_V_HEADLESS)
        val hjson = PocketJson.encodeToString(Envelope(id = "h1", ts = 0, to = Route.RELAY, body = hello))
        assertTrue("\"protoV\":2" in hjson, hjson)
        assertEquals(hello, PocketJson.decodeFromString<Envelope>(hjson).body)
        // an OLD daemon's hello (no protoV key) decodes as 1 — the relay must treat it as pre-headless
        val oldHello = """{"id":"h2","ts":0,"to":"RELAY","body":{"t":"pocket/daemon.hello","accountId":"a","ed25519Pub":"p"}}"""
        assertEquals(1, (PocketJson.decodeFromString<Envelope>(oldHello).body as DaemonHello).protoV)
    }

    @Test
    fun notifyPush_urgent_roundtrips_and_old_frames_default_false() {
        // issue #91: a bridge-approval push rides the urgent flag so the relay delivers it even with a
        // phone attached elsewhere
        val urgent = Envelope(id = "n1", ts = 0, to = Route.RELAY, body = NotifyPush("Approval needed", "Run command waiting", workdir = "/w", sessionId = "s", urgent = true))
        val json = PocketJson.encodeToString(urgent)
        assertTrue("\"urgent\":true" in json, json)
        assertEquals(urgent, PocketJson.decodeFromString<Envelope>(json))
        // an OLD daemon's push (no urgent key) decodes to false — the ordinary deviceCount==0 gate applies
        val old = """{"id":"n2","ts":0,"to":"RELAY","body":{"t":"pocket/push.notify","title":"t","body":"b"}}"""
        val decodedOld = PocketJson.decodeFromString<Envelope>(old).body as NotifyPush
        assertEquals(NotifyPush("t", "b"), decodedOld)
        assertNull(decodedOld.kind)

        val approval = NotifyPush("Approval needed", "Open CC Pocket to review.", urgent = true, kind = "approval")
        val approvalJson = PocketJson.encodeToString(Envelope(id = "n2a", ts = 0, to = Route.RELAY, body = approval))
        assertTrue("\"kind\":\"approval\"" in approvalJson, approvalJson)
        assertEquals(approval, PocketJson.decodeFromString<Envelope>(approvalJson).body)

        // Ordinary notifications retain the old byte shape: a nullable default must not appear on the wire.
        val ordinaryJson = PocketJson.encodeToString(Envelope(id = "n2b", ts = 0, to = Route.RELAY, body = NotifyPush("t", "b")))
        assertFalse("\"kind\"" in ordinaryJson, ordinaryJson)
    }

    @Test
    fun notifyPush_targeted_offer_roundtrips_and_old_frames_read_null() {
        // §3.4: the offer nudge is addressed to ONE device and routes by handoff id alone — no workdir, no
        // sessionId (both are cleartext to the relay and would leak the initiator's project path)
        val offer = NotifyPush(
            title = "cc-pocket",
            body = "You have a new handoff offer. Open the app to see the details.",
            deviceId = "dev-recipient",
            handoffId = "h-42",
        )
        val json = PocketJson.encodeToString(Envelope(id = "n3", ts = 0, to = Route.RELAY, body = offer))
        assertTrue("\"deviceId\":\"dev-recipient\"" in json, json)
        assertTrue("\"handoffId\":\"h-42\"" in json, json)
        assertEquals(offer, PocketJson.decodeFromString<Envelope>(json).body as NotifyPush)

        // an ORDINARY turn-complete push must stay BYTE-IDENTICAL for an old relay: explicitNulls=false, so
        // neither new key may appear at all when unset (a relay parses this frame — an extra key is not free)
        val plain = PocketJson.encodeToString(
            Envelope(id = "n3b", ts = 0, to = Route.RELAY, body = NotifyPush("t", "b", workdir = "/w", sessionId = "s")),
        )
        assertFalse("deviceId" in plain, plain)
        assertFalse("handoffId" in plain, plain)

        // an OLD daemon's push carries neither key: both read null, i.e. the ordinary ACCOUNT fan-out with
        // session routing — exactly the pre-§3.4 behaviour
        val old = """{"id":"n4","ts":0,"to":"RELAY","body":{"t":"pocket/push.notify","title":"t","body":"b","workdir":"/w","sessionId":"s","urgent":false}}"""
        val decoded = PocketJson.decodeFromString<Envelope>(old).body as NotifyPush
        assertNull(decoded.deviceId)
        assertNull(decoded.handoffId)

        // …and an OLD RELAY's tolerance is the mirror image: unknown keys are skipped, so a targeted push
        // degrades to an account fan-out rather than failing the decode (which is exactly why the daemon
        // gates on Attached.relayProtoV instead of relying on this)
        val fromFuture = """{"id":"n5","ts":0,"to":"RELAY","body":{"t":"pocket/push.notify","title":"t","body":"b","deviceId":"d","handoffId":"h","somethingNewer":{"x":1}}}"""
        val tolerant = PocketJson.decodeFromString<Envelope>(fromFuture).body as NotifyPush
        assertEquals("d", tolerant.deviceId)
        assertEquals("h", tolerant.handoffId)
    }

    @Test
    fun attached_relayProtoV_roundtrips_and_old_relays_read_zero() {
        // §3.4: the relay's own capability level — the mirror of DaemonHello.protoV
        val attached = Attached(Role.DAEMON, "acct", relayProtoV = PROTO_V_TARGETED_PUSH)
        val json = PocketJson.encodeToString(Envelope(id = "a1", ts = 0, to = Route.RELAY, body = attached))
        assertTrue("\"relayProtoV\":3" in json, json)
        assertEquals(attached, PocketJson.decodeFromString<Envelope>(json).body as Attached)

        // an OLD relay's Attached has no such key → 0, so every capability gated on it FAILS CLOSED. This is
        // the whole safety property: below PROTO_V_TARGETED_PUSH the daemon sends no targeted push at all,
        // because an old relay would ignore NotifyPush.deviceId and ring the OWNER's phone instead.
        val old = """{"id":"a2","ts":0,"to":"RELAY","body":{"t":"pocket/attached","role":"daemon","accountId":"acct"}}"""
        val decoded = PocketJson.decodeFromString<Envelope>(old).body as Attached
        assertEquals(0, decoded.relayProtoV)
        assertTrue(decoded.relayProtoV < PROTO_V_TARGETED_PUSH)

        // Attached is the ONE frame every peer decodes on every connect, so its unknown-key tolerance is the
        // most load-bearing in the protocol: a newer relay's extra capability keys must be skipped, including
        // structured ones, rather than failing the handshake decode
        val fromFuture = """{"id":"a3","ts":0,"to":"RELAY","body":{"t":"pocket/attached","role":"device","accountId":"acct","relayProtoV":9,"limits":{"maxFrame":4194304}}}"""
        val tolerant = PocketJson.decodeFromString<Envelope>(fromFuture).body as Attached
        assertEquals(9, tolerant.relayProtoV)
        assertEquals(Role.DEVICE, tolerant.role)
    }

    @Test
    fun deviceReplayComplete_is_an_additive_control_barrier() {
        val env = Envelope(id = "replay", ts = 0, to = Route.RELAY, body = DeviceReplayComplete)
        val json = PocketJson.encodeToString(env)
        assertTrue("pocket/device.replayComplete" in json, json)
        assertEquals(DeviceReplayComplete, PocketJson.decodeFromString<Envelope>(json).body)
    }

    @Test
    fun pairBegin_collaborator_roundtrips_and_old_frames_default_false() {
        // §3.4: a Collaborator Link ticket is minted headless AND collaborator-marked — two orthogonal
        // markers, so "presence-invisible" and "may hold its own push token" stay separable
        val collab = PairBegin("pub", headless = true, collaborator = true)
        val json = PocketJson.encodeToString(Envelope(id = "pb3", ts = 0, to = Route.RELAY, body = collab))
        assertTrue("\"collaborator\":true" in json, json)
        assertEquals(collab, PocketJson.decodeFromString<Envelope>(json).body as PairBegin)

        // an OLD daemon's PairBegin (no collaborator key) → false: a bridge, as before
        val old = """{"id":"pb4","ts":0,"to":"RELAY","body":{"t":"pocket/pair.begin","e2ePub":"pub","headless":true}}"""
        val decoded = PocketJson.decodeFromString<Envelope>(old).body as PairBegin
        assertTrue(decoded.headless)
        assertFalse(decoded.collaborator)
        // …and a bridge mint from a NEW daemon is still headless-only — the marker never rides along by itself
        assertFalse(PairBegin("pub", headless = true).collaborator)

        // a newer daemon's extra mint markers are skipped by this relay rather than failing the mint
        val fromFuture = """{"id":"pb5","ts":0,"to":"RELAY","body":{"t":"pocket/pair.begin","e2ePub":"pub","headless":true,"collaborator":true,"scope":{"roots":["/a"]}}}"""
        val tolerant = PocketJson.decodeFromString<Envelope>(fromFuture).body as PairBegin
        assertTrue(tolerant.collaborator)
    }

    // ---- folder-share (issue #115) ----

    @Test
    fun accessTier_roundtrips_and_future_tier_degrades_to_safest() {
        // every known tier round-trips by its wire name
        val expected = mapOf(
            AccessTier.REVIEW to "review",
            AccessTier.COLLABORATE to "collaborate",
            AccessTier.AUTONOMOUS to "autonomous",
        )
        for ((tier, name) in expected) {
            assertEquals("\"$name\"", PocketJson.encodeToString(tier))
            assertEquals(tier, PocketJson.decodeFromString<AccessTier>("\"$name\""))
        }
        // a tier only a NEWER peer knows must NOT fail the frame — it degrades to the SAFEST (REVIEW-like)
        // so a scoped credential never falls open on a version skew
        assertEquals(AccessTier.UNKNOWN, PocketJson.decodeFromString<AccessTier>("\"read_only_v2\""))
        // and the ceiling of an unknown tier is the most cautious mode (never bypass)
        assertEquals(PermissionMode.DEFAULT, AccessTier.ceiling(AccessTier.UNKNOWN))
        assertEquals(PermissionMode.DEFAULT, AccessTier.ceiling(AccessTier.REVIEW))
        assertEquals(PermissionMode.ACCEPT_EDITS, AccessTier.ceiling(AccessTier.COLLABORATE))
        assertEquals(PermissionMode.ACCEPT_EDITS, AccessTier.ceiling(AccessTier.AUTONOMOUS))
    }

    @Test
    fun createShare_roundtrips_with_defaults_and_old_frames_default() {
        val env = Envelope(id = "sh1", ts = 0, body = CreateShare("/Users/panda/repo"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/share.create\"" in json, json)
        assertTrue("\"tier\":\"collaborate\"" in json, json)          // encodeDefaults
        assertTrue("\"expiresInSec\":604800" in json, json)           // 7d default, encodeDefaults
        assertFalse("label" in json, json)                            // explicitNulls=false
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
        // a minimal owner frame (only path) reads with the collaborate/7d defaults
        val minimal = """{"id":"sh2","ts":0,"to":"PEER","body":{"t":"pocket/share.create","path":"/x"}}"""
        assertEquals(CreateShare("/x"), PocketJson.decodeFromString<Envelope>(minimal).body)
    }

    @Test
    fun listShares_and_revokeShare_roundtrip() {
        val list = Envelope(id = "sh3", ts = 0, body = ListShares)
        val listJson = PocketJson.encodeToString(list)
        assertTrue("\"t\":\"pocket/share.list\"" in listJson, listJson)
        assertEquals(ListShares, PocketJson.decodeFromString<Envelope>(listJson).body)

        val rev = Envelope(id = "sh4", ts = 0, body = RevokeShare("dev-guest-1"))
        val revJson = PocketJson.encodeToString(rev)
        assertTrue("\"t\":\"pocket/share.revoke\"" in revJson, revJson)
        assertEquals(rev, PocketJson.decodeFromString<Envelope>(revJson))
    }

    @Test
    fun shareInvite_and_shareCreated_roundtrip_and_omit_null_error() {
        val invite = ShareInvite(
            relay = "wss://pocket.ark-nexus.cc", accountId = "acct", daemonPub = "pub", ticket = "tkt",
            folderName = "repo", tier = AccessTier.COLLABORATE, expiresAt = 1_800_000_000_000, ttlSec = 120,
            ownerLabel = "Pandas-MacBook-Pro",
        )
        val ok = Envelope(id = "sc1", ts = 0, body = ShareCreated(ok = true, invite = invite))
        val okJson = PocketJson.encodeToString(ok)
        assertTrue("\"t\":\"pocket/share.created\"" in okJson, okJson)
        assertTrue("\"folderName\":\"repo\"" in okJson, okJson)
        assertFalse("\"error\"" in okJson, okJson) // explicitNulls=false — a success carries no error
        assertEquals(ok, PocketJson.decodeFromString<Envelope>(okJson))

        val err = ShareCreated(ok = false, error = "a phone pairing is in progress — retry shortly")
        val errJson = PocketJson.encodeToString(Envelope(id = "sc2", ts = 0, body = err))
        assertFalse("invite" in errJson, errJson) // null invite omitted
        assertEquals(err, PocketJson.decodeFromString<Envelope>(errJson).body)
    }

    @Test
    fun shareListing_and_shareRevoked_roundtrip() {
        val listing = ShareListing(
            items = listOf(
                ShareInfo("dev1", "/Users/panda/repo", AccessTier.COLLABORATE, createdAt = 1, expiresAt = 2, online = true, activeSessions = 1),
                ShareInfo("dev2", "/Users/panda/web", AccessTier.REVIEW, createdAt = 3, expiresAt = 4, guestLabel = "alex", lastActiveAt = 5, revoked = true),
            ),
        )
        val env = Envelope(id = "sl1", ts = 0, body = listing)
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/share.listing\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        val revoked = Envelope(id = "sr1", ts = 0, body = ShareRevoked("dev1", ok = true))
        val rJson = PocketJson.encodeToString(revoked)
        assertTrue("\"t\":\"pocket/share.revoked\"" in rJson, rJson)
        assertFalse("error" in rJson, rJson) // explicitNulls=false
        assertEquals(revoked, PocketJson.decodeFromString<Envelope>(rJson))
    }

    @Test
    fun directoryEntry_share_fields_roundtrip_and_old_frames_default_null() {
        // a GUEST's shared row carries the origin label + expiry + tier; an ordinary local row omits them
        val shared = DirectoryEntry(
            path = "/Users/panda/repo", name = "repo", isDir = true, hasSessions = true,
            sharedBy = "Pandas-MacBook-Pro", shareExpiresAt = 1_800_000_000_000, shareTier = AccessTier.COLLABORATE,
        )
        val json = PocketJson.encodeToString(shared)
        assertTrue("\"sharedBy\":\"Pandas-MacBook-Pro\"" in json, json)
        assertTrue("\"shareTier\":\"collaborate\"" in json, json)
        assertEquals(shared, PocketJson.decodeFromString<DirectoryEntry>(json))
        // a plain local dir stays byte-identical to the pre-#115 wire (explicitNulls=false)
        val local = PocketJson.encodeToString(DirectoryEntry(path = "/p", name = "p", isDir = true))
        assertFalse("sharedBy" in local, local)
        assertFalse("shareExpiresAt" in local, local)
        assertFalse("shareTier" in local, local)
        // an old daemon's entry (no share keys) decodes with null share fields — a plain row
        val old = """{"path":"/p","name":"p","isDir":true}"""
        val back = PocketJson.decodeFromString<DirectoryEntry>(old)
        assertEquals(null, back.sharedBy)
        assertEquals(null, back.shareExpiresAt)
        assertEquals(null, back.shareTier)
        // a FUTURE peer's unknown shareTier degrades to UNKNOWN in-frame and the whole entry still decodes
        // (not dropped) — the fail-closed contract in structured context, not just a bare string
        val future = """{"path":"/p","name":"p","isDir":true,"sharedBy":"panda","shareTier":"read_only_v2"}"""
        val futureBack = PocketJson.decodeFromString<DirectoryEntry>(future)
        assertEquals(AccessTier.UNKNOWN, futureBack.shareTier)
        assertEquals("panda", futureBack.sharedBy)
    }

    @Test
    fun share_shapes_tolerate_an_unknown_future_key() {
        // the new-daemon → OLD-phone direction for the share shapes: a NEWER daemon adds a field the old
        // phone's schema lacks, and the old phone must SKIP it (ignoreUnknownKeys) rather than drop the whole
        // frame. Pin it directly on the #115 shapes (the mechanism is shared, but the four-direction contract
        // is per-shape) — the known fields must survive the skip.
        val entry = PocketJson.decodeFromString<DirectoryEntry>(
            """{"path":"/p","name":"p","isDir":true,"sharedBy":"panda","shareTier":"collaborate","futureFlag":true,"futureObj":{"x":1}}""",
        )
        assertEquals("panda", entry.sharedBy)
        assertEquals(AccessTier.COLLABORATE, entry.shareTier)

        val info = PocketJson.decodeFromString<ShareInfo>(
            """{"deviceId":"d1","path":"/p","tier":"review","createdAt":1,"expiresAt":2,"futureField":[{"k":"v"}]}""",
        )
        assertEquals("d1", info.deviceId)
        assertEquals(AccessTier.REVIEW, info.tier)

        // and the enclosing ShareListing frame still decodes with the unknown key nested in an item
        val listing = PocketJson.decodeFromString<Envelope>(
            """{"id":"z1","ts":0,"to":"PEER","body":{"t":"pocket/share.listing","items":[
               {"deviceId":"d2","path":"/q","tier":"collaborate","createdAt":3,"expiresAt":4,"unknownFuture":9}]}}""",
        )
        assertEquals("d2", (listing.body as ShareListing).items.single().deviceId)
    }

    // ── session groups (issue #119) ──────────────────────────────────────────

    @Test
    fun sessionGroup_roundtrips() {
        val g = SessionGroup(id = "g1", name = "Feature work", order = 2)
        assertEquals(g, PocketJson.decodeFromString<SessionGroup>(PocketJson.encodeToString(g)))
    }

    @Test
    fun sessionSummary_group_roundtrips_and_defaults_for_old_daemons() {
        val s = SessionSummary(
            sessionId = "s", title = "t", firstPrompt = "p",
            messageCount = 1, cwd = "/x", lastModified = 0, group = "g1",
        )
        assertEquals(s, PocketJson.decodeFromString<SessionSummary>(PocketJson.encodeToString(s)))
        // an old daemon's summary has no `group` key → decodes to null (ungrouped), not an error
        val old = """{"sessionId":"s","title":"t","firstPrompt":"p","messageCount":1,"cwd":"/x","lastModified":0}"""
        assertEquals(null, PocketJson.decodeFromString<SessionSummary>(old).group)
    }

    @Test
    fun sessions_frame_groups_roundtrip_and_omit_when_null() {
        val withGroups = Envelope(
            id = "sg1", ts = 0,
            body = Sessions(
                workdir = "/x",
                items = listOf(SessionSummary("s", "t", "p", 1, "/x", 0, group = "g1")),
                groups = listOf(SessionGroup("g1", "Docs", 0), SessionGroup("g2", "Bugs", 1)),
            ),
        )
        val json = PocketJson.encodeToString(withGroups)
        assertTrue("\"t\":\"pocket/sessions\"" in json, json)
        assertTrue("\"groups\"" in json, json)
        assertEquals(withGroups, PocketJson.decodeFromString<Envelope>(json))

        // an old daemon omits groups entirely → null, and an old app that never sends them still decodes
        val noGroups = Sessions(workdir = "/x", items = emptyList())
        val j2 = PocketJson.encodeToString(noGroups)
        assertFalse("groups" in j2, j2)
        assertEquals(noGroups, PocketJson.decodeFromString<Sessions>(j2))
        // a legacy daemon's frame (no groups key at all) decodes with groups == null
        val legacy = """{"workdir":"/x","items":[]}"""
        assertEquals(null, PocketJson.decodeFromString<Sessions>(legacy).groups)
    }

    @Test
    fun old_peer_skips_a_populated_groups_array() {
        // the new-daemon → OLD-app direction, exercised as a STRUCTURED unknown-key skip: an old app whose
        // schema lacks `groups` decodes a NEW pocket/sessions frame that DOES carry a populated array-of-objects
        // and must skip it (ignoreUnknownKeys) — the exact skip path over structured data that has bitten before.
        // [OldSessions] (top-level) simulates the pre-#119 schema (and pre-#158: no renameSupported either).
        val newFrame = """{"workdir":"/x","items":[],"groups":[{"id":"g1","name":"Docs","order":0}],"renameSupported":true}"""
        val back = PocketJson.decodeFromString<OldSessions>(newFrame)
        assertEquals("/x", back.workdir)
        assertTrue(back.items.isEmpty())
    }

    @Test
    fun renameSession_frame_roundtrips_and_old_daemon_omits_the_capability() {
        // issue #158: a brand-new message type — new↔new round-trip; an old daemon doesn't know the
        // discriminator and silently drops the frame (runCatching decode), never a crash or a reply.
        val env = Envelope(id = "rn1", ts = 0, body = RenameSession("/x", "sid-1", "Auth refactor"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/session.rename\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        // capability tail on Sessions: an OLD daemon's frame has no renameSupported key → false (entry
        // hidden), and a NEW daemon's `true` survives its own round-trip.
        val legacy = """{"workdir":"/x","items":[]}"""
        assertEquals(false, PocketJson.decodeFromString<Sessions>(legacy).renameSupported)
        val stamped = Sessions(workdir = "/x", items = emptyList(), renameSupported = true)
        assertEquals(true, PocketJson.decodeFromString<Sessions>(PocketJson.encodeToString(stamped)).renameSupported)
    }

    @Test
    fun group_mutation_frames_roundtrip() {
        val create = Envelope(id = "1", ts = 0, body = GroupCreate("/x", "Feature"))
        assertTrue("\"t\":\"pocket/group.create\"" in PocketJson.encodeToString(create))
        assertEquals(create, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(create)))

        val rename = Envelope(id = "2", ts = 0, body = GroupRename("/x", "g1", "Renamed"))
        assertTrue("\"t\":\"pocket/group.rename\"" in PocketJson.encodeToString(rename))
        assertEquals(rename, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(rename)))

        val delete = Envelope(id = "3", ts = 0, body = GroupDelete("/x", "g1"))
        assertTrue("\"t\":\"pocket/group.delete\"" in PocketJson.encodeToString(delete))
        assertEquals(delete, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(delete)))

        // assign with a group, and assign-out (groupId null is omitted by explicitNulls=false)
        val assign = Envelope(id = "4", ts = 0, body = GroupAssign("/x", "s1", "g1"))
        assertTrue("\"t\":\"pocket/group.assign\"" in PocketJson.encodeToString(assign))
        assertEquals(assign, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(assign)))

        val unassign = GroupAssign("/x", "s1", null)
        val uj = PocketJson.encodeToString(unassign)
        assertFalse("groupId" in uj, uj)
        assertEquals(unassign, PocketJson.decodeFromString<GroupAssign>(uj))
    }

    @Test
    fun fetchSkillCatalog_roundtrips_and_omits_null_workdir() {
        // issue #132: a brand-new message type — new↔new round-trip; an old daemon doesn't know the
        // discriminator and silently drops the frame (runCatching decode), never a crash or a reply.
        val env = Envelope(id = "sk1", ts = 0, body = FetchSkillCatalog("/w"))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/skills.fetch\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        val bare = PocketJson.encodeToString(Envelope(id = "sk2", ts = 0, body = FetchSkillCatalog()))
        assertFalse("workdir" in bare, bare) // explicitNulls=false
        assertEquals(null, (PocketJson.decodeFromString<Envelope>(bare).body as FetchSkillCatalog).workdir)
    }

    @Test
    fun skillCatalog_roundtrips_with_full_detail() {
        val env = Envelope(
            id = "sk3", ts = 0,
            body = SkillCatalog(
                skills = listOf(
                    SkillInfo(
                        name = "brain", description = "knowledge base", scope = SkillScope.PROJECT,
                        meta = mapOf("argument-hint" to "<topic>", "license" to "MIT"),
                        excerpt = "# Brain\nbody…", truncated = true, path = "/h/.claude/skills/brain",
                    ),
                ),
                plugins = listOf(
                    PluginInfo(
                        name = "claude-hud", description = "statusline HUD", version = "0.0.10",
                        marketplace = "claude-hud", scope = "user", author = "Jarrod",
                        homepage = "https://x", commands = listOf("setup", "configure"),
                        excerpt = "readme…", truncated = false, path = "/h/.claude/plugins/cache/claude-hud",
                    ),
                ),
            ),
        )
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/skills\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun skillCatalog_minimal_payload_decodes_with_defaults() {
        // a future (or degraded) daemon may send only names — every other field must default cleanly,
        // and unknown extra keys (a NEWER daemon's additions) must be skipped, not fatal
        val minimal = """{"id":"sk4","ts":0,"to":"PEER","body":{"t":"pocket/skills",
            "skills":[{"name":"x","futureField":123}],"plugins":[{"name":"p","futureField":{"a":1}}]}}"""
        val back = PocketJson.decodeFromString<Envelope>(minimal).body as SkillCatalog
        val s = back.skills.single()
        assertEquals("x", s.name)
        assertEquals("", s.description)
        assertEquals(SkillScope.USER, s.scope)
        assertTrue(s.meta.isEmpty())
        assertEquals(false, s.truncated)
        assertEquals(null, s.path)
        val p = back.plugins.single()
        assertEquals("p", p.name)
        assertEquals(null, p.version)
        assertTrue(p.commands.isEmpty())
    }

    // ---- headless bridge control plane (issue #91 follow-up) ----

    @Test
    fun createBridge_roundtrips_and_omits_null_caps() {
        val env = Envelope(id = "b1", ts = 0, body = CreateBridge(name = "feishu-bot", workdirs = listOf("/p/a", "/p/b")))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"t\":\"pocket/bridge.create\"" in json, json)
        assertFalse("maxSessions" in json, json)   // explicitNulls=false → daemon applies its defaults
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
    }

    @Test
    fun listBridges_is_a_bare_object_frame() {
        val json = PocketJson.encodeToString(Envelope(id = "b2", ts = 0, body = ListBridges))
        assertTrue("\"t\":\"pocket/bridge.list\"" in json, json)
        assertEquals(ListBridges, PocketJson.decodeFromString<Envelope>(json).body)
    }

    @Test
    fun bridgeRunner_env_map_roundtrips_and_state_never_carries_values() {
        val spec = BridgeRunnerSpec(
            scriptPath = "/repo/examples/feishu-bridge/feishu_bridge.py",
            env = mapOf("FEISHU_APP_ID" to "cli_x", "FEISHU_APP_SECRET" to "s3cret"),
        )
        val env = Envelope(id = "b3", ts = 0, body = ConfigureBridgeRunner(name = "feishu-bot", spec = spec))
        val json = PocketJson.encodeToString(env)
        assertTrue("\"kind\":\"feishu\"" in json, json)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))

        // the reply must be able to describe the runner WITHOUT echoing any secret back
        val state = BridgeRunnerState(kind = RUNNER_KIND_FEISHU, scriptPath = spec.scriptPath,
            envKeys = spec.env.keys.toList(), running = true, pid = 42)
        val reply = PocketJson.encodeToString(Envelope(id = "b4", ts = 0, body = BridgeRunnerStatus("feishu-bot", ok = true, state = state)))
        assertFalse("s3cret" in reply, "runner state must never carry env VALUES: $reply")
        assertTrue("FEISHU_APP_SECRET" in reply, reply)  // the key name is fine — it's what the page shows
    }

    @Test
    fun configureBridgeRunner_workdirs_is_optional_and_back_compatible() {
        // editing the project allow-list (issue #91): workdirs is a trailing optional — round-trips when set,
        // omitted when null (byte-identical to the pre-edit shape), and an OLD daemon's frame decodes to null
        // (the allow-list simply stays unchanged, never accidentally cleared).
        val spec = BridgeRunnerSpec(scriptPath = "", env = mapOf("FEISHU_ADMIN_OPEN_ID" to "ou_x"))
        val edit = Envelope(id = "b5", ts = 0, body = ConfigureBridgeRunner("feishu-bot", spec, mergeEnv = true, workdirs = listOf("/p/a", "/p/b")))
        val json = PocketJson.encodeToString(edit)
        assertTrue("\"workdirs\":[\"/p/a\",\"/p/b\"]" in json, json)
        assertEquals(edit, PocketJson.decodeFromString<Envelope>(json))
        // null is omitted on the wire, and an old daemon's frame (no key) decodes to null = "leave as-is"
        assertFalse("workdirs" in PocketJson.encodeToString(Envelope(id = "b6", ts = 0, body = ConfigureBridgeRunner("feishu-bot", spec, mergeEnv = true))))
        val legacy = """{"id":"b7","ts":0,"to":"PEER","body":{"t":"pocket/bridge.runner.configure","name":"feishu-bot","spec":{"scriptPath":""},"mergeEnv":true}}"""
        assertEquals(null, (PocketJson.decodeFromString<Envelope>(legacy).body as ConfigureBridgeRunner).workdirs)
    }

    @Test
    fun bridge_allowedCommands_is_optional_and_back_compatible_on_every_carrier() {
        // issue #91 "一次授权跑完全程": the Bash allow-list is additive on CreateBridge (non-null default
        // empty), ConfigureBridgeRunner (nullable override, null = leave as-is), and the BridgeInfo listing.
        // CreateBridge: present when set, and defaults to empty (a legacy daemon that ignores it = no extra
        // autonomy, the safe direction)
        val create = CreateBridge(name = "feishu-bot", workdirs = listOf("/p/a"), allowedCommands = listOf("npm test", "./gradlew"))
        val createJson = PocketJson.encodeToString(Envelope(id = "c1", ts = 0, body = create))
        assertTrue("\"allowedCommands\":[\"npm test\",\"./gradlew\"]" in createJson, createJson)
        assertEquals(create, PocketJson.decodeFromString<Envelope>(createJson).body)
        assertEquals(emptyList<String>(), CreateBridge(name = "x", workdirs = listOf("/p")).allowedCommands)
        // "new peer reads OLD frame": a legacy pocket/bridge.create with no allowedCommands key → empty (no
        // extra autonomy — the safe direction), not a decode failure
        val legacyCreate = """{"id":"c0","ts":0,"to":"PEER","body":{"t":"pocket/bridge.create","name":"feishu-bot","workdirs":["/p/a"]}}"""
        assertEquals(emptyList<String>(), (PocketJson.decodeFromString<Envelope>(legacyCreate).body as CreateBridge).allowedCommands)

        // ConfigureBridgeRunner: nullable override — round-trips when set, omitted (→ null = unchanged) otherwise
        val spec = BridgeRunnerSpec(scriptPath = "", env = emptyMap())
        val edit = ConfigureBridgeRunner("feishu-bot", spec, mergeEnv = true, allowedCommands = listOf("pytest"))
        assertEquals(edit, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(Envelope(id = "c2", ts = 0, body = edit))).body)
        assertFalse("allowedCommands" in PocketJson.encodeToString(Envelope(id = "c3", ts = 0, body = ConfigureBridgeRunner("feishu-bot", spec))))
        val legacy = """{"id":"c4","ts":0,"to":"PEER","body":{"t":"pocket/bridge.runner.configure","name":"feishu-bot","spec":{"scriptPath":""}}}"""
        assertEquals(null, (PocketJson.decodeFromString<Envelope>(legacy).body as ConfigureBridgeRunner).allowedCommands)

        // BridgeInfo listing: echoes the set list; an old daemon's row (no key) decodes to empty
        val info = BridgeInfo(name = "feishu-bot", allowedCommands = listOf("npm test"))
        assertEquals(info, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(Envelope(id = "c5", ts = 0, body = BridgeListing(listOf(info))))).let { (it.body as BridgeListing).items.single() })
        // "new app reads an OLD daemon's row" (no allowedCommands key) → empty list, the edit form shows none
        val legacyInfo = """{"id":"c6","ts":0,"to":"PEER","body":{"t":"pocket/bridge.listing","items":[{"name":"feishu-bot"}]}}"""
        assertEquals(emptyList<String>(), (PocketJson.decodeFromString<Envelope>(legacyInfo).body as BridgeListing).items.single().allowedCommands)
    }

    @Test
    fun bridge_runner_authority_flags_are_additive_and_default_to_the_feature_being_off() {
        // The two posture flags on BridgeRunnerState (ownerBypass #91, noApproval #198) are DISPLAY flags the
        // edit form pre-fills its toggles from. What must hold on the wire: they round-trip, and a frame from a
        // daemon too old to know them decodes as FALSE. That direction is the whole safety property — an absent
        // key reading as "on" would make an old daemon look like it had waived approvals it still enforces.
        val state = BridgeRunnerState(
            kind = RUNNER_KIND_FEISHU, scriptPath = "built-in", running = true,
            ownerBypass = true, noApproval = true,
        )
        for (carrier in listOf<Frame>(
            BridgeRunnerStatus("feishu-bot", ok = true, state = state),
            BridgeListing(listOf(BridgeInfo(name = "feishu-bot", runner = state))),
            BridgeCreated(ok = true, runner = state),
        )) {
            val json = PocketJson.encodeToString(Envelope(id = "n1", ts = 0, body = carrier))
            assertTrue("\"noApproval\":true" in json, json)
            assertEquals(carrier, PocketJson.decodeFromString<Envelope>(json).body)
        }
        // "new app reads an OLD daemon's row": no ownerBypass / noApproval keys at all → both false (feature off)
        val legacy = """{"id":"n2","ts":0,"to":"PEER","body":{"t":"pocket/bridge.listing","items":[
            {"name":"feishu-bot","runner":{"kind":"feishu","scriptPath":"built-in"}}]}}"""
        val row = (PocketJson.decodeFromString<Envelope>(legacy).body as BridgeListing).items.single().runner!!
        assertFalse(row.ownerBypass, "an old daemon's runner must never read as owner-bypassing")
        assertFalse(row.noApproval, "…nor as allowing no-approval chats")
        // and a FUTURE structured field on this class is skipped, not a decode failure (ignoreUnknownKeys)
        val future = """{"id":"n3","ts":0,"to":"PEER","body":{"t":"pocket/bridge.listing","items":[
            {"name":"feishu-bot","runner":{"kind":"feishu","scriptPath":"built-in","noApproval":true,
             "trustedChats":[{"chatId":"oc_1","workdir":"/p/a"}]}}]}}"""
        val ahead = (PocketJson.decodeFromString<Envelope>(future).body as BridgeListing).items.single().runner!!
        assertTrue(ahead.noApproval)
    }

    @Test
    fun a_managed_bridge_returns_a_runner_and_no_credential_to_copy() {
        // the managed path's whole point: the ticket never leaves the machine
        val managed = BridgeCreated(ok = true, runner = BridgeRunnerState(kind = RUNNER_KIND_FEISHU, scriptPath = "/x.py", running = true, pid = 7))
        val json = PocketJson.encodeToString(Envelope(id = "b7", ts = 0, body = managed))
        assertFalse("credential" in json, "a managed bridge must not ship a ticket back: $json")
        assertEquals(managed, PocketJson.decodeFromString<Envelope>(json).body)
    }

    @Test
    fun createBridge_defaults_to_the_strictest_tier_and_no_runner() {
        val req = CreateBridge(name = "feishu-bot", workdirs = listOf("/p/a"))
        assertEquals(AccessTier.REVIEW, req.tier)
        assertEquals(null, req.runner)
        val json = PocketJson.encodeToString(Envelope(id = "b8", ts = 0, body = req))
        assertTrue("\"tier\":\"review\"" in json, json)
        // an older daemon that ignores `tier` must not thereby get a LOOSER bridge: review is what its
        // own BridgeSpec default already means, so the omission is safe in both directions
        assertFalse("runner" in json, json)
    }

    @Test
    fun bridgeInfo_trailing_optionals_default_for_an_older_peer() {
        // the minimal listing row a leaner/older daemon could send: name only
        val json = """{"id":"b5","ts":0,"body":{"t":"pocket/bridge.listing","to":"PEER","items":[{"name":"feishu-bot"}]}}"""
        val row = (PocketJson.decodeFromString<Envelope>(json).body as BridgeListing).items.single()
        assertEquals("feishu-bot", row.name)
        assertEquals(null, row.deviceId)      // not yet redeemed
        assertFalse(row.online)
        assertEquals(0, row.activeSessions)
        assertEquals(null, row.runner)        // no managed process
        assertTrue(row.workdirs.isEmpty())
    }

    @Test
    fun a_future_tier_on_a_bridge_row_degrades_to_the_safest_not_the_loosest() {
        // a newer peer grants a tier this build has never heard of. It must not blow up the listing, and
        // it must not be treated as MORE autonomy than we understand — unknown means "ask about everything".
        val future = """{"id":"b9","ts":0,"body":{"t":"pocket/bridge.listing","to":"PEER","items":[{"name":"bot","tier":"yolo"}]}}"""
        val row = (PocketJson.decodeFromString<Envelope>(future).body as BridgeListing).items.single()
        assertEquals(AccessTier.UNKNOWN, row.tier)
        assertEquals(PermissionMode.DEFAULT, AccessTier.ceiling(row.tier))
    }

    @Test
    fun bridgeInfo_skips_unknown_keys() {
        // the NEW-daemon → OLD-app direction for the bridge row: a newer daemon adds a field this
        // schema lacks, and the old app must SKIP it (ignoreUnknownKeys) rather than fail the listing —
        // the known fields must survive the skip. Same per-shape pin as share_shapes_tolerate_an_unknown_future_key.
        val info = PocketJson.decodeFromString<BridgeInfo>(
            """{"name":"feishu-bot","workdirs":["/p/a"],"deviceId":"dev-bridge-1","online":true,
               "activeSessions":1,"tier":"review","futureFlag":true,"futureObj":{"x":1}}""",
        )
        assertEquals("feishu-bot", info.name)
        assertEquals(listOf("/p/a"), info.workdirs)
        assertEquals("dev-bridge-1", info.deviceId)
        assertTrue(info.online)
        assertEquals(1, info.activeSessions)
        assertEquals(AccessTier.REVIEW, info.tier)

        // and the enclosing BridgeListing frame still decodes with the unknown key nested in an item
        val listing = PocketJson.decodeFromString<Envelope>(
            """{"id":"b10","ts":0,"to":"PEER","body":{"t":"pocket/bridge.listing","items":[
               {"name":"bot2","pendingTicket":true,"unknownFuture":9}]}}""",
        )
        val nested = (listing.body as BridgeListing).items.single()
        assertEquals("bot2", nested.name)
        assertTrue(nested.pendingTicket)
    }

    @Test
    fun bridgeCredential_roundtrips_the_shape_the_adapter_reads_from_disk() {
        val cred = BridgeCredential(
            name = "feishu-bot", accountId = "acct", daemonPub = "pub", ticket = "tkt",
            relay = "wss://pocket.ark-nexus.cc", workdirs = listOf("/p/alpha"), ttlSec = 120,
        )
        val env = Envelope(id = "b6", ts = 0, body = BridgeCreated(ok = true, credential = cred))
        val json = PocketJson.encodeToString(env)
        assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
        // the adapter's Credential.load reads exactly these keys — keep them on the wire verbatim
        for (k in listOf("name", "accountId", "daemonPub", "ticket", "relay", "workdirs")) assertTrue("\"$k\"" in json, "$k missing: $json")
    }

    @Test
    fun bridge_frame_unknown_t_is_dropped() {
        // The mixed-version story CreateBridge's doc pins: a daemon that predates the bridge control
        // plane can't decode "pocket/bridge.create" (unknown discriminator throws → runCatching at its
        // decode site drops the frame silently), so the owner's app times out to "update the daemon"
        // instead of the socket breaking. Same contract the generic unknown_frame_discriminator_throws
        // pins, restated on this plane so a future default-deserializer change can't quietly break it.
        val json = PocketJson.encodeToString(Envelope(id = "b11", ts = 0, body = CreateBridge(name = "feishu-bot", workdirs = listOf("/p/a"))))
        assertTrue("\"t\":\"pocket/bridge.create\"" in json, json)
        // simulate the old peer: a codec whose sealed hierarchy doesn't know the type ≈ unknown "t" here
        val unknownT = json.replace("pocket/bridge.create", "pocket/bridge.create-from-the-future")
        assertTrue(runCatching { PocketJson.decodeFromString<Envelope>(unknownT) }.isFailure)
    }

    // ── approval design M2: task grants, autorun chips, attention lease ──────────────────────────

    @Test
    fun approvalV2_ask_and_verdict_fields_are_trailing_optional_and_legacy_safe() {
        // new daemon → old phone: the ask's taskId/grantOptions ride as unknown keys the old peer skips
        val ask = PermissionAsk(
            "c1", "a1", "Bash", "./gradlew test", title = "Run command",
            taskId = "prompt-7", grantOptions = listOf("once", "task", "session"),
        )
        val askJson = PocketJson.encodeToString(Envelope(id = "v1", ts = 0, body = ask))
        assertEquals(ask, PocketJson.decodeFromString<Envelope>(askJson).body)
        // old daemon → new phone: a pre-M2 ask (no new keys) decodes with null defaults → legacy buttons
        val oldAsk = PocketJson.encodeToString(Envelope(id = "v2", ts = 0, body = PermissionAsk("c1", "a2", "Bash", "ls")))
        // …and a plain new-daemon ask stays byte-free of the new keys (explicitNulls=false), so the
        // legacy wire shape is literally unchanged until a daemon opts an ask into grants
        assertFalse("taskId" in oldAsk, oldAsk)
        assertFalse("grantOptions" in oldAsk, oldAsk)
        val decoded = PocketJson.decodeFromString<Envelope>(oldAsk).body as PermissionAsk
        assertEquals(null, decoded.taskId)
        assertEquals(null, decoded.grantOptions)
        // old app → new daemon: a hand-written pre-M2 verdict (no retrySafer key) decodes to the safe default
        val legacyVerdict = """{"id":"v2b","ts":0,"body":{"t":"pocket/verdict","convoId":"c1","askId":"a2","decision":"allow"}}"""
        val lv = PocketJson.decodeFromString<Envelope>(legacyVerdict).body as PermissionVerdict
        assertFalse(lv.retrySafer)
        assertEquals(null, lv.grantScope)

        // new phone → old daemon: grantScope/retrySafer/constraints are unknown keys the old daemon skips,
        // leaving a plain (strictly narrower) allow/deny — the safe degrade the design requires
        val verdict = PermissionVerdict(
            "c1", "a1", Decision.ALLOW, grantScope = "task",
            retrySafer = false,
        )
        val vJson = PocketJson.encodeToString(Envelope(id = "v3", ts = 0, body = verdict))
        assertEquals(verdict, PocketJson.decodeFromString<Envelope>(vJson).body)
        val retry = PermissionVerdict("c1", "a1", Decision.DENY, retrySafer = true, constraints = listOf("no network", "read-only"))
        assertEquals(retry, PocketJson.decodeFromString<Envelope>(PocketJson.encodeToString(Envelope(id = "v4", ts = 0, body = retry))).body)
    }

    @Test
    fun approvalV2_new_frames_roundtrip_and_stay_unknown_to_old_peers() {
        val chip = AuthorizedActionRecorded(
            convoId = "c1", eventId = "e1", actionSummary = "./gradlew :daemon:test",
            basis = "task-grant", decidedAt = 123L, taskId = "prompt-7", matchedGrantId = "g1", tool = "Bash",
        )
        val heartbeat = ApprovalAttentionHeartbeat("c1", "a1", visible = true)
        val revoke = RevokeGrant("c1", "g1", requestId = "mut-1")
        val mutation = ApprovalGrantMutationResult("mut-1", "c1", success = true)
        val historyItem = ApprovalHistoryItem(
            eventId = "h1", at = 123L, convoId = "c1", source = "AGENT", tool = "Bash",
            summary = "Bash · git", basis = "task-grant", decision = "auto", taskId = "prompt-7", grantId = "g1",
        )
        val fetchHistory = FetchApprovalHistory(limit = 37)
        val historyPage = ApprovalHistoryPage(listOf(historyItem))
        val risk = PermissionRiskUpdated("c1", "a1", risk = "high", reason = "reads credentials then uploads", reasonCodes = listOf("cred-read", "net-egress"))
        for (frame in listOf<Frame>(chip, heartbeat, revoke, mutation, fetchHistory, historyPage, risk)) {
            val env = Envelope(id = "f-${frame.hashCode()}", ts = 0, body = frame)
            val json = PocketJson.encodeToString(env)
            assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
            // an old peer that predates the type drops the single frame (unknown "t" throws at the
            // tolerant decode site) — same contract as every additive frame
            val unknownT = Regex("\"t\":\"([^\"]+)\"").replace(json) { "\"t\":\"${it.groupValues[1]}-future\"" }
            assertTrue(runCatching { PocketJson.decodeFromString<Envelope>(unknownT) }.isFailure)
        }

        // Trailing correlation ids preserve old request bytes/defaults.
        val oldRevoke = """{"id":"old-r","ts":0,"body":{"t":"pocket/grant.revoke","convoId":"c1","grantId":"g1"}}"""
        assertNull((PocketJson.decodeFromString<Envelope>(oldRevoke).body as RevokeGrant).requestId)
        val oldClear = """{"id":"old-c","ts":0,"body":{"t":"pocket/rule.clear","convoId":"c1","rule":"git status"}}"""
        assertNull((PocketJson.decodeFromString<Envelope>(oldClear).body as ClearAllowRule).requestId)
        val defaultRevokeJson = PocketJson.encodeToString(Envelope(id = "old-r-out", ts = 0, body = RevokeGrant("c1", "g1")))
        val defaultClearJson = PocketJson.encodeToString(Envelope(id = "old-c-out", ts = 0, body = ClearAllowRule("c1", "git status")))
        assertFalse("\"requestId\"" in defaultRevokeJson, defaultRevokeJson)
        assertFalse("\"requestId\"" in defaultClearJson, defaultClearJson)

        // A future nested field inside a history row is skipped rather than dropping the page.
        val futureHistory = """{"id":"future-h","ts":0,"body":{"t":"pocket/approval.history","items":[{"eventId":"h1","at":123,"convoId":"c1","source":"AGENT","tool":"Bash","summary":"Bash · git","basis":"task-grant","decision":"auto","future":{"nested":true}}]}}"""
        val tolerant = PocketJson.decodeFromString<Envelope>(futureHistory).body as ApprovalHistoryPage
        assertEquals("h1", tolerant.items.single().eventId)
    }

    /**
     * ReviewRequest's contact PURPOSE (REVIEW-REQUEST.md §13.3). The whole security argument rests on one
     * decode rule: a row minted before this field existed is a SESSION HANDOFF contact — that is what it
     * has always meant — and an upgrade must not re-scope it into anything else.
     */
    @Test
    fun collaborator_purpose_defaults_to_session_handoff_and_is_tolerant() {
        for (purpose in listOf(CollaboratorPurpose.SESSION_HANDOFF, CollaboratorPurpose.REVIEW)) {
            val row = Collaborator(deviceId = "dev1", label = "Frank", connectedAt = 7, purpose = purpose)
            val env = Envelope(id = "c-$purpose", ts = 0, body = CollaboratorUpdated(row))
            val json = PocketJson.encodeToString(env)
            assertEquals(env, PocketJson.decodeFromString<Envelope>(json))
        }

        // a PRE-PURPOSE row on the wire: no `purpose` key at all
        val legacy = """{"id":"old","ts":0,"body":{"t":"pocket/collaborator.updated","collaborator":{"deviceId":"devOld","label":"from an old build","connectedAt":3}}}"""
        val decodedLegacy = (PocketJson.decodeFromString<Envelope>(legacy).body as CollaboratorUpdated).collaborator
        assertEquals(CollaboratorPurpose.SESSION_HANDOFF, decodedLegacy.purpose, "the historical meaning, unchanged")
        assertTrue(decodedLegacy.acceptsSessionHandoff)
        assertFalse(decodedLegacy.acceptsReviewRequest, "an upgrade must not widen an existing link")

        // a NEWER peer's purpose decodes to UNKNOWN and is eligible for NEITHER feature (fail closed)
        val future = """{"id":"new","ts":0,"body":{"t":"pocket/collaborator.updated","collaborator":{"deviceId":"devNew","label":"Frank","purpose":"pair_programming"}}}"""
        val decodedFuture = (PocketJson.decodeFromString<Envelope>(future).body as CollaboratorUpdated).collaborator
        assertEquals(CollaboratorPurpose.UNKNOWN, decodedFuture.purpose)
        assertFalse(decodedFuture.acceptsSessionHandoff)
        assertFalse(decodedFuture.acceptsReviewRequest)

        // a removed REVIEW contact is not a review recipient either
        assertFalse(Collaborator(deviceId = "d", purpose = CollaboratorPurpose.REVIEW, removed = true).acceptsReviewRequest)
    }

    /** The OWNER-LOCAL review frames (§6 + §12): additive defaults, tolerant enums, unknown-key skip. */
    @Test
    fun review_owner_frames_roundtrip_and_stay_additive() {
        val contact = ReviewContact(
            id = "pl_1", label = "Frank", direction = CollaboratorDirection.INBOUND,
            fingerprint = "tiger-brick-mango-void · ember-delta-canvas-orbit",
            connectedAt = 12, purpose = CollaboratorPurpose.REVIEW, canSend = false,
        )
        val request = ReviewRequest(
            id = "rr_1", senderDeviceId = "devA", recipientDeviceId = "devB", title = "the wire",
            brief = ReviewBrief(request = "check the fence"),
            artifacts = listOf(ArtifactRef(ArtifactKind.MERGE_REQUEST, url = "https://git.example/mr/1")),
            status = ReviewStatus.DELIVERED, revision = 2, createdAt = 1, updatedAt = 2,
        )
        val frames = listOf<Frame>(
            ListReviewContacts,
            ReviewContactsListing(listOf(contact)),
            CreateReviewInvite("Frank"),
            ReviewInviteCreated(ok = true, invite = "ccpocket://review-contact#abc", ttlSec = 120, label = "Frank"),
            JoinReviewContact("ccpocket://review-contact#abc", "Panda"),
            RemoveReviewContact("pl_1", CollaboratorDirection.INBOUND),
            ReviewContactUpdated(ok = true, contact = contact),
            ListReviewInbox(ReviewStatus.DELIVERED),
            ReviewInboxListing(listOf(ReviewInboxItem("pl_1", "Frank", "tiger-brick", request, listOf("acknowledge")))),
            PrepareReviewRequest("rr_1"),
            ActOnReviewInbox("rr_1", ReviewInboxAction.ACKNOWLEDGE),
            ReviewInboxActed(ok = true, requestId = "rr_1", queued = true, status = ReviewStatus.ACKNOWLEDGED),
        )
        for (frame in frames) {
            val env = Envelope(id = "rv-${frame::class.simpleName}", ts = 0, body = frame)
            val json = PocketJson.encodeToString(env)
            assertEquals(env, PocketJson.decodeFromString<Envelope>(json), json)
            // an old peer that predates the type drops the single frame — the family's stated contract
            val unknownT = Regex("\"t\":\"([^\"]+)\"").replace(json) { "\"t\":\"${it.groupValues[1]}-future\"" }
            assertTrue(runCatching { PocketJson.decodeFromString<Envelope>(unknownT) }.isFailure)
        }

        // OMITTED trailing fields take their defaults, and a FUTURE key is skipped rather than fatal
        val sparse = """{"id":"sparse","ts":0,"body":{"t":"pocket/review.contacts_listing","items":[{"id":"pl_2","future":{"x":1}}]}}"""
        val row = (PocketJson.decodeFromString<Envelope>(sparse).body as ReviewContactsListing).items.single()
        assertEquals("pl_2", row.id)
        assertEquals(CollaboratorPurpose.REVIEW, row.purpose, "an inbound peer link is a review link by construction")
        assertFalse(row.canSend, "eligibility must default to NO — the daemon says yes explicitly or not at all")
        assertEquals(CollaboratorDirection.UNKNOWN, row.direction)

        // tolerant enums: a verb/status only a newer build knows reads as UNKNOWN, which acts as no-op
        val futureAction = """{"id":"fa","ts":0,"body":{"t":"pocket/review.inbox_act","requestId":"rr_1","action":"delegate"}}"""
        assertEquals(ReviewInboxAction.UNKNOWN, (PocketJson.decodeFromString<Envelope>(futureAction).body as ActOnReviewInbox).action)
        val futureStatus = """{"id":"fs","ts":0,"body":{"t":"pocket/review.inbox_acted","ok":true,"status":"escalated"}}"""
        assertEquals(ReviewStatus.UNKNOWN, (PocketJson.decodeFromString<Envelope>(futureStatus).body as ReviewInboxActed).status)
    }

    @Test
    fun clientCaps_approvalV2_flag_is_additive() {
        val caps = ClientCaps(supportsAgents = listOf("opencode"), supportsApprovalV2 = true)
        val json = PocketJson.encodeToString(Envelope(id = "cap1", ts = 0, body = caps))
        assertEquals(caps, PocketJson.decodeFromString<Envelope>(json).body)
        // an old client's caps (no flag) decode with the safe default
        val old = PocketJson.encodeToString(Envelope(id = "cap2", ts = 0, body = ClientCaps(supportsAgents = listOf("opencode"))))
        val decoded = PocketJson.decodeFromString<Envelope>(old).body as ClientCaps
        assertFalse(decoded.supportsApprovalV2)
    }

    /** issue #258: FetchUsage.agent is a trailing optional — an OLD App's frame (no key) must still decode
     *  as the unfiltered "All" request, and a new App's narrowed frame must round-trip. */
    @Test
    fun fetchUsage_agent_filter_is_additive() {
        val old = """{"id":"fu1","ts":0,"body":{"t":"pocket/usage.fetch","days":7}}"""
        assertNull((PocketJson.decodeFromString<Envelope>(old).body as FetchUsage).agent, "no agent key = every backend")

        val narrowed = FetchUsage(days = 30, agent = AgentKind.ZCODE)
        val json = PocketJson.encodeToString(Envelope(id = "fu2", ts = 0, body = narrowed))
        assertEquals(narrowed, PocketJson.decodeFromString<Envelope>(json).body)

        // The BYTES of an unfiltered request must stay identical to the pre-#258 frame (explicitNulls=false
        // omits the null): a new App asking for "All" is indistinguishable from an old App to any daemon.
        val unfiltered = PocketJson.encodeToString(Envelope(id = "fu4", ts = 0, body = FetchUsage(days = 7)))
        assertFalse("agent" in unfiltered, "an unfiltered request must not put an agent key on the wire")

        // a FUTURE agent this build has no name for coerces to null (= All) instead of failing the Envelope
        val future = """{"id":"fu3","ts":0,"body":{"t":"pocket/usage.fetch","days":7,"agent":"someagent"}}"""
        assertNull((PocketJson.decodeFromString<Envelope>(future).body as FetchUsage).agent)
    }

    /**
     * issue #258: [DaemonInfo.supportsUsageAgentFilter] is a trailing capability field with the same
     * deny-by-omission contract as bridgeControl. The old-shape case is the POINT of the field: a v1.7.7
     * daemon already advertises a full supportedAgents list, so its DaemonInfo must still decode to
     * `false` here — that is what stops the App from offering a filter that daemon silently ignores.
     */
    @Test
    fun daemonInfo_usageAgentFilter_flag_is_additive() {
        val info = DaemonInfo(hostname = "mac", supportedAgents = listOf("opencode", "kimi", "zcode"), supportsUsageAgentFilter = true)
        val json = PocketJson.encodeToString(Envelope(id = "di1", ts = 0, body = info))
        assertEquals(info, PocketJson.decodeFromString<Envelope>(json).body)

        val v177 = """{"id":"di2","ts":0,"body":{"t":"pocket/daemon.info","hostname":"mac","supportedAgents":["opencode","kimi","zcode"]}}"""
        val decoded = PocketJson.decodeFromString<Envelope>(v177).body as DaemonInfo
        assertEquals(3, decoded.supportedAgents.size, "the older advertisement still decodes")
        assertFalse(decoded.supportsUsageAgentFilter, "a daemon that predates the filter must never look capable")
    }

    /** The by-model rows can now carry KIMI/ZCODE (issue #258); both must survive a round trip so the
     *  App's badge colors are the daemon's classification, not a re-guess from the model string. */
    @Test
    fun usage_models_round_trip_every_agent_badge() {
        val usage = Usage(
            models = listOf(
                UsageModel("claude-opus-5", 10, AgentKind.CLAUDE),
                UsageModel("anthropic/glm-5", 20, AgentKind.ZCODE),
                UsageModel("kimi-code/k3", 30, AgentKind.KIMI),
            ),
        )
        val json = PocketJson.encodeToString(Envelope(id = "us1", ts = 0, body = usage))
        assertEquals(usage, PocketJson.decodeFromString<Envelope>(json).body)
    }
}
