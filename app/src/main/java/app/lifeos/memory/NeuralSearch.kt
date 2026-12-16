package app.lifeos.memory

import android.os.Build
import android.os.SystemClock
import app.lifeos.data.CaptureKind
import app.lifeos.data.CapturedItem
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.embedding.Content
import com.google.mlkit.genai.embedding.EmbeddingGeneration
import com.google.mlkit.genai.embedding.EmbeddingModel
import com.google.mlkit.genai.embedding.EmbeddingRequest
import com.google.mlkit.genai.embedding.TextPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal object NeuralSearch {
    private const val Model = "embedding_gemma_v2"
    private const val Limit = 24
    private var unavailableUntil = 0L

    suspend fun prepare(): Boolean = withTimeoutOrNull(180_000) {
        usingModel { model ->
            val available = when (model.checkStatus()) {
                FeatureStatus.AVAILABLE -> true
                FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> model.download().first {
                    it is DownloadStatus.DownloadCompleted || it is DownloadStatus.DownloadFailed
                } is DownloadStatus.DownloadCompleted
                else -> false
            }
            if (available) unavailableUntil = 0L
            available
        }
    } == true

    suspend fun rank(query: String, matches: List<CapturedItem>, recent: List<CapturedItem>): List<CapturedItem>? {
        if (SystemClock.elapsedRealtime() < unavailableUntil) return null
        return withTimeoutOrNull(4_000) {
            usingModel { model ->
                if (model.checkStatus() != FeatureStatus.AVAILABLE) {
                    unavailableUntil = SystemClock.elapsedRealtime() + 60_000
                    return@usingModel null
                }
                val candidates = (matches + recent).asSequence().distinctBy { it.id }
                    .filter { it.deletedAt == null && it.kind != CaptureKind.NOTIFICATION }.take(Limit).toList()
                if (candidates.isEmpty()) return@usingModel null
                val intent = vector(model, query)
                val lexical = matches.withIndex().associate { it.value.id to it.index }
                val ranked = candidates.mapNotNull { item ->
                    val text = "${item.title}\n${item.tags}\n${item.extracted.ifBlank { item.body }}"
                    val score = SemanticSearch.similarity(intent, vector(model, text))
                    val rank = lexical[item.id]
                    if (rank == null && score < 0.62f) null
                    else item to (score + (rank?.let { 0.6f + 0.2f / (1 + it) } ?: 0f))
                }.sortedByDescending { it.second }.map { it.first }
                (ranked + matches).distinctBy { it.id }
            }
        }
    }

    private suspend fun vector(model: EmbeddingModel, text: String): FloatArray =
        model.generateEmbedding(EmbeddingRequest(Content(listOf(TextPart(text.take(900)))))).embedding.vector

    private suspend fun <T> usingModel(block: suspend (EmbeddingModel) -> T): T? {
        if (Build.VERSION.SDK_INT < 31) return null
        return try {
            val models = EmbeddingGeneration.getEmbeddingModels(Model)
            try { models.firstOrNull()?.let { block(it) } }
            finally { models.forEach { it.close() } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
