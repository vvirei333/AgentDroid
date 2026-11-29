package app.agentdroid

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.agentdroid.core.storage.AuditEvent
import app.agentdroid.core.storage.ChatDatabase
import app.agentdroid.core.storage.MessageEntity
import app.agentdroid.core.storage.SessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android SQLite (not Robolectric): exercises the Room schema shipped in the APK. */
@RunWith(AndroidJUnit4::class)
class DatabaseInstrumentedTest {

    private lateinit var db: ChatDatabase

    @Before
    fun openDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDatabase() {
        db.close()
    }

    @Test
    fun sessionAndMessagesRoundTrip() = runBlocking {
        val sessions = db.sessionDao()
        val messages = db.messageDao()
        val id = sessions.insert(
            SessionEntity(title = "instrumented", createdAt = 1_000L, updatedAt = 1_000L),
        )
        assertEquals("instrumented", sessions.byId(id)?.title)
        assertEquals(id, sessions.latestSessionOnce()?.id)

        messages.insert(MessageEntity(sessionId = id, role = "user", text = "hi", createdAt = 1_100L))
        messages.insert(
            MessageEntity(
                sessionId = id,
                role = "assistant",
                text = "hello",
                createdAt = 1_200L,
                totalTokens = 42L,
            ),
        )

        val stored = messages.forSessionOnce(id)
        assertEquals(listOf("user", "assistant"), stored.map { it.role })
        assertEquals(listOf("hi", "hello"), stored.map { it.text })
        assertEquals(42L, stored[1].totalTokens)

        sessions.touch(id, 2_000L)
        assertEquals(2_000L, sessions.byId(id)?.updatedAt)
        sessions.rename(id, "renamed")
        assertEquals("renamed", sessions.byId(id)?.title)
        assertEquals(id, sessions.all().first().single().id)

        sessions.deleteMessagesOf(id)
        sessions.deleteSession(id)
        assertTrue(messages.forSessionOnce(id).isEmpty())
        assertNull(sessions.byId(id))
    }

    @Test
    fun auditTrailIsNewestFirst() = runBlocking {
        val dao = db.auditDao()
        dao.insert(AuditEvent(ts = 100L, action = "EXECUTED", tool = "fs_read", detail = "a"))
        dao.insert(AuditEvent(ts = 300L, action = "DENIED", tool = "fs_tree", detail = "b"))
        dao.insert(AuditEvent(ts = 200L, action = "TOOL_REQUESTED", tool = "screen_tap", detail = "c"))

        val recent = dao.recent().first()
        assertEquals(listOf(300L, 200L, 100L), recent.map { it.ts })
        assertEquals("DENIED", recent.first().action)

        dao.clear()
        assertTrue(dao.recent().first().isEmpty())
    }
}
