package app.lifeos.automation

import java.time.ZonedDateTime

internal data class RuleSchedule(val days: Set<Int>, val startMinute: Int, val endMinute: Int) {
    fun matches(now: ZonedDateTime): Boolean =
        now.dayOfWeek.value in days && now.hour * 60 + now.minute in startMinute..endMinute

    companion object {
        fun parse(text: String): RuleSchedule? {
            val parts = text.split(';')
            if (parts.size != 3) return null
            val days = parts[0].split(',').map { it.trim().toIntOrNull() }
            if (days.isEmpty() || days.any { it == null || it !in 1..7 }) return null
            val from = minute(parts[1]) ?: return null
            val until = minute(parts[2]) ?: return null
            if (until < from) return null
            return RuleSchedule(days.filterNotNull().toSet(), from, until)
        }

        private fun minute(text: String): Int? {
            val parts = text.trim().split(':')
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull() ?: return null
            val minute = parts[1].toIntOrNull() ?: return null
            return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
        }
    }
}
