package dev.ccpocket.daemon.antigravity

import dev.ccpocket.daemon.agent.ExecutableResolver
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.ModelCapabilities
import dev.ccpocket.protocol.ModelsList
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal object AntigravityModels {
    fun executable(): Path = ExecutableResolver.resolve(
        explicit = null, envBin = System.getenv("CC_POCKET_AGY_BIN"),
        exeNames = listOf("agy", "agy.exe"),
        fallbackDirs = listOfNotNull(
            "${System.getProperty("user.home")}/.local/bin", "/opt/homebrew/bin", "/usr/local/bin",
            System.getenv("LOCALAPPDATA")?.let { "$it/agy/bin" },
        ),
        notFound = "Antigravity CLI not found. Install agy on the computer and run agy login.",
    )

    // agy models lists execution variants (e.g. gemini-4-neon-high). ACP takes two separate options.
    private val efforts = listOf("none", "low", "medium", "high", "xhigh", "max")
    internal fun parse(output: List<String>): ModelsList {
        val variants = linkedMapOf<String, MutableSet<String>>()
        output.forEach { row ->
            val id = row.substringBefore('\t', "").trim()
            if (id.isEmpty() || id.any(Char::isWhitespace)) return@forEach
            val suffix = id.substringAfterLast('-').takeIf { it in efforts }
            val model = if (suffix != null) id.substringBeforeLast('-') else id
            val supported = variants.getOrPut(model) { mutableSetOf() }
            if (suffix != null) supported.add(suffix)
        }
        return ModelsList(
            agent = AgentKind.ANTIGRAVITY, models = variants.keys.toList(),
            modelCapabilities = variants.map { (id, levels) -> ModelCapabilities(id, efforts.filter { it in levels }) },
            error = if (variants.isEmpty()) "Check agy login and agy models on the computer." else null,
        )
    }

    /** Called on the router's IO dispatcher. No scratch session or billable prompt to list models. */
    fun fetch(): ModelsList = runCatching {
        val process = ProcessBuilder(executable().toString(), "models")
            .directory(Path.of(System.getProperty("user.home")).toFile())
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            process.outputStream.close()
            val output = mutableListOf<String>()
            val reader = thread(isDaemon = true, name = "agy-models") {
                runCatching { process.inputStream.bufferedReader().useLines { output.addAll(it.take(1024)) } }
            }
            check(process.waitFor(12, TimeUnit.SECONDS)) { "agy models timed out" }
            check(process.exitValue() == 0) { "Run agy login on the computer." }
            reader.join(1000)
            check(!reader.isAlive) { "agy models output timed out" }
            parse(output)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }.getOrElse { ModelsList(agent = AgentKind.ANTIGRAVITY, error = it.message ?: "agy models failed") }
}
