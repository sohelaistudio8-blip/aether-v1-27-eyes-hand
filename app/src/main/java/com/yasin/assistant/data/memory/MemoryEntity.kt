package com.yasin.assistant.data.memory

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update

/** 1.17: one remembered fact. Saved only when Yasin asks or approves. */
@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fact: String,
    val source: String,
    val createdAt: Long,
    val updatedAt: Long,
    val enabled: Boolean = true
)

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY updatedAt DESC")
    suspend fun getAll(): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE enabled = 1 ORDER BY updatedAt DESC")
    suspend fun getEnabled(): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE enabled = 1 AND (fact LIKE '%' || :q || '%' OR source LIKE '%' || :q || '%') ORDER BY updatedAt DESC LIMIT 40")
    suspend fun search(q: String): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE id = :id")
    suspend fun get(id: Long): MemoryEntity?

    @Insert
    suspend fun insert(e: MemoryEntity): Long

    @Update
    suspend fun update(e: MemoryEntity)

    @Query("UPDATE memories SET fact = :fact, updatedAt = :now WHERE id = :id")
    suspend fun updateFact(id: Long, fact: String, now: Long)

    @Query("UPDATE memories SET enabled = :enabled, updatedAt = :now WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, now: Long)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM memories")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM memories")
    suspend fun count(): Int
}

@Database(entities = [MemoryEntity::class], version = 1, exportSchema = false)
abstract class MemoryDb : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao

    companion object {
        @Volatile
        private var INSTANCE: MemoryDb? = null

        fun get(context: Context): MemoryDb {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MemoryDb::class.java,
                    "aether_memory.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
