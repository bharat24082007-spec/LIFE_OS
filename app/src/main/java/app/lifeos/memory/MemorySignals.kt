package app.lifeos.memory

import app.lifeos.capture.CaptureIntelligence
import app.lifeos.data.CapturedItem
import java.text.Normalizer
import java.time.Duration
import java.util.Locale

data class RelatedMemory(val item: CapturedItem, val confidence: Int, val deadlineDiffers: Boolean)

object MemorySignals {
    private val words = Regex("""[\p{L}\p{N}\p{M}]+""")
    private val stop = setOf("the", "and", "your", "this", "from", "that", "please", "will", "for", "with",
        "submit", "date", "deadline", "sent", "note", "jpg", "png", "pdf", "document")

    fun related(anchor: CapturedItem, candidates: Sequence<CapturedItem>): List<RelatedMemory> {
        val leftTitle = terms(anchor.title)
        val leftText = terms(anchor.extracted.ifBlank { anchor.body }.take(900))
        val leftDeadline = actionDate(anchor)
        return candidates.filter { it.id != anchor.id && it.deletedAt == null && !it.archived }
            .take(300).mapNotNull { item ->
                val rightTitle = terms(item.title)
                val rightText = terms(item.extracted.ifBlank { item.body }.take(900))
                val titleMatch = leftTitle intersect rightTitle
                val bodyMatch = (leftText + leftTitle) intersect (rightText + rightTitle)
                if (bodyMatch.size < 2) return@mapNotNull null
                val titleOverlap = titleMatch.size.toDouble() / maxOf(1, (leftTitle + rightTitle).size)
                val coverage = bodyMatch.size.toDouble() / maxOf(1, minOf((leftTitle + leftText).size, (rightTitle + rightText).size))
                val nearby = kotlin.math.abs(item.createdAt - anchor.createdAt) <= Duration.ofDays(14).toMillis()
                val score = (50 * titleOverlap + 45 * coverage + if (nearby) 5 else 0).toInt()
                if (score < 32) return@mapNotNull null
                val rightDeadline = actionDate(item)
                RelatedMemory(item, score.coerceAtMost(100),
                    leftDeadline != null && rightDeadline != null && leftDeadline != rightDeadline)
            }.sortedWith(compareByDescending<RelatedMemory> { it.confidence }.thenByDescending { it.item.createdAt })
            .take(5).toList()
    }

    fun closeTitle(query: String, title: String): Boolean {
        val wanted = terms(query)
        val offered = terms(title)
        return wanted.isNotEmpty() && wanted.all { target ->
            offered.any { it.startsWith(target) || (target.length >= 4 && oneEdit(target, it)) }
        }
    }

    private fun actionDate(item: CapturedItem): Long? =
        CaptureIntelligence.inspect(item.extracted.ifBlank { item.body }.take(2000)).action?.dueDay

    private fun terms(text: String): Set<String> = words.findAll(
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFC)
    ).map { it.value }.filter { it.length >= 3 && it !in stop && it.any(Char::isLetter) }.take(36).toSet()

    private fun oneEdit(left: String, right: String): Boolean {
        if (kotlin.math.abs(left.length - right.length) > 1) return false
        var i = 0
        var j = 0
        var difference = 0
        while (i < left.length && j < right.length) {
            if (left[i] == right[j]) {
                i++
                j++
                continue
            }
            if (++difference > 1) return false
            if (left.length >= right.length) i++
            if (right.length >= left.length) j++
        }
        return difference + left.length - i + right.length - j <= 1
    }
}
