package com.seven.companion.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "GeminiMediaRepository"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

/**
 * Firebase AI Logic client powering document analysis (PDF/DOCX/XLSX/PPTX),
 * grounded follow-up Q&A, and audio file transcription.
 *
 * Uses gemini-4-hydrogen (ThinkingLevel.LOW) with automatic split-timeout failover
 * to gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) on transient availability errors.
 */
class GeminiMediaRepository {

    companion object {
        const val MAX_INLINE_MEDIA_BYTES: Long = 18L * 1024L * 1024L

        fun normalizeAudioMimeType(fileName: String, rawMime: String?): String {
            val mime = rawMime?.lowercase()?.trim().orEmpty()
            if (mime.startsWith("audio/") && mime != "audio/*" && mime != "audio/x-wav") {
                return if (mime == "audio/x-m4a") "audio/mp4" else mime
            }
            return when (fileName.substringAfterLast('.', "").lowercase()) {
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "m4a", "mp4" -> "audio/mp4"
                "aac" -> "audio/aac"
                "ogg", "oga" -> "audio/ogg"
                "flac" -> "audio/flac"
                "webm" -> "audio/webm"
                else -> "audio/mpeg"
            }
        }
    }

    private val documentAnalysisSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Concise descriptive title of the document"),
                "documentType" to Schema.string(description = "Detected category such as Financial Report, Slide Deck, Contract, Spreadsheet, or Notes"),
                "executiveSummary" to Schema.string(description = "Clear 2-4 sentence summary capturing the document's core purpose and findings"),
                "keyPoints" to Schema.array(
                    items = Schema.string(),
                    description = "4 to 8 bullet-worthy key points grounded strictly in the document"
                ),
                "extractedFields" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "label" to Schema.string(description = "Field name such as Date, Author, Total, Key Metric, Deadline, or Topic"),
                            "value" to Schema.string(description = "Exact grounded value extracted from the document")
                        )
                    ),
                    description = "Structured key-value facts, metrics, dates, or entities extracted from the document"
                ),
                "suggestedQuestions" to Schema.array(
                    items = Schema.string(),
                    description = "3 helpful follow-up questions the user can ask about this document"
                )
            )
        )
    }

    private val audioTranscriptionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Short descriptive title for this audio recording"),
                "language" to Schema.string(description = "Primary spoken language detected in the recording"),
                "summary" to Schema.string(description = "Concise 2-3 sentence overview of what is said in the audio"),
                "transcript" to Schema.string(description = "Accurate, clean verbatim transcript with punctuation and speaker labels when multiple speakers are present"),
                "segments" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "timestamp" to Schema.string(description = "Approximate timestamp like 00:00 or 01:15"),
                            "speaker" to Schema.string(description = "Speaker label such as Speaker 1 or Narrator"),
                            "text" to Schema.string(description = "Key spoken segment text")
                        )
                    ),
                    description = "Ordered timeline segments of the recording"
                ),
                "actionItems" to Schema.array(
                    items = Schema.string(),
                    description = "Key takeaways, decisions, or action items mentioned in the audio"
                )
            )
        )
    }

    private fun documentAnalysisConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = documentAnalysisSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun audioTranscriptionConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = audioTranscriptionSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun qaConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryDocModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = documentAnalysisConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackDocModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = documentAnalysisConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryAudioModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = audioTranscriptionConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackAudioModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = audioTranscriptionConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryQaModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = qaConfig(ThinkingLevel.LOW),
            systemInstruction = content {
                text(
                    "You are Seven's document analyst. Answer questions strictly grounded in the uploaded document. " +
                        "Cite specific numbers, sections, slides, or sheet names when relevant. If the document does not " +
                        "contain the answer, state that clearly instead of guessing."
                )
            }
        )
    }

    private val fallbackQaModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = qaConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content {
                text(
                    "You are Seven's document analyst. Answer questions strictly grounded in the uploaded document. " +
                        "Cite specific numbers, sections, slides, or sheet names when relevant. If the document does not " +
                        "contain the answer, state that clearly instead of guessing."
                )
            }
        )
    }

    suspend fun analyzeDocument(
        payload: LoadedDocumentPayload,
        onStatus: (String) -> Unit = {}
    ): DocumentAnalysisResult {
        val prompt = buildDocumentContent(
            payload = payload,
            instruction = """
                Analyze the uploaded document "${payload.displayName}" (${payload.kind.label}).
                Provide a clear executive summary, 4-8 grounded key points, structured extracted key-value data
                (dates, metrics, totals, headings, names, or key specifications), and 3 insightful follow-up questions.
                Stay strictly grounded in the provided document content.
            """.trimIndent()
        )

        onStatus("Analyzing ${payload.displayName} with Gemini...")
        val rawJson = runWithFallback(
            primary = primaryDocModel,
            fallback = fallbackDocModel,
            onFailover = { onStatus("Switching to fast fallback model...") }
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Gemini returned an empty analysis response.")
        }
        return parseDocumentAnalysisJson(rawJson, payload.displayName, payload.kind.label)
    }

    suspend fun askDocumentQuestion(
        payload: LoadedDocumentPayload,
        history: List<DocumentQaTurn>,
        question: String,
        onStreamChunk: (String) -> Unit
    ): String {
        val historyContext = if (history.isNotEmpty()) {
            buildString {
                append("Previous Q&A about this document:\n")
                history.takeLast(5).forEach { turn ->
                    append("Q: ").append(turn.question).append('\n')
                    append("A: ").append(turn.answer).append("\n\n")
                }
            }
        } else {
            ""
        }

        val prompt = buildDocumentContent(
            payload = payload,
            instruction = """
                ${historyContext}User question about "${payload.displayName}":
                $question

                Provide a concise, well-structured answer grounded strictly in the document.
            """.trimIndent()
        )

        val fullAnswer = runWithFallback(
            primary = primaryQaModel,
            fallback = fallbackQaModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamChunk(buffer.toString())
                }
            }
            buffer.toString()
        }

        if (fullAnswer.isBlank()) {
            throw IllegalStateException("Gemini returned an empty answer.")
        }
        return fullAnswer.trim()
    }

    suspend fun transcribeAudio(
        payload: LoadedAudioPayload,
        onStatus: (String) -> Unit = {}
    ): AudioTranscriptionResult {
        val prompt = content {
            inlineData(payload.rawBytes, payload.mimeType)
            text(
                """
                Transcribe the attached audio recording "${payload.displayName}" accurately.
                Return:
                1. A concise title and detected spoken language.
                2. A brief 2-3 sentence summary.
                3. The complete clean verbatim transcript (include speaker labels like Speaker 1 / Speaker 2 if distinct voices appear).
                4. Ordered timestamped highlights/segments.
                5. Key takeaways or action items if mentioned (empty list if none).
                """.trimIndent()
            )
        }

        onStatus("Transcribing ${payload.displayName} with Gemini...")
        val rawJson = runWithFallback(
            primary = primaryAudioModel,
            fallback = fallbackAudioModel,
            onFailover = { onStatus("Switching to fast fallback model...") }
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Gemini returned an empty transcription response.")
        }
        return parseAudioTranscriptionJson(rawJson, payload.displayName)
    }

    private fun buildDocumentContent(
        payload: LoadedDocumentPayload,
        instruction: String
    ): Content = content {
        if (payload.kind == DocumentKind.PDF && payload.rawBytes != null) {
            inlineData(payload.rawBytes, OfficeDocumentExtractor.MIME_PDF)
            text(instruction)
        } else if (payload.kind == DocumentKind.PDF && payload.renderedPageJpegs.isNotEmpty()) {
            payload.renderedPageJpegs.forEach { jpeg ->
                inlineData(jpeg, "image/jpeg")
            }
            val extracted = payload.extractedText.orEmpty()
            if (extracted.isNotBlank()) {
                text(
                    """
                    === UPLOADED PDF TEXT (${payload.displayName}) ===
                    $extracted
                    === END PDF TEXT ===

                    $instruction
                    """.trimIndent()
                )
            } else {
                text(instruction)
            }
        } else {
            val extracted = payload.extractedText.orEmpty()
            text(
                """
                === UPLOADED DOCUMENT (${payload.displayName} • ${payload.kind.label}) ===
                $extracted
                === END DOCUMENT ===

                $instruction
                """.trimIndent()
            )
        }
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        onFailover: () -> Unit = {},
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
            onFailover()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
            onFailover()
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun parseDocumentAnalysisJson(
        rawJson: String,
        fallbackName: String,
        fallbackType: String
    ): DocumentAnalysisResult {
        val obj = JSONObject(rawJson)
        val fieldsArray = obj.optJSONArray("extractedFields") ?: JSONArray()
        val fields = buildList {
            for (i in 0 until fieldsArray.length()) {
                val item = fieldsArray.optJSONObject(i) ?: continue
                val label = item.optString("label").trim()
                val value = item.optString("value").trim()
                if (label.isNotEmpty() && value.isNotEmpty()) {
                    add(ExtractedField(label = label, value = value))
                }
            }
        }
        return DocumentAnalysisResult(
            title = obj.optString("title").trim().ifEmpty { fallbackName },
            documentType = obj.optString("documentType").trim().ifEmpty { fallbackType },
            executiveSummary = obj.optString("executiveSummary").trim(),
            keyPoints = obj.optJSONArray("keyPoints").toStringList(),
            extractedFields = fields,
            suggestedQuestions = obj.optJSONArray("suggestedQuestions").toStringList()
        )
    }

    private fun parseAudioTranscriptionJson(
        rawJson: String,
        fallbackName: String
    ): AudioTranscriptionResult {
        val obj = JSONObject(rawJson)
        val segmentsArray = obj.optJSONArray("segments") ?: JSONArray()
        val segments = buildList {
            for (i in 0 until segmentsArray.length()) {
                val item = segmentsArray.optJSONObject(i) ?: continue
                val text = item.optString("text").trim()
                if (text.isNotEmpty()) {
                    add(
                        TranscriptSegment(
                            timestamp = item.optString("timestamp").trim().ifEmpty { "00:00" },
                            speaker = item.optString("speaker").trim().ifEmpty { "Speaker" },
                            text = text
                        )
                    )
                }
            }
        }
        return AudioTranscriptionResult(
            title = obj.optString("title").trim().ifEmpty { fallbackName },
            language = obj.optString("language").trim().ifEmpty { "Unknown" },
            summary = obj.optString("summary").trim(),
            transcript = obj.optString("transcript").trim(),
            segments = segments,
            actionItems = obj.optJSONArray("actionItems").toStringList()
        )
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val value = optString(i).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }
}
