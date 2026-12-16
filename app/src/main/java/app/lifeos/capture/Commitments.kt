package app.lifeos.capture

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class CommitmentKind(val label: String) {
    PERSONAL("Personal promise"), REQUEST("Request"), RESPONSE("Pending response"),
    ACADEMIC("Academic obligation"), FOLLOW_UP("Follow-up"), APPLICATION("Application deadline")
}

data class CommitmentDraft(val kind: CommitmentKind, val statement: String, val dueDay: Long?, val reviewDate: Boolean)

object CommitmentDetector {
    private val patterns = listOf(
        CommitmentKind.APPLICATION to Regex("""\b(?:registration closes|apply by|application deadline|send (?:your|the) resume)\b|आवेदन जमा|దరఖాస్తు సమర్పించ""", RegexOption.IGNORE_CASE),
        CommitmentKind.ACADEMIC to Regex("""\b(?:submit|upload|complete|turn in)\b.{0,80}\b(?:assignment|homework|coursework)\b|असाइनमेंट.{0,60}जमा|అసైన్‌?మెంట్.{0,60}సమర్పించ""", RegexOption.IGNORE_CASE),
        CommitmentKind.RESPONSE to Regex("""\b(?:please reply|awaiting (?:a |your )?response|respond by|reply by)\b|जवाब दें|స్పందించండి""", RegexOption.IGNORE_CASE),
        CommitmentKind.FOLLOW_UP to Regex("""\b(?:follow up|check in with|remind me to call)\b""", RegexOption.IGNORE_CASE),
        CommitmentKind.PERSONAL to Regex("""\b(?:i will|i['’]ll|i promise to)\s+(?:send|call|bring|submit|return|finish|pay|share|review|complete)\b|मैं.{0,70}(?:भेजूँगा|भेजूंगा|करूँगा)|నేను.{0,70}(?:పంపుతాను|చేస్తాను)""", RegexOption.IGNORE_CASE),
        CommitmentKind.REQUEST to Regex("""\b(?:please|kindly)\s+(?:send|submit|upload|bring|call|share|complete|confirm)\b|कृपया.{0,60}(?:भेजें|जमा करें)|దయచేసి.{0,60}(?:పంపండి|సమర్పించండి)""", RegexOption.IGNORE_CASE)
    )
    private val relative = Regex("""\b(?:today|tomorrow|tonight|next week|(?:next\s+)?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday))\b|आज|कल तक|ఈరోజు|రేపు""", RegexOption.IGNORE_CASE)
    private val ambiguousNumeric = Regex("""\b\d{1,2}[/.-]\d{1,2}(?:[/.-]\d{2,4})?\b""")
    private val negative = Regex("""\b(?:do not|don't|never|no need to|cancelled|canceled)\b""", RegexOption.IGNORE_CASE)

    fun detect(text: String, anchor: LocalDate?): CommitmentDraft? {
        for (raw in text.lineSequence()) {
            val line = raw.trim().take(360)
            if (line.isEmpty() || negative.containsMatchIn(line)) continue
            val kind = patterns.firstOrNull { (_, pattern) -> pattern.containsMatchIn(line) }?.first ?: continue
            val normalized = line.map { char ->
                Character.digit(char, 10).takeIf { it in 0..9 }?.digitToChar() ?: char
            }.joinToString("")
            val explicit = CaptureIntelligence.inspect("Submit $normalized").action?.dueDay
            val temporal = relative.findAll(normalized).map { it.value.lowercase() }.distinct().toList()
            val relativeDate = if (anchor != null && explicit == null && temporal.size == 1 &&
                !ambiguousNumeric.containsMatchIn(normalized)) resolve(temporal.single(), anchor) else null
            val date = explicit ?: relativeDate?.toEpochDay()
            return CommitmentDraft(kind, line.take(120), date, date == null)
        }
        return null
    }

    private fun resolve(phrase: String, today: LocalDate): LocalDate? = when (phrase) {
        "today", "tonight", "आज", "ఈరోజు" -> today
        "tomorrow", "कल तक", "రేపు" -> today.plusDays(1)
        "next week" -> null
        else -> DayOfWeek.entries.firstOrNull { it.name.equals(phrase.removePrefix("next "), true) }?.let { weekday ->
            if (phrase.startsWith("next ")) today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .plusWeeks(1).plusDays(weekday.value.toLong() - 1)
            else today.with(TemporalAdjusters.nextOrSame(weekday))
        }
    }
}
