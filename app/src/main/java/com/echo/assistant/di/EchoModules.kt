package com.echo.assistant.di

import android.content.Context
import androidx.room.Room
import com.echo.assistant.data.local.EchoDatabase
import com.echo.assistant.data.local.dao.HistoryDao
import com.echo.assistant.data.local.dao.NoteDao
import com.echo.assistant.data.local.dao.ReminderDao
import com.echo.assistant.data.local.dao.RoutineDao
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.skill.AlarmsTimersSkill
import com.echo.assistant.domain.skill.CalendarRemindersSkill
import com.echo.assistant.domain.skill.CallsMessagesSkill
import com.echo.assistant.domain.skill.ContactsSkill
import com.echo.assistant.domain.skill.KnowledgeMathSkill
import com.echo.assistant.domain.skill.MediaSkill
import com.echo.assistant.domain.skill.NavigationPlacesSkill
import com.echo.assistant.domain.skill.NotesListsSkill
import com.echo.assistant.domain.skill.PhoneControlsSkill
import com.echo.assistant.domain.skill.PhotosFilesSkill
import com.echo.assistant.domain.skill.SmartExtrasSkill
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): EchoDatabase {
        return Room.databaseBuilder(
            context,
            EchoDatabase::class.java,
            "echo_assistant.db"
        ).fallbackToDestructiveMigration().build()
    }

    @Provides
    fun provideNoteDao(db: EchoDatabase): NoteDao = db.noteDao()

    @Provides
    fun provideRoutineDao(db: EchoDatabase): RoutineDao = db.routineDao()

    @Provides
    fun provideHistoryDao(db: EchoDatabase): HistoryDao = db.historyDao()

    @Provides
    fun provideReminderDao(db: EchoDatabase): ReminderDao = db.reminderDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SkillsModule {

    @Binds @IntoSet
    abstract fun bindCallsMessages(impl: CallsMessagesSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindContacts(impl: ContactsSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindAlarmsTimers(impl: AlarmsTimersSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindCalendarReminders(impl: CalendarRemindersSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindNotesLists(impl: NotesListsSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindMedia(impl: MediaSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindNavigationPlaces(impl: NavigationPlacesSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindKnowledgeMath(impl: KnowledgeMathSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindPhotosFiles(impl: PhotosFilesSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindPhoneControls(impl: PhoneControlsSkill): EchoSkill

    @Binds @IntoSet
    abstract fun bindSmartExtras(impl: SmartExtrasSkill): EchoSkill
}
