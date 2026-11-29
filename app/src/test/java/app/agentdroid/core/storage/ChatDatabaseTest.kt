package app.agentdroid.core.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
open class ChatDatabaseTest {

    private lateinit var db: ChatDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `session and messages roundtrip`() = runTest {
        val now = System.currentTimeMillis()
        val sessionId = db.sessionDao().insert(SessionEntity(title = "t", createdAt = now, updatedAt = now))
        db.messageDao().insert(MessageEntity(sessionId = sessionId, role = "user", text = "hi", createdAt = now))
        db.messageDao().insert(MessageEntity(sessionId = sessionId, role = "assistant", text = "hello", createdAt = now + 1, totalTokens = 42))

        val messages = db.messageDao().forSessionOnce(sessionId)
        assertEquals(listOf("user", "assistant"), messages.map { it.role })
        assertEquals(42L, messages[1].totalTokens)
    }

    @Test
    fun `messages are ordered by creation`() = runTest {
        val now = 1000L
        val sessionId = db.sessionDao().insert(SessionEntity(title = "t", createdAt = now, updatedAt = now))
        db.messageDao().insert(MessageEntity(sessionId = sessionId, role = "user", text = "second", createdAt = now + 10))
        db.messageDao().insert(MessageEntity(sessionId = sessionId, role = "user", text = "first", createdAt = now))

        assertEquals("first", db.messageDao().forSessionOnce(sessionId).first().text)
    }

    @Test
    fun `no session before first insert`() = runTest {
        assertNull(db.sessionDao().latestSessionOnce())
    }

    @Test
    fun `update preserves identity`() = runTest {
        val now = 1000L
        val sessionId = db.sessionDao().insert(SessionEntity(title = "t", createdAt = now, updatedAt = now))
        val id = db.messageDao().insert(MessageEntity(sessionId = sessionId, role = "assistant", text = "", createdAt = now))
        val entity = db.messageDao().forSessionOnce(sessionId).first()
        db.messageDao().update(entity.copy(text = "streamed!", totalTokens = 7))

        val updated = db.messageDao().forSessionOnce(sessionId).first()
        assertEquals(id, updated.id)
        assertEquals("streamed!", updated.text)
        assertEquals(7L, updated.totalTokens)
    }

    // -- Multi-session support (M7-lite) --------------------------------------

    @Test
    fun `sessions are listed newest-first`() = runTest {
        db.sessionDao().insert(SessionEntity(title = "old", createdAt = 1000, updatedAt = 1000))
        db.sessionDao().insert(SessionEntity(title = "new", createdAt = 2000, updatedAt = 2000))
        val sessions = db.sessionDao().all().first()
        assertEquals(listOf("new", "old"), sessions.map { it.title })
    }

    @Test
    fun `delete session removes its messages`() = runTest {
        val now = 1000L
        val sessionId = db.sessionDao().insert(SessionEntity(title = "t", createdAt = now, updatedAt = now))
        db.messageDao().insert(MessageEntity(sessionId = sessionId, role = "user", text = "x", createdAt = now))
        db.sessionDao().deleteMessagesOf(sessionId)
        db.sessionDao().deleteSession(sessionId)

        assertTrue(db.messageDao().forSessionOnce(sessionId).isEmpty())
        assertTrue(db.sessionDao().all().first().isEmpty())
    }

    @Test
    fun `deleting one session keeps the other intact`() = runTest {
        val a = db.sessionDao().insert(SessionEntity(title = "a", createdAt = 1, updatedAt = 1))
        val b = db.sessionDao().insert(SessionEntity(title = "b", createdAt = 2, updatedAt = 2))
        db.messageDao().insert(MessageEntity(sessionId = a, role = "user", text = "in-a", createdAt = 3))

        db.sessionDao().deleteMessagesOf(b)
        db.sessionDao().deleteSession(b)

        assertEquals(listOf("a"), db.sessionDao().all().first().map { it.title })
        assertEquals("in-a", db.messageDao().forSessionOnce(a).first().text)
    }

    @Test
    fun `rename updates title`() = runTest {
        val id = db.sessionDao().insert(SessionEntity(title = "New chat", createdAt = 1, updatedAt = 1))
        db.sessionDao().rename(id, "agent_test.txt")
        assertEquals("agent_test.txt", db.sessionDao().all().first().first().title)
    }
}
