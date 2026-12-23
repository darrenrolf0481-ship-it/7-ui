package com.seven.companion.ai

/**
 * Domain models for Gemini Document Analysis and Audio Transcription in Seven Studio.
 */
data class LoadedDocumentPayload(
    val displayName: String,
    val mimeType: String,
    val kind: DocumentKind,
    val sizeBytes: Long,
    val rawBytes: ByteArray? = null,
    val extractedText: String? = null,
    val renderedPageJpegs: List<ByteArray> = emptyList()
)

data class ExtractedField(
    val label: String,
    val value: String
)

data class DocumentAnalysisResult(
    val title: String,
    val documentType: String,
    val executiveSummary: String,
    val keyPoints: List<String>,
    val extractedFields: List<ExtractedField>,
    val suggestedQuestions: List<String>
)

data class DocumentQaTurn(
    val id: String,
    val question: String,
    val answer: String
)

data class LoadedAudioPayload(
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val rawBytes: ByteArray
)

data class TranscriptSegment(
    val timestamp: String,
    val speaker: String,
    val text: String
)

data class AudioTranscriptionResult(
    val title: String,
    val language: String,
    val summary: String,
    val transcript: String,
    val segments: List<TranscriptSegment>,
    val actionItems: List<String>
)
