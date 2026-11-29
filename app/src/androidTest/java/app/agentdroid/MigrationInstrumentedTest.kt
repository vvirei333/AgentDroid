package app.agentdroid

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.agentdroid.core.storage.ChatDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies the real v1 -> v2 upgrade keeps chat history and adds the audit table. */
@RunWith(AndroidJUnit4::class)
class MigrationInstrumentedTest {

    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ChatDatabase::class.java,
    )

    @After
    fun cleanup() {
        InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(dbName)
    }

    @Test
    fun migrate1To2KeepsSessionsAndMessages() {
        helper.createDatabase(dbName, 1).apply {
            execSQL("INSERT INTO sessions (title, createdAt, updatedAt) VALUES ('legacy', 1, 2)")
            execSQL(
                "INSERT INTO messages (sessionId, role, text, createdAt, totalTokens) " +
                    "VALUES (1, 'user', 'hello', 3, NULL)",
            )
            close()
        }

        helper.runMigrationsAndValidate(dbName, 2, true, ChatDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT title FROM sessions").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("legacy", cursor.getString(0))
            }
            db.query("SELECT COUNT(*) FROM messages").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            // The new table exists and accepts the shape the DAO writes.
            db.execSQL("INSERT INTO audit_events (ts, action, tool, detail) VALUES (4, 'allow', 'read_file', 'ok')")
            db.query("SELECT COUNT(*) FROM audit_events").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        }
    }
}
