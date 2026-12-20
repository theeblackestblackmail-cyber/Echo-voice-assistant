package com.echo.assistant.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.echo.assistant.data.local.dao.HistoryDao
import com.echo.assistant.data.local.dao.NoteDao
import com.echo.assistant.data.local.dao.ReminderDao
import com.echo.assistant.data.local.dao.RoutineDao
import com.echo.assistant.data.local.entity.HistoryEntity
import com.echo.assistant.data.local.entity.NoteEntity
import com.echo.assistant.data.local.entity.ReminderEntity
import com.echo.assistant.data.local.entity.RoutineEntity

@Database(
    entities = [
        NoteEntity::class,
        RoutineEntity::class,
        HistoryEntity::class,
        ReminderEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class EchoDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun routineDao(): RoutineDao
    abstract fun historyDao(): HistoryDao
    abstract fun reminderDao(): ReminderDao
}
