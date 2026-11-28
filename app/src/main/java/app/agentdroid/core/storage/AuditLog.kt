package app.agentdroid.core.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Audit trail: every permission decision and tool execution.
 * Append-only from the platform side; the model cannot write here.
 */
@Entity(tableName = "audit_events")
data class AuditEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    /** GRANT_SET | EXECUTED | DENIED | TOOL_REQUESTED | TREE_GRANTED | TREE_REVOKED | CANCELLED */
    val action: String,
    val tool: String,
    val detail: String,
)

@Dao
interface AuditDao {
    @Insert
    suspend fun insert(event: AuditEvent)

    @Query("SELECT * FROM audit_events ORDER BY ts DESC, id DESC LIMIT 200")
    fun recent(): Flow<List<AuditEvent>>

    @Query("DELETE FROM audit_events")
    suspend fun clear()
}

/** Thin wrapper: fire-and-forget audit writes from the ToolHost path. */
class AuditLog(private val dao: AuditDao) {

    /** Append on a background scope; audit failures must not break execution. */
    fun append(action: String, tool: String, detail: String) {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                dao.insert(AuditEvent(ts = System.currentTimeMillis(), action = action, tool = tool, detail = detail))
            }
        }
    }
}
