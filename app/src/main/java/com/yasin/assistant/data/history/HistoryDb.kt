package com.yasin.assistant.data.history

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 1.19: chats, messages, agent tasks and lessons saved on the phone in Room. */

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "chat_msgs", indices = [Index("chatId")])
data class ChatMsgEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: String,
    val role: String,
    val text: String,
    val at: Long
)

@Entity(tableName = "agent_tasks")
data class AgentTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val agentId: String,
    val agentName: String,
    val summary: String,
    val at: Long
)

@Entity(tableName = "lessons")
data class LessonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val agentId: String,
    val text: String,
    val source: String,
    val at: Long
)

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putChat(c: ChatEntity)

    @Query("SELECT * FROM chats WHERE EXISTS(SELECT 1 FROM chat_msgs m WHERE m.chatId = chats.id) ORDER BY updatedAt DESC")
    suspend fun chats(): List<ChatEntity>

    @Query("SELECT * FROM chats ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latestChat(): ChatEntity?

    @Query("DELETE FROM chats WHERE id = :id")
    suspend fun deleteChat(id: String)

    @Query("SELECT id FROM chats")
    suspend fun allChatIds(): List<String>

    @Query("DELETE FROM chats")
    suspend fun clearAllChats()

    @Query("SELECT * FROM chat_msgs WHERE chatId = :chatId ORDER BY id ASC")
    suspend fun messages(chatId: String): List<ChatMsgEntity>

    @Insert
    suspend fun addMessages(list: List<ChatMsgEntity>)

    @Query("DELETE FROM chat_msgs WHERE chatId = :chatId")
    suspend fun clearMessages(chatId: String)

    @Insert
    suspend fun addAgentTask(t: AgentTaskEntity)

    @Query("SELECT * FROM agent_tasks ORDER BY id DESC LIMIT 60")
    suspend fun agentTasks(): List<AgentTaskEntity>

    @Insert
    suspend fun addLesson(l: LessonEntity)

    @Query("SELECT * FROM lessons ORDER BY id ASC")
    suspend fun lessons(): List<LessonEntity>

    @Query("DELETE FROM lessons WHERE id = :id")
    suspend fun deleteLesson(id: Long)

    @Query("DELETE FROM lessons")
    suspend fun clearLessons()

    // Whole-table access for backup and restore.
    @Query("SELECT * FROM chats")
    suspend fun everyChat(): List<ChatEntity>

    @Query("SELECT * FROM chat_msgs ORDER BY id ASC")
    suspend fun everyMessage(): List<ChatMsgEntity>

    @Query("SELECT * FROM agent_tasks ORDER BY id ASC")
    suspend fun everyAgentTask(): List<AgentTaskEntity>

    @Query("DELETE FROM chat_msgs")
    suspend fun clearEveryMessage()

    @Query("DELETE FROM agent_tasks")
    suspend fun clearAgentTasks()
}

@Database(
    entities = [ChatEntity::class, ChatMsgEntity::class, AgentTaskEntity::class, LessonEntity::class],
    version = 1,
    exportSchema = false
)
abstract class HistoryDb : RoomDatabase() {
    abstract fun dao(): HistoryDao

    companion object {
        @Volatile
        private var INSTANCE: HistoryDb? = null

        fun get(context: Context): HistoryDb {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, HistoryDb::class.java, "aether_history.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

/** Small wrapper so the ViewModel, tools and workers share one path to the Room data. */
class HistoryRepo(context: Context) {
    private val db = HistoryDb.get(context)
    private val dao = db.dao()

    suspend fun chats(): List<ChatEntity> = withContext(Dispatchers.IO) { dao.chats() }
    suspend fun createChat(id: String, title: String, at: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) { dao.putChat(ChatEntity(id, title, at, at)) }
    }
    suspend fun touchChat(id: String, title: String, at: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            // Keep the original createdAt when the chat already exists.
            val old = dao.latestChat()?.takeIf { it.id == id }
            dao.putChat(ChatEntity(id, title, old?.createdAt ?: at, at))
        }
    }
    suspend fun replaceMessages(chatId: String, items: List<Pair<String, String>>) {
        withContext(Dispatchers.IO) {
            // 1.19.1: one transaction, so a crash mid-save never leaves the chat empty.
            db.withTransaction {
                dao.clearMessages(chatId)
                if (items.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    dao.addMessages(items.mapIndexed { i, p -> ChatMsgEntity(0, chatId, p.first, p.second, now + i) })
                }
            }
        }
    }
    suspend fun messages(chatId: String): List<ChatMsgEntity> = withContext(Dispatchers.IO) { dao.messages(chatId) }
    suspend fun deleteChat(id: String) {
        withContext(Dispatchers.IO) { dao.deleteChat(id); dao.clearMessages(id) }
    }
    /** 1.19.1: clear all chats and messages (used before importing a restored chat.json). */
    suspend fun clearAllChats() {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                for (c in dao.allChatIds()) dao.clearMessages(c)
                dao.clearAllChats()
            }
        }
    }
    suspend fun snapshot(): com.yasin.assistant.data.BackupTables.History = withContext(Dispatchers.IO) {
        db.withTransaction {
            com.yasin.assistant.data.BackupTables.History(dao.everyChat(), dao.everyMessage(), dao.everyAgentTask(), dao.lessons())
        }
    }
    /** All or nothing: a failure rolls back and keeps the current history. */
    suspend fun replaceAll(h: com.yasin.assistant.data.BackupTables.History) {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                dao.clearEveryMessage()
                dao.clearAllChats()
                dao.clearAgentTasks()
                dao.clearLessons()
                h.chats.forEach { dao.putChat(it) }
                dao.addMessages(h.messages)
                h.tasks.forEach { dao.addAgentTask(it) }
                h.lessons.forEach { dao.addLesson(it) }
            }
        }
    }
    suspend fun addAgentTask(agentId: String, agentName: String, summary: String) {
        withContext(Dispatchers.IO) { dao.addAgentTask(AgentTaskEntity(0, agentId, agentName, summary.take(400), System.currentTimeMillis())) }
    }
    suspend fun agentTasks(): List<AgentTaskEntity> = withContext(Dispatchers.IO) { dao.agentTasks() }

    suspend fun addLesson(agentId: String, text: String, source: String) {
        withContext(Dispatchers.IO) { dao.addLesson(LessonEntity(0, agentId, text, source, System.currentTimeMillis())) }
    }
    suspend fun lessons(): List<LessonEntity> = withContext(Dispatchers.IO) { dao.lessons() }
    suspend fun deleteLesson(id: Long) { withContext(Dispatchers.IO) { dao.deleteLesson(id) } }
    suspend fun clearLessons() { withContext(Dispatchers.IO) { dao.clearLessons() } }
}
