package app.storm.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** SYNC-SPEC.md "Local store": records(collection, id, json, server_known). */
@Entity(tableName = "records", primaryKeys = ["collection", "id"])
data class RecordEntity(
    val collection: String,
    val id: String,
    val json: String,
    val serverKnown: Boolean,
)

/** outbox(seq, collection, record_id, payload, file_path, attempts, last_error) */
@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val collection: String,
    val recordId: String,
    val payload: String,
    val filePath: String?,
    val attempts: Int,
    val lastError: String?,
)

@Entity(tableName = "meta")
data class MetaEntity(@PrimaryKey val key: String, val value: String)

@Dao
interface StormDao {
    @Query("SELECT * FROM records WHERE collection = :collection AND id = :id")
    suspend fun record(collection: String, id: String): RecordEntity?

    @Upsert
    suspend fun putRecord(record: RecordEntity)

    @Query("DELETE FROM records WHERE collection = :collection AND id = :id")
    suspend fun removeRecord(collection: String, id: String)

    @Query("SELECT * FROM records WHERE collection = :collection")
    fun observe(collection: String): Flow<List<RecordEntity>>

    @Insert
    suspend fun insertOutbox(op: OutboxEntity): Long

    @Query("SELECT * FROM outbox ORDER BY seq")
    suspend fun outbox(): List<OutboxEntity>

    @Query("SELECT * FROM outbox ORDER BY seq")
    fun observeOutbox(): Flow<List<OutboxEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM outbox WHERE seq = :seq)")
    suspend fun outboxExists(seq: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM outbox WHERE collection = :collection AND recordId = :id)")
    suspend fun hasOutbox(collection: String, id: String): Boolean

    @Query("DELETE FROM outbox WHERE seq = :seq")
    suspend fun removeOutbox(seq: Long)

    @Query("DELETE FROM outbox WHERE collection = :collection AND recordId = :id")
    suspend fun removeOutboxFor(collection: String, id: String)

    @Query("UPDATE outbox SET attempts = :attempts, lastError = :error WHERE seq = :seq")
    suspend fun markAttempt(seq: Long, attempts: Int, error: String?)

    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun meta(key: String): String?

    @Upsert
    suspend fun putMeta(meta: MetaEntity)

    @Query("DELETE FROM meta WHERE `key` = :key")
    suspend fun removeMeta(key: String)
}

@Database(entities = [RecordEntity::class, OutboxEntity::class, MetaEntity::class], version = 1, exportSchema = false)
abstract class StormDatabase : RoomDatabase() {
    abstract fun dao(): StormDao

    companion object {
        fun open(context: Context): StormDatabase =
            Room.databaseBuilder(context, StormDatabase::class.java, "storm.db").build()
    }
}
