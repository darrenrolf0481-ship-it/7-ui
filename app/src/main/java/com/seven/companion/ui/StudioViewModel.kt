package com.seven.companion.ui

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.seven.companion.SevenApplication
import com.seven.companion.ai.AudioTranscriptionResult
import com.seven.companion.ai.DocumentAnalysisResult
import com.seven.companion.ai.DocumentKind
import com.seven.companion.ai.DocumentQaTurn
import com.seven.companion.ai.GeminiMediaRepository
import com.seven.companion.ai.LoadedAudioPayload
import com.seven.companion.ai.LoadedDocumentPayload
import com.seven.companion.ai.OfficeDocumentExtractor
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.PdfTextExtractor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "StudioViewModel"

enum class StudioWorkspaceTab {
    DOCS,
    AUDIO,
    SCENE_3D
}

sealed interface DocumentStudioUiState {
    data object Idle : DocumentStudioUiState
    data class Loading(val fileName: String, val status: String) : DocumentStudioUiState
    data class Ready(
        val document: LoadedDocumentPayload,
        val analysis: DocumentAnalysisResult,
        val qaHistory: List<DocumentQaTurn> = emptyList(),
        val isAsking: Boolean = false,
        val streamingAnswer: String = "",
        val qaError: String? = null,
        val savedToVault: Boolean = false
    ) : DocumentStudioUiState
    data class Error(val message: String) : DocumentStudioUiState
}

sealed interface AudioStudioUiState {
    data object Idle : AudioStudioUiState
    data class Loading(val fileName: String, val status: String) : AudioStudioUiState
    data class Success(
        val audio: LoadedAudioPayload,
        val result: AudioTranscriptionResult,
        val savedToVault: Boolean = false,
        val savedToJournal: Boolean = false
    ) : AudioStudioUiState
    data class Error(val message: String) : AudioStudioUiState
}

