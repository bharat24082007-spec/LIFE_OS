package app.lifeos.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val CaptureMigration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE captures ADD COLUMN kind TEXT NOT NULL DEFAULT 'NOTE'")
        db.execSQL("ALTER TABLE captures ADD COLUMN category TEXT NOT NULL DEFAULT 'OTHER'")
        db.execSQL("ALTER TABLE captures ADD COLUMN origin TEXT NOT NULL DEFAULT 'Manual note'")
        db.execSQL("ALTER TABLE captures ADD COLUMN attachment TEXT")
        db.execSQL("ALTER TABLE captures ADD COLUMN mime TEXT")
        db.execSQL("ALTER TABLE captures ADD COLUMN fingerprint TEXT")
        db.execSQL("ALTER TABLE captures ADD COLUMN stage TEXT NOT NULL DEFAULT 'READY'")
        db.execSQL("ALTER TABLE captures ADD COLUMN extracted TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE captures ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE UNIQUE INDEX index_captures_fingerprint ON captures(fingerprint)")
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS capture_search USING FTS4(title, body, extracted, tags, content=`captures`, tokenize=unicode61)")
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS task_search USING FTS4(title, details, content=`tasks`, tokenize=unicode61)")
        db.execSQL("INSERT INTO task_search(task_search) VALUES ('rebuild')")
        db.execSQL("INSERT INTO capture_search(capture_search) VALUES ('rebuild')")
    }
}

val EventMigration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS events (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, start INTEGER NOT NULL,
            end INTEGER NOT NULL, notes TEXT NOT NULL, createdAt INTEGER NOT NULL, sourceId INTEGER,
            FOREIGN KEY(sourceId) REFERENCES captures(id) ON UPDATE NO ACTION ON DELETE SET NULL
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_events_sourceId ON events(sourceId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_events_start_end ON events(start, end)")
    }
}

val AutomationMigration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS automation_rules (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, trigger TEXT NOT NULL,
            keyword TEXT NOT NULL, source TEXT NOT NULL, action TEXT NOT NULL, enabled INTEGER NOT NULL
        )""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS automation_runs (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ruleId INTEGER NOT NULL, eventKey TEXT NOT NULL,
            createdAt INTEGER NOT NULL, summary TEXT NOT NULL,
            FOREIGN KEY(ruleId) REFERENCES automation_rules(id) ON UPDATE NO ACTION ON DELETE CASCADE
        )""")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_automation_runs_ruleId_eventKey ON automation_runs(ruleId, eventKey)")
    }
}

val IntelligenceMigration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN commitment TEXT")
        db.execSQL("""CREATE TABLE IF NOT EXISTS memory_links (
            leftId INTEGER NOT NULL, rightId INTEGER NOT NULL, PRIMARY KEY(leftId, rightId),
            FOREIGN KEY(leftId) REFERENCES captures(id) ON UPDATE NO ACTION ON DELETE CASCADE,
            FOREIGN KEY(rightId) REFERENCES captures(id) ON UPDATE NO ACTION ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_links_rightId ON memory_links(rightId)")
    }
}

val ConversationMigration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS ai_conversations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, updatedAt INTEGER NOT NULL)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS ai_turns (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversationId INTEGER NOT NULL,
            question TEXT NOT NULL, answer TEXT NOT NULL, citations TEXT NOT NULL, provider TEXT NOT NULL,
            FOREIGN KEY(conversationId) REFERENCES ai_conversations(id) ON UPDATE NO ACTION ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_turns_conversationId ON ai_turns(conversationId)")
    }
}

val ReminderMigration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS reminders (
            taskId INTEGER NOT NULL PRIMARY KEY, nextAt INTEGER, everyDays INTEGER NOT NULL,
            lastFired INTEGER, snoozeAt INTEGER,
            FOREIGN KEY(taskId) REFERENCES tasks(id) ON UPDATE NO ACTION ON DELETE CASCADE
        )""")
    }
}

val LocationRuleMigration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE automation_rules ADD COLUMN locationSpec TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE automation_rules ADD COLUMN schedule TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE automation_rules ADD COLUMN batteryThreshold INTEGER NOT NULL DEFAULT 0")
    }
}
