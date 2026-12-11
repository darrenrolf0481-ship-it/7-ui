package com.seven.companion.network

import com.seven.companion.data.SevenRepository
import com.seven.companion.sensors.PhoneSensorsManager
import java.time.LocalDate

class SevenToolExecutionBackend(
    private val repository: SevenRepository,
    private val sensorsManager: PhoneSensorsManager,
    private val externalToolClients: ExternalToolClients
) : ToolExecutionBackend {

    override suspend fun getPinnedAndRecentMemories(): String {
        val all = repository.getAllMemoriesSnapshot()
        val pinned = all.filter { it.pinned }.take(10)
        val recent = all.filterNot { it.pinned }.take(5)
        val combined = pinned + recent
        if (combined.isEmpty()) return ""
        return combined.joinToString("\n") { m ->
            val tagInfo = if (m.tags.isNotBlank()) " [${m.tags}]" else ""
            val pinMark = if (m.pinned) "[PINNED] " else ""
            "- $pinMark${m.title}$tagInfo: ${m.body.take(400)}"
        }
    }

    override suspend fun getRecentJournals(): String {
        val recent = repository.getRecentJournalsSnapshot(5)
        if (recent.isEmpty()) return ""
        return recent.joinToString("\n") { j ->
            "- ${j.date} (${j.title.ifBlank { "Journal" }}): ${j.body.take(450)}"
        }
    }

    override suspend fun memorySearch(query: String): String {
        val matches = repository.searchMemories(query, limit = 10)
        if (matches.isEmpty()) return "No matching memories found."
        return matches.joinToString("\n") { m ->
            "ID=${m.id.take(8)} | Title=${m.title} | Tags=${m.tags} | Pinned=${m.pinned}\n${m.body}"
        }
    }

    override suspend fun memorySave(title: String, body: String, tags: String, pinned: Boolean): String {
        val saved = repository.saveMemory(title = title, body = body, tags = tags, pinned = pinned)
        return "Saved memory '${saved.title}' (id=${saved.id.take(8)})."
    }

    override suspend fun journalRead(date: String?): String {
        val cleaned = date?.trim().orEmpty()
        if (cleaned.isNotEmpty()) {
            val item = repository.getJournalByDate(cleaned)
                ?: return "No journal entry found for $cleaned."
            return "${item.date} — ${item.title}\n${item.body}"
        }
        val recent = repository.getRecentJournalsSnapshot(5)
        if (recent.isEmpty()) return "No journal entries yet."
        return recent.joinToString("\n---\n") { "${it.date} — ${it.title}\n${it.body}" }
    }

    override suspend fun journalWrite(date: String?, title: String, body: String): String {
        val targetDate = date?.trim()?.takeIf { it.matches(Regex("""\d{4}-\d{2}-\d{2}""")) }
            ?: LocalDate.now().toString()
        val saved = repository.saveJournal(date = targetDate, title = title, body = body)
        return "Saved journal entry for ${saved.date} ('${saved.title}')."
    }

    override suspend fun readDeviceStatus(): String =
        sensorsManager.readDeviceStatusOnce().fold(
            onSuccess = { it.toSummaryText() },
            onFailure = { "ERROR: ${it.message ?: "Device status unavailable."}" }
        )

    override suspend fun readCoarseLocation(): String =
        sensorsManager.readCoarseLocationOnce().fold(
            onSuccess = { it.toSummaryText() },
            onFailure = { "ERROR: ${it.message ?: "Coarse location unavailable."}" }
        )

    override suspend fun speakTts(text: String): String =
        sensorsManager.speakOnce(text).fold(
            onSuccess = { "Spoke message via TTS." },
            onFailure = { "ERROR: ${it.message ?: "TTS failed."}" }
        )

    override suspend fun perplexitySearch(query: String): String =
        externalToolClients.perplexitySearch(query).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "Perplexity search failed."}" }
        )

    override suspend fun githubListFiles(repo: String?, path: String?): String =
        externalToolClients.githubListFiles(repo, path).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "GitHub listFiles failed."}" }
        )

    override suspend fun githubGetFile(repo: String?, path: String): String =
        externalToolClients.githubGetFile(repo, path).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "GitHub getFile failed."}" }
        )

    override suspend fun mcpListTools(): String =
        externalToolClients.mcpListTools().fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "MCP tools/list failed."}" }
        )

    override suspend fun mcpCallTool(name: String, arguments: Map<String, Any?>): String =
        externalToolClients.mcpCallTool(name, arguments).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "MCP tools/call failed."}" }
        )
}
