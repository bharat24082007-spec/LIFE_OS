package app.lifeos.capture

import java.time.LocalDate
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

enum class CaptureCategory(val label: String) {
    EDUCATION("Education"), EVENTS("Events"), WORK("Work"), SHOPPING("Shopping"),
    TRAVEL("Travel"), TECHNOLOGY("Technology"), PERSONAL("Personal"), RECEIPTS("Receipts"), OTHER("Other")
}

data class ActionCandidate(val statement: String, val dueDay: Long?, val reviewDate: Boolean)
data class CaptureInsights(val category: CaptureCategory, val action: ActionCandidate?, val details: List<String>)

object CaptureIntelligence {
    private val isoDate = Regex("""\b\d{4}-\d{2}-\d{2}\b""")
    private val writtenDate = Regex(
        """\b(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\s+\d{1,2},?\s+\d{4}\b""",
        RegexOption.IGNORE_CASE
    )
    private val relativeDate = Regex(
        """\b(today|tomorrow|tonight|next\s+\w+|(?:mon|tues|wednes|thurs|fri|satur|sun)day)\b|\b\d{1,2}[/.-]\d{1,2}\b|\b(?:Jan\w*|Feb\w*|Mar\w*|Apr\w*|May|Jun\w*|Jul\w*|Aug\w*|Sep\w*|Oct\w*|Nov\w*|Dec\w*)\s+\d{1,2}\b""",
        RegexOption.IGNORE_CASE
    )
    private val action = Regex(
        """^\s*(?:[-•*]\s*)?(?:(?:please|must|remember to)\s+)?(?:submit|register|apply|upload|reply|send|bring|book|pay|complete|renew|call|confirm|finish)\b|\b(?:deadline|due date|registration closes|assignment due)\b""",
        RegexOption.IGNORE_CASE
    )
    private val formatterShort = DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d uuuu")
        .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val formatterFull = DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMMM d uuuu")
        .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)

    val link = Regex("""https?://[^\s<>\[\]"']+""", RegexOption.IGNORE_CASE)
    private val email = Regex("""[\w.+-]+@[\w.-]+\.[a-z]{2,}""", RegexOption.IGNORE_CASE)
    private val address = Regex(
        """\b\d{1,6}\s+[\w .'-]{2,50}\s+(?:Street|St\.|Road|Rd\.|Avenue|Ave\.|Boulevard|Lane|Drive)\b""",
        RegexOption.IGNORE_CASE
    )
    private val phone = Regex("""(?<![\w-])(?:\+\d{1,3}[ .-])?(?:\(\d{3}\)|\d{3})[ .-]\d{3}[ .-]\d{4}(?![\w-])""")

    private val categoryWords = linkedMapOf(
        CaptureCategory.RECEIPTS to listOf("receipt", "invoice", "subtotal", "tax paid", "payment received"),
        CaptureCategory.EDUCATION to listOf("assignment", "lecture", "course", "semester", "exam", "syllabus"),
        CaptureCategory.EVENTS to listOf("hackathon", "workshop", "registration", "meetup", "conference", "webinar"),
        CaptureCategory.WORK to listOf("meeting", "project", "client", "sprint", "proposal"),
        CaptureCategory.SHOPPING to listOf("cart", "discount", "sale", "order", "product"),
        CaptureCategory.TRAVEL to listOf("flight", "hotel", "boarding", "itinerary", "departure"),
        CaptureCategory.TECHNOLOGY to listOf("software", "cybersecurity", "android", "kotlin", "developer"),
        CaptureCategory.PERSONAL to listOf("birthday", "appointment", "family", "personal")
    ).mapValues { (_, words) ->
        Regex(words.joinToString("|", prefix = """\b(?:""", postfix = """)\b""") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    }

    fun inspect(body: String): CaptureInsights {
        val category = categoryWords.maxByOrNull { (_, pattern) -> pattern.findAll(body).count() }
            ?.takeIf { (_, pattern) -> pattern.containsMatchIn(body) }?.key ?: CaptureCategory.OTHER
        val line = body.lineSequence().map(String::trim).firstOrNull(action::containsMatchIn)
        val suggestions = line?.let {
            val matches = (isoDate.findAll(it).toList() + writtenDate.findAll(it).toList()).sortedBy { match -> match.range.first }
            val parsed = matches.mapNotNull { match -> parseDate(match.value) }.distinct()
            var remainder = it
            matches.asReversed().forEach { match -> remainder = remainder.replaceRange(match.range, " ") }
            val conflict = parsed.size != 1 || relativeDate.containsMatchIn(remainder) ||
                matches.any { match -> parseDate(match.value) == null }
            ActionCandidate(it.take(120), parsed.singleOrNull()?.toEpochDay()?.takeUnless { conflict }, conflict)
        }
        val details = sequenceOf(link, email, address, phone, isoDate, writtenDate)
            .flatMap { pattern -> pattern.findAll(body).map { it.value.trimEnd('.', ',', ';') } }
            .distinct().take(30).toList()
        return CaptureInsights(category, suggestions, details)
    }

    private fun parseDate(value: String): LocalDate? {
        val dateText = value.replace(",", "").replace(Regex("""\s+"""), " ")
        val formats = listOf(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE, formatterShort, formatterFull)
        for (formatter in formats) {
            try {
                val date = LocalDate.parse(dateText, formatter)
                if (date.year in 1..9999) return date
            } catch (_: DateTimeParseException) {
                // Try the next explicit format.
            }
        }
        return null
    }
}

fun ftsPrefixQuery(input: String, anyWord: Boolean = false): String =
    Regex("""[\p{L}\p{N}]+""").findAll(input.take(300)).map { it.value }
        .take(16).joinToString(if (anyWord) " OR " else " ") { "\"$it*\"" }
