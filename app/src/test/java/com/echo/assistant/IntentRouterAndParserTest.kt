package com.echo.assistant

import android.Manifest
import android.content.Context
import com.echo.assistant.data.device.DeviceContactsHelper
import com.echo.assistant.data.device.DeviceMediaGeoHelper
import com.echo.assistant.data.device.DeviceSystemHelper
import com.echo.assistant.data.local.dao.NoteDao
import com.echo.assistant.data.local.dao.RoutineDao
import com.echo.assistant.data.local.entity.NoteEntity
import com.echo.assistant.data.local.entity.RoutineEntity
import com.echo.assistant.data.remote.PublicApiClient
import com.echo.assistant.data.remote.SmartModeClient
import com.echo.assistant.data.remote.WeatherForecast
import com.echo.assistant.domain.model.AppLaunchTarget
import com.echo.assistant.domain.model.DeviceContact
import com.echo.assistant.domain.model.EchoSkill
import com.echo.assistant.domain.model.FuzzyMatcher
import com.echo.assistant.domain.model.RichCard
import com.echo.assistant.domain.model.SkillContext
import com.echo.assistant.domain.parser.IntentRouter
import com.echo.assistant.domain.parser.MultilingualTranslator
import com.echo.assistant.domain.skill.AlarmsTimersSkill
import com.echo.assistant.domain.skill.CallsMessagesSkill
import com.echo.assistant.domain.skill.KnowledgeMathSkill
import com.echo.assistant.domain.skill.NotesListsSkill
import com.echo.assistant.domain.skill.PhoneControlsSkill
import com.echo.assistant.domain.skill.SmartExtrasSkill
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IntentRouterAndParserTest {

    private lateinit var context: Context
    private lateinit var contactsHelper: DeviceContactsHelper
    private lateinit var systemHelper: DeviceSystemHelper
    private lateinit var mediaGeoHelper: DeviceMediaGeoHelper
    private lateinit var publicApi: PublicApiClient
    private lateinit var noteDao: NoteDao
    private lateinit var routineDao: RoutineDao
    private lateinit var smartModeClient: SmartModeClient
    private lateinit var multilingualTranslator: MultilingualTranslator
    private lateinit var router: IntentRouter

    private val defaultSkillContext = SkillContext(
        assistantName = "Echo",
        userName = "Alex",
        homeAddress = "221B Baker Street"
    )

    @Before
    fun setUp() {
        context = mockk(relaxed = true)
        contactsHelper = mockk(relaxed = true)
        systemHelper = mockk(relaxed = true)
        mediaGeoHelper = mockk(relaxed = true)
        publicApi = mockk(relaxed = true)
        noteDao = mockk(relaxed = true)
        routineDao = mockk(relaxed = true)
        smartModeClient = mockk(relaxed = true)
        multilingualTranslator = mockk(relaxed = true)

        coEvery { routineDao.getAllSync() } returns emptyList()
        coEvery { multilingualTranslator.translateToEnglish(any(), any()) } returns null

        val skills: Set<EchoSkill> = setOf(
            CallsMessagesSkill(contactsHelper),
            AlarmsTimersSkill(context),
            NotesListsSkill(noteDao),
            KnowledgeMathSkill(publicApi, mediaGeoHelper, multilingualTranslator),
            PhoneControlsSkill(systemHelper),
            SmartExtrasSkill(publicApi, mediaGeoHelper, systemHelper)
        )
        router = IntentRouter(skills, routineDao, smartModeClient, multilingualTranslator)
    }

    @Test
    fun `fuzzy matcher matches misspelled contact and app names`() {
        val contacts = listOf(
            DeviceContact(1L, "Sarah Jenkins", "555-0199"),
            DeviceContact(2L, "Mom", "555-0100")
        )
        val match = FuzzyMatcher.bestMatch("Sara Jenkns", contacts) { it.name }
        assertEquals("Sarah Jenkins", match?.name)

        val apps = listOf(
            AppLaunchTarget("Spotify", "com.spotify.music"),
            AppLaunchTarget("WhatsApp", "com.whatsapp")
        )
        val appMatch = FuzzyMatcher.bestMatch("Spotfy", apps) { it.label }
        assertEquals("com.spotify.music", appMatch?.packageName)
    }

    @Test
    fun `sms command asks for confirmation before sending`() = runTest {
        every { contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS) } returns true
        every { contactsHelper.hasPermission(Manifest.permission.SEND_SMS) } returns true
        every { contactsHelper.findContact("Mom") } returns DeviceContact(1L, "Mom", "555-0100")
        every { contactsHelper.sendSms("555-0100", "on my way") } returns true

        val result = router.route("Text Mom on my way", defaultSkillContext)
        assertNotNull(result.pendingConfirmation)
        assertTrue(result.spokenText.contains("Mom"))

        // Confirm with voice "yes"
        val confirmed = router.route("yes", defaultSkillContext, pendingConfirmation = result.pendingConfirmation)
        assertTrue(confirmed.success)
        assertTrue(confirmed.spokenText.contains("sent", ignoreCase = true))
    }

    @Test
    fun `call without target triggers follow-up question and completes on reply`() = runTest {
        every { contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS) } returns true
        every { contactsHelper.findContact("Mom") } returns DeviceContact(1L, "Mom", "555-0100")
        every { contactsHelper.placeCall("555-0100") } returns true

        val ask = router.route("Call", defaultSkillContext)
        assertNotNull(ask.pendingFollowUp)
        assertEquals("Who should I call?", ask.spokenText)

        val followUp = router.route("Mom", defaultSkillContext, pendingFollowUp = ask.pendingFollowUp)
        assertTrue(followUp.success)
        assertTrue(followUp.spokenText.contains("Calling Mom"))
    }

    @Test
    fun `tip and math calculation works offline`() = runTest {
        val tip = router.route("What's 18% tip on $64?", defaultSkillContext)
        assertTrue(tip.success)
        assertTrue(tip.spokenText.contains("11.52"))

        val sum = router.route("What is 25 * 4", defaultSkillContext)
        assertTrue(sum.success)
        assertTrue(sum.spokenText.contains("100"))
    }

    @Test
    fun `notes and lists skill creates list and adds item with undo`() = runTest {
        coEvery { noteDao.getAllSync() } returns listOf(
            NoteEntity(id = 42L, title = "Shopping List", content = "milk", isChecklist = true)
        )
        val res = router.route("Add eggs to my shopping list", defaultSkillContext)
        assertTrue(res.success)
        assertNotNull(res.undoAction)
        val card = res.richCard as? RichCard.NoteListCard
        assertNotNull(card)
        assertTrue(card!!.items.contains("eggs"))
    }

    @Test
    fun `weather skill uses open-meteo and returns WeatherCard`() = runTest {
        coEvery { publicApi.geocodeCity("Tokyo") } returns Result.success(Triple(35.67, 139.65, "Tokyo, Japan"))
        coEvery { publicApi.fetchWeather(35.67, 139.65, "Tokyo, Japan") } returns Result.success(
            WeatherForecast("Tokyo, Japan", 21.0, 0, "Clear sky", 23.0, 15.0, 10, 20, 22.0)
        )
        val res = router.route("What's the weather in Tokyo?", defaultSkillContext)
        assertTrue(res.success)
        assertTrue(res.richCard is RichCard.WeatherCard)
    }

    @Test
    fun `restart phone honestly explains Android restriction`() = runTest {
        val res = router.route("Restart phone", defaultSkillContext)
        assertFalse(res.success)
        assertTrue(res.spokenText.contains("cannot reboot", ignoreCase = true))
    }

    @Test
    fun `custom routine executes chained commands`() = runTest {
        coEvery { routineDao.getAllSync() } returns listOf(
            RoutineEntity(1L, "Morning", "good morning", "Tell me a fun fact||Flip a coin", true)
        )
        val res = router.route("Good morning", defaultSkillContext)
        assertTrue(res.success)
        assertTrue(res.displayText.contains("Custom Command: Morning"))
    }

    @Test
    fun `dictation and wave commands open Notes live transcription`() = runTest {
        val res = router.route("Open notes and start dictating", defaultSkillContext)
        assertTrue(res.success)
        assertTrue(res.openNotesDictation)

        val wave = router.route("Open wave and transcribe", defaultSkillContext)
        assertTrue(wave.success)
        assertTrue(wave.openNotesDictation)
    }

    @Test
    fun `open phone app and search contact and call dials directly`() = runTest {
        every { contactsHelper.hasPermission(Manifest.permission.READ_CONTACTS) } returns true
        every { contactsHelper.findContact("Enoch") } returns DeviceContact(9L, "Enoch", "555-0188")
        every { contactsHelper.placeCall("555-0188") } returns true

        val res = router.route("Open the phone app and search Enoch and call him", defaultSkillContext)
        assertTrue(res.success)
        assertTrue(res.spokenText.contains("Calling Enoch"))
    }

    @Test
    fun `unmatched command falls back to web search when smart mode is off`() = runTest {
        val res = router.route("Best sourdough hydration ratio", defaultSkillContext)
        assertTrue(res.success)
        assertTrue(res.richCard is RichCard.WebSearchCard)
    }
}