class StudioViewModel(
    private val app: SevenApplication,
    private val geminiRepo: GeminiMediaRepository = GeminiMediaRepository()
) : ViewModel() {

    private val _activeTab = MutableStateFlow(StudioWorkspaceTab.DOCS)
    val activeTab: StateFlow<StudioWorkspaceTab> = _activeTab.asStateFlow()

    private val _documentState = MutableStateFlow<DocumentStudioUiState>(DocumentStudioUiState.Idle)
    val documentState: StateFlow<DocumentStudioUiState> = _documentState.asStateFlow()

    private val _audioState = MutableStateFlow<AudioStudioUiState>(AudioStudioUiState.Idle)
    val audioState: StateFlow<AudioStudioUiState> = _audioState.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    fun selectTab(tab: StudioWorkspaceTab) {
        _activeTab.value = tab
    }

    fun dismissBanner() {
        _bannerMessage.value = null
    }

    fun resetDocument() {
        _documentState.value = DocumentStudioUiState.Idle
    }

    fun resetAudio() {
        _audioState.value = AudioStudioUiState.Idle
    }

    fun analyzeDocumentUri(uri: Uri) {
        viewModelScope.launch {
            val fileMeta = withContext(Dispatchers.IO) { queryUriMetadata(uri) }
            val fileName = fileMeta.first
            val rawMime = fileMeta.second
            _documentState.value = DocumentStudioUiState.Loading(fileName, "Reading $fileName...")

            try {
                val payload = withContext(Dispatchers.IO) {
                    loadDocumentPayload(uri, fileName, rawMime)
                }
                val result = geminiRepo.analyzeDocument(payload) { status ->
                    _documentState.value = DocumentStudioUiState.Loading(fileName, status)
                }
                _documentState.value = DocumentStudioUiState.Ready(
                    document = payload,
                    analysis = result
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Document analysis timed out", e)
                _documentState.value = DocumentStudioUiState.Error(
                    "Analysis timed out. Please try a smaller file or try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Document analysis failed", e)
                _documentState.value = DocumentStudioUiState.Error(
                    e.localizedMessage ?: "Failed to analyze document."
                )
            }
        }
    }

    fun askDocumentQuestion(rawQuestion: String) {
        val question = rawQuestion.trim()
        if (question.isEmpty()) return
        val current = _documentState.value as? DocumentStudioUiState.Ready ?: return
        if (current.isAsking) return

        viewModelScope.launch {
            _documentState.value = current.copy(
                isAsking = true,
                streamingAnswer = "",
                qaError = null
            )
            try {
                val answer = geminiRepo.askDocumentQuestion(
                    payload = current.document,
                    history = current.qaHistory,
                    question = question,
                    onStreamChunk = { partial ->
                        val latest = _documentState.value as? DocumentStudioUiState.Ready
                        if (latest != null) {
                            _documentState.value = latest.copy(streamingAnswer = partial)
                        }
                    }
                )
                val latest = _documentState.value as? DocumentStudioUiState.Ready ?: return@launch
                val turn = DocumentQaTurn(
                    id = UUID.randomUUID().toString(),
                    question = question,
                    answer = answer
                )
                _documentState.value = latest.copy(
                    qaHistory = latest.qaHistory + turn,
                    isAsking = false,
                    streamingAnswer = "",
                    qaError = null
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Document Q&A timed out", e)
                val latest = _documentState.value as? DocumentStudioUiState.Ready ?: return@launch
                _documentState.value = latest.copy(
                    isAsking = false,
                    streamingAnswer = "",
                    qaError = "Question timed out. Please try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Document Q&A failed", e)
                val latest = _documentState.value as? DocumentStudioUiState.Ready ?: return@launch
                _documentState.value = latest.copy(
                    isAsking = false,
                    streamingAnswer = "",
                    qaError = e.localizedMessage ?: "Could not answer question."
                )
            }
        }
    }

    fun saveDocumentAnalysisToVault() {
        val current = _documentState.value as? DocumentStudioUiState.Ready ?: return
        viewModelScope.launch {
            val body = buildString {
                append(current.analysis.executiveSummary)
                if (current.analysis.keyPoints.isNotEmpty()) {
                    append("\n\nKey Points:\n")
                    current.analysis.keyPoints.forEach { append("• ").append(it).append('\n') }
                }
                if (current.analysis.extractedFields.isNotEmpty()) {
                    append("\nExtracted Data:\n")
                    current.analysis.extractedFields.forEach { field ->
                        append("${field.label}: ${field.value}\n")
                    }
                }
            }.trim()

            app.repository.saveMemory(
                title = current.analysis.title,
                body = body,
                tags = "document-analysis, ${current.document.kind.label.lowercase()}",
                pinned = false
            )
            _documentState.value = current.copy(savedToVault = true)
            _bannerMessage.value = "Saved \"${current.analysis.title}\" to Memory Vault."
        }
    }

    fun transcribeAudioUri(uri: Uri) {
        viewModelScope.launch {
            val fileMeta = withContext(Dispatchers.IO) { queryUriMetadata(uri) }
            val fileName = fileMeta.first
            val rawMime = fileMeta.second
            _audioState.value = AudioStudioUiState.Loading(fileName, "Loading $fileName...")

            try {
                val payload = withContext(Dispatchers.IO) {
                    loadAudioPayload(uri, fileName, rawMime)
                }
                val result = geminiRepo.transcribeAudio(payload) { status ->
                    _audioState.value = AudioStudioUiState.Loading(fileName, status)
                }
                _audioState.value = AudioStudioUiState.Success(
                    audio = payload,
                    result = result
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Audio transcription timed out", e)
                _audioState.value = AudioStudioUiState.Error(
                    "Transcription timed out. Please try a shorter audio clip or retry."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio transcription failed", e)
                _audioState.value = AudioStudioUiState.Error(
                    e.localizedMessage ?: "Failed to transcribe audio."
                )
            }
        }
    }

    fun saveTranscriptToVault() {
        val current = _audioState.value as? AudioStudioUiState.Success ?: return
        viewModelScope.launch {
            val body = buildString {
                if (current.result.summary.isNotBlank()) {
                    append("Summary: ").append(current.result.summary).append("\n\n")
                }
                append("Transcript:\n").append(current.result.transcript)
                if (current.result.actionItems.isNotEmpty()) {
                    append("\n\nTakeaways:\n")
                    current.result.actionItems.forEach { append("• ").append(it).append('\n') }
                }
            }.trim()

            app.repository.saveMemory(
                title = "Transcript: ${current.result.title}",
                body = body,
                tags = "audio-transcript, ${current.result.language.lowercase()}",
                pinned = false
            )
            _audioState.value = current.copy(savedToVault = true)
            _bannerMessage.value = "Saved transcript to Memory Vault."
        }
    }

    fun saveTranscriptToJournal() {
        val current = _audioState.value as? AudioStudioUiState.Success ?: return
        viewModelScope.launch {
            val today = LocalDate.now().toString()
            val existing = app.repository.getJournalByDate(today)
            val section = buildString {
                append("### Audio Transcript: ").append(current.result.title).append('\n')
                if (current.result.summary.isNotBlank()) {
                    append(current.result.summary).append("\n\n")
                }
                append(current.result.transcript)
            }.trim()
            val combinedBody = if (existing != null && existing.body.isNotBlank()) {
                "${existing.body}\n\n$section"
            } else {
                section
            }
            app.repository.saveJournal(
                date = today,
                title = existing?.title?.ifBlank { current.result.title } ?: current.result.title,
                body = combinedBody
            )
            _audioState.value = current.copy(savedToJournal = true)
            _bannerMessage.value = "Appended transcript to today's Journal."
        }
    }

    private fun loadDocumentPayload(
        uri: Uri,
        fileName: String,
        rawMime: String
    ): LoadedDocumentPayload {
        val kind = OfficeDocumentExtractor.resolveDocumentKind(fileName, rawMime)
        if (kind == DocumentKind.UNSUPPORTED) {
            throw IllegalArgumentException(
                "Unsupported file format. Please choose a PDF, Word (.docx), Excel (.xlsx), PowerPoint (.pptx), or text file."
            )
        }
        val maxDocBytes = DocumentStorageManager.MAX_DOCUMENT_BYTES.toLong()

        if (kind == DocumentKind.PDF) {
            val tempFile = File.createTempFile("studio_pdf_", ".pdf", app.cacheDir)
            try {
                val sizeBytes = app.contentResolver.openInputStream(uri)?.use { input ->
                    DocumentStorageManager.copyStreamBounded(
                        stream = input,
                        targetFile = tempFile,
                        maxBytes = maxDocBytes,
                        oversizeMessage = "File exceeds the 100 MB document analysis limit. Please select a smaller file."
                    )
                } ?: throw IllegalStateException("Could not open selected file.")

                if (sizeBytes <= 0L) {
                    throw IllegalArgumentException("The selected file is empty.")
                }

                // Small/medium PDFs go straight to Gemini as native inline PDF bytes.
                if (sizeBytes <= GeminiMediaRepository.MAX_INLINE_MEDIA_BYTES) {
                    return LoadedDocumentPayload(
                        displayName = fileName,
                        mimeType = OfficeDocumentExtractor.MIME_PDF,
                        kind = kind,
                        sizeBytes = sizeBytes,
                        rawBytes = tempFile.readBytes()
                    )
                }

                // Large PDFs (>18 MB up to 100 MB): extract full text + adaptive JPEG page renders
                // so we stay well under Gemini's 20 MB inline payload limit without OOM.
                val extraction = PdfTextExtractor.extractPages(
                    file = tempFile,
                    maxTotalChars = DocumentStorageManager.MAX_CHAT_TEXT_CHARS
                )
                val extractedText = extraction.formatAsDocumentText(DocumentStorageManager.MAX_CHAT_TEXT_CHARS)
                val pageJpegs = renderLargePdfPagesForStudio(
                    file = tempFile,
                    hasExtractedText = extraction.hasReadableText && extractedText.isNotBlank()
                )
                if (extractedText.isBlank() && pageJpegs.isEmpty()) {
                    throw IllegalArgumentException(
                        "Could not extract text or render pages from this large PDF."
                    )
                }
                return LoadedDocumentPayload(
                    displayName = fileName,
                    mimeType = OfficeDocumentExtractor.MIME_PDF,
                    kind = kind,
                    sizeBytes = sizeBytes,
                    extractedText = extractedText.ifBlank { null },
                    renderedPageJpegs = pageJpegs
                )
            } finally {
                runCatching { tempFile.delete() }
            }
        }

        val bytes = readBoundedBytes(
            uri = uri,
            maxBytes = maxDocBytes,
            oversizeMessage = "File exceeds the 100 MB document analysis limit. Please select a smaller file."
        )
        if (bytes.isEmpty()) {
            throw IllegalArgumentException("The selected file is empty.")
        }

        return when (kind) {
            DocumentKind.DOCX -> {
                val text = OfficeDocumentExtractor.extractDocxText(bytes)
                if (text.isBlank()) throw IllegalArgumentException("No readable text found in Word document.")
                LoadedDocumentPayload(
                    displayName = fileName,
                    mimeType = OfficeDocumentExtractor.MIME_DOCX,
                    kind = kind,
                    sizeBytes = bytes.size.toLong(),
                    extractedText = text
                )
            }
            DocumentKind.XLSX -> {
                val text = OfficeDocumentExtractor.extractXlsxText(bytes)
                if (text.isBlank()) throw IllegalArgumentException("No readable cell data found in Excel workbook.")
                LoadedDocumentPayload(
                    displayName = fileName,
                    mimeType = OfficeDocumentExtractor.MIME_XLSX,
                    kind = kind,
                    sizeBytes = bytes.size.toLong(),
                    extractedText = text
                )
            }
            DocumentKind.PPTX -> {
                val text = OfficeDocumentExtractor.extractPptxText(bytes)
                if (text.isBlank()) throw IllegalArgumentException("No readable slide text found in PowerPoint deck.")
                LoadedDocumentPayload(
                    displayName = fileName,
                    mimeType = OfficeDocumentExtractor.MIME_PPTX,
                    kind = kind,
                    sizeBytes = bytes.size.toLong(),
                    extractedText = text
                )
            }
            DocumentKind.PLAIN_TEXT -> {
                val text = OfficeDocumentExtractor.extractPlainText(bytes)
                if (text.isBlank()) throw IllegalArgumentException("The text file is empty.")
                LoadedDocumentPayload(
                    displayName = fileName,
                    mimeType = rawMime.ifBlank { "text/plain" },
                    kind = kind,
                    sizeBytes = bytes.size.toLong(),
                    extractedText = text
                )
            }
            DocumentKind.PDF, DocumentKind.UNSUPPORTED -> throw IllegalArgumentException("Unsupported document type.")
        }
    }

    private fun renderLargePdfPagesForStudio(file: File, hasExtractedText: Boolean): List<ByteArray> {
        val jpegs = mutableListOf<ByteArray>()
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val plan = DocumentStorageManager.planPdfVisualPages(renderer.pageCount, hasExtractedText)
                    val budgetBytes = 10 * 1024 * 1024 // keep comfortably below Gemini 20 MB inline cap
                    var totalBytes = 0
                    for (index in plan.pageIndices) {
                        if (index !in 0 until renderer.pageCount) continue
                        renderer.openPage(index).use { page ->
                            val rawW = page.width.coerceAtLeast(1)
                            val rawH = page.height.coerceAtLeast(1)
                            val scale = minOf(plan.maxImagePx.toFloat() / maxOf(rawW, rawH).toFloat(), 2f)
                                .coerceAtLeast(0.25f)
                            val bitmap = Bitmap.createBitmap(
                                (rawW * scale).toInt().coerceAtLeast(1),
                                (rawH * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val out = ByteArrayOutputStream()
                                bitmap.compress(Bitmap.CompressFormat.JPEG, plan.jpegQuality, out)
                                val data = out.toByteArray()
                                if (jpegs.isNotEmpty() && totalBytes + data.size > budgetBytes) {
                                    return@use
                                }
                                totalBytes += data.size
                                jpegs += data
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        }
        return jpegs
    }

    private fun loadAudioPayload(
        uri: Uri,
        fileName: String,
        rawMime: String
    ): LoadedAudioPayload {
        val bytes = readBoundedBytes(uri, GeminiMediaRepository.MAX_INLINE_MEDIA_BYTES)
        if (bytes.isEmpty()) {
            throw IllegalArgumentException("The selected audio file is empty.")
        }
        val normalizedMime = GeminiMediaRepository.normalizeAudioMimeType(fileName, rawMime)
        return LoadedAudioPayload(
            displayName = fileName,
            mimeType = normalizedMime,
            sizeBytes = bytes.size.toLong(),
            rawBytes = bytes
        )
    }

    private fun queryUriMetadata(uri: Uri): Pair<String, String> {
        val resolver = app.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Selected file"
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val queried = cursor.getString(idx)
                        if (!queried.isNullOrBlank()) displayName = queried
                    }
                }
            }
        }
        return displayName to mime
    }

    private fun readBoundedBytes(
        uri: Uri,
        maxBytes: Long,
        oversizeMessage: String = "File exceeds the 18 MB inline analysis limit. Please select a smaller file."
    ): ByteArray {
        val resolver = app.contentResolver
        val stream = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open selected file.")
        stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException(oversizeMessage)
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    class Factory(private val app: SevenApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StudioViewModel(app) as T
        }
    }
}
