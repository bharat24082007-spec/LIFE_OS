package app.lifeos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.lifeos.automation.AutomationEngine
import app.lifeos.automation.AutomationRule
import app.lifeos.automation.RuleAction
import app.lifeos.automation.RuleTrigger
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeDatabase
import app.lifeos.data.LifeRepository
import java.time.Clock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationTest {
    @Test fun scheduledPowerRulesRespectThresholdWindowAndDailyDeduplication() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val now = java.time.ZonedDateTime.now().with(java.time.DayOfWeek.MONDAY).withHour(10).withMinute(0)
        val clock = Clock.fixed(now.toInstant(), now.zone)
        val engine = AutomationEngine(db, clock)
        try {
            engine.create(AutomationRule(title = "Low power", trigger = RuleTrigger.BATTERY, keyword = "",
                source = "", action = RuleAction.RECORD_INSIGHT, schedule = "1;09:00;11:00", batteryThreshold = 20))
            engine.create(AutomationRule(title = "Charging", trigger = RuleTrigger.CHARGING, keyword = "",
                source = "", action = RuleAction.RECORD_INSIGHT, schedule = "1;12:00;13:00"))
            engine.review(battery = 21, charging = true)
            assertTrue(engine.history.first().isEmpty())
            engine.review(battery = 20, charging = true)
            engine.review(battery = 14, charging = true)
            assertEquals(1, engine.history.first().size)
        } finally { db.close() }
    }

    @Test fun captureRunsMatchingRuleOnceAndCanBeDisabled() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val clock = Clock.systemUTC()
        val engine = AutomationEngine(db, clock)
        val records = LifeRepository(db, clock, context)
        try {
            engine.create(AutomationRule(title = "Sky project", trigger = RuleTrigger.CAPTURE,
                keyword = "orbit", source = "Manual note", action = RuleAction.SUGGEST_TASK))
            val id = records.saveNote(null, "Planetarium orbit", "An astronomy note")
            val source = checkNotNull(db.captures().get(id))
            engine.capture(source)
            assertEquals(1, engine.history.first().size)
            assertEquals(id, records.tasks.first().single().sourceId)
            engine.enable(engine.rules.first().single().id, false)
            records.saveNote(null, "Second orbit", "Astronomy")
            assertTrue(engine.history.first().size == 1)
        } finally { db.close() }
    }
}
