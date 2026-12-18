package com.bydassistantng.gemini

import com.bydassistantng.data.ArabicDialect
import com.bydassistantng.data.AssistantLanguage
import com.bydassistantng.vehicle.SunroofTool
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantSetupTest {
    // The same settings the Live client encodes with.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private fun names(tools: List<GeminiTool>) = tools.flatMap { it.functionDeclarations.orEmpty() }.map { it.name }

    @Test
    fun navigationAppsAndMediaAreAlwaysOffered() {
        val names = names(assistantTools(vehicleControlEnabled = false, conversation = true))
        assertTrue(names.containsAll(listOf("navigate_to", "open_app", "media_control", "end_conversation")))
        assertFalse(names.any { it == "fridge" || it == "window" || it == "seat" })
    }

    @Test
    fun plainAndroidCommandsAreOfferedWithoutTheCarLinkButCarCommandsAreNot() {
        val off = names(assistantTools(vehicleControlEnabled = false, conversation = true))
        // The media volume is a plain Android call: offered (to set and to read) whatever the switch says.
        assertTrue("audio" in off)
        assertTrue("get_volume" in off)
        // Everything that reaches the car's systems is not declared at all: no family but audio, and only the volume in it.
        assertFalse(off.any { it == "seat" || it == "ac" || it == "dashcam" || it == "window" })
        val audio = assistantTools(vehicleControlEnabled = false, conversation = true)
            .flatMap { it.functionDeclarations.orEmpty() }.single { it.name == "audio" }
        assertEquals(setOf("value"), audio.parameters?.properties?.keys)
        assertFalse(audio.description.contains("mediaMute"))
        assertFalse("read_car" in off)
        assertFalse("passenger_screen" in off)
        val on = names(assistantTools(vehicleControlEnabled = true, conversation = true))
        assertTrue(listOf("audio", "read_car", "passenger_screen", "seat", "ac", "window", "dashcam").all { it in on })
        // No flat per-command function is left.
        assertFalse(on.any { it.contains('_') && it.substringBefore('_') in setOf("seat", "ac", "window", "audio", "fridge", "dashcam") })
    }

    @Test
    fun theSunroofIsAlwaysDeclaredOnceAndOnlyRefuses() {
        for (armed in listOf(true, false)) {
            val declarations = assistantTools(vehicleControlEnabled = armed, conversation = true).flatMap { it.functionDeclarations.orEmpty() }
            val sunroof = declarations.single { it.name == "sunroof" }
            assertTrue(sunroof.description, "not supported" in sunroof.description && "Never move the sunshade" in sunroof.description)
            // No parameter to send: there is nothing to do with it.
            assertEquals(null, sunroof.parameters)
        }
        val answer = SunroofTool.answer().toString()
        assertTrue(answer, "\"blocked\"" in answer && "safety" in answer && "not supported" in answer)
    }

    @Test
    fun theThreeSensorReadersAreOneToolAndTheOldNamesAreGone() {
        val on = names(assistantTools(vehicleControlEnabled = true, conversation = true))
        assertEquals(1, on.count { it == "read_car" })
        for (old in listOf("get_tyre_pressure", "get_outside_temperature", "get_air_quality")) assertFalse(old, old in on)
    }

    @Test
    fun vehicleCommandsOnlyWhenArmed() {
        assertTrue("fridge" in names(assistantTools(vehicleControlEnabled = true)))
    }

    @Test
    fun speakingOutsideNeedsABuildThatCanDoItAndArmedVehicleControl() {
        val tool = "speak_outside"
        // Never in a build without an exterior speaker, armed or not.
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true)))
        // Not without vehicle control armed, even where the build has it.
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = false, conversation = true, exteriorSpeaker = true)))
        // Not in a one-shot request, which has no way to play a spoken reply there.
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = false, exteriorSpeaker = true)))
        assertTrue(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true, exteriorSpeaker = true)))
    }

    @Test
    fun soundEffectsAreOfferedOnlyWithTheSpeakerAndTheirOwnList() {
        val tool = "play_sound_outside"
        val effects = listOf(com.bydassistantng.audio.SoundEffect("doorbell", "a ding-dong"))
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true, exteriorSpeaker = true)))
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true, soundEffects = effects)))
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = false, conversation = true, exteriorSpeaker = true, soundEffects = effects)))
        assertTrue(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true, exteriorSpeaker = true, soundEffects = effects)))
    }

    @Test
    fun driveModeRequestsAreNeverOfferedByDefault_likeEngineCommands() {
        val tool = "set_drive_mode"
        // Hard-disabled by default at every call site, even if a caller still passes the experimental flag.
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true)))
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = false, conversation = true, driveModes = true)))
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = false, driveModes = true)))
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true, driveModes = true)))
    }

    @Test
    fun theClusterScreenNeedsItsSwitchAndArmedVehicleControlInAConversation() {
        val tool = "cluster_screen"
        // Never without its switch, armed or not.
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true)))
        // Not without vehicle control armed.
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = false, conversation = true, clusterScreen = true)))
        // Not in a one-shot request.
        assertFalse(tool in names(assistantTools(vehicleControlEnabled = true, conversation = false, clusterScreen = true)))
        assertTrue(tool in names(assistantTools(vehicleControlEnabled = true, conversation = true, clusterScreen = true)))
    }

    @Test
    fun webSearchIsAFunctionToolOnlyWhenOn() {
        assertTrue(names(assistantTools(false, webSearch = false)).none { it == WebSearchTool.FUNCTION_NAME })
        assertTrue(assistantTools(false, webSearch = false).none { it.googleSearch != null })
        val withSearch = assistantTools(false, webSearch = true)
        assertEquals(1, names(withSearch).count { it == WebSearchTool.FUNCTION_NAME })
        // The old server-side Google Search grounding tool is no longer offered.
        assertTrue(withSearch.none { it.googleSearch != null })
    }

    @Test
    fun theSearchToolIsAFunctionDeclarationAndGoogleSearchIsNotUsed() {
        val tools = assistantTools(false, webSearch = true)
        val setup = LiveClientSetupMessage(LiveSetup(model = "models/m", generationConfig = LiveGenerationConfig(listOf("AUDIO")), tools = tools))
        val text = json.encodeToString(LiveClientSetupMessage.serializer(), setup)
        assertTrue(text, text.contains("\"name\":\"web_search\""))
        assertFalse(text, text.contains("googleSearch"))
    }

    @Test
    fun theVoiceIsSentOnlyWhenChosen() {
        fun encode(config: LiveGenerationConfig) = json.encodeToString(LiveGenerationConfig.serializer(), config)
        assertFalse(encode(LiveGenerationConfig(listOf("AUDIO"))).contains("speechConfig"))
        val withVoice = encode(LiveGenerationConfig(listOf("AUDIO"), LiveSpeechConfig(LiveVoiceConfig(LivePrebuiltVoiceConfig("Kore")))))
        assertTrue(withVoice, withVoice.contains("\"speechConfig\":{\"voiceConfig\":{\"prebuiltVoiceConfig\":{\"voiceName\":\"Kore\"}}}"))
    }

    @Test
    fun theDialectIsOnlyMentionedWhenItCanMatter() {
        val gulf = voiceAssistantSystemPrompt(AssistantLanguage.AUTO, dialect = ArabicDialect.GULF)
        assertTrue(gulf, gulf.contains("speak Gulf Arabic"))
        assertFalse(voiceAssistantSystemPrompt(AssistantLanguage.AUTO, dialect = ArabicDialect.MATCH).contains("dialect —"))
        // A fixed-English assistant never speaks Arabic, so telling it which would only be noise.
        assertFalse(voiceAssistantSystemPrompt(AssistantLanguage.ENGLISH, dialect = ArabicDialect.GULF).contains("Gulf Arabic"))
    }

    @Test
    fun theAssistantIsToldWhereTheNavigationAppIsChosenInsteadOfRememberingOne() {
        val path = "Settings > Car > Navigation app"
        val told = voiceAssistantSystemPrompt(AssistantLanguage.AUTO, conversation = true, navigationAppPath = path)
        assertTrue(told.contains("is chosen by the user in $path"))
        assertTrue(told.contains("do not call remember for it"))
        // Without a path (the debug model check), nothing is said about it.
        assertFalse(voiceAssistantSystemPrompt(AssistantLanguage.AUTO, conversation = true).contains("is chosen by the user in"))
    }

    @Test
    fun favoritePlacesAreOfferedByNameAndSavingThePlaceIsAlwaysOffered() {
        val none = assistantTools(vehicleControlEnabled = false, conversation = true)
        assertTrue("save_place" in names(none))
        assertTrue(names(assistantTools(vehicleControlEnabled = false)).contains("save_place"))
        val navigation = { tools: List<GeminiTool> -> tools.flatMap { it.functionDeclarations.orEmpty() }.single { it.name == "navigate_to" } }
        assertNull(navigation(none).parameters?.properties?.get("saved_place"))
        val some = assistantTools(vehicleControlEnabled = false, conversation = true, favoritePlaces = listOf("Home", "Work"))
        assertEquals(listOf("Home", "Work"), navigation(some).parameters?.properties?.get("saved_place")?.enum)
    }

    @Test
    fun theAssistantIsToldFavoritePlacesGoByNameOnly() {
        val path = "Settings > Car > Favorite places"
        val told = voiceAssistantSystemPrompt(AssistantLanguage.AUTO, conversation = true, favoritePlacesPath = path)
        assertTrue(told.contains("never ask for or say its address"))
        assertTrue(told.contains("rather than an address remembered about the user"))
        assertTrue(told.contains("call save_place"))
        assertTrue(told.contains("or in $path."))
        assertFalse(voiceAssistantSystemPrompt(AssistantLanguage.AUTO, conversation = true).contains("favorite places"))
    }

    @Test
    fun searchGuidanceIsOnlyGivenWhenSearchIsOn() {
        val on = voiceAssistantSystemPrompt(AssistantLanguage.AUTO, webSearch = true)
        assertTrue(on, on.contains("web_search"))
        assertTrue(on, on.contains("Baidu"))
        assertFalse(on, on.contains("Google Search"))
        assertFalse(voiceAssistantSystemPrompt(AssistantLanguage.AUTO, webSearch = false).contains("web_search"))
    }

    @Test
    fun aProtocolWithoutToolsGetsOnlyConversationalInstructions() {
        val prompt = voiceAssistantSystemPrompt(AssistantLanguage.CHINESE, conversation = true, webSearch = true, toolsAvailable = false)
        assertTrue(prompt, prompt.contains("Keep replies short"))
        assertTrue(prompt, prompt.contains("Always reply in Chinese"))
        assertFalse(prompt, prompt.contains("navigate_to"))
        assertFalse(prompt, prompt.contains("open_app"))
        assertFalse(prompt, prompt.contains("web_search"))
    }

    @Test
    fun thePromptTellsTheModelWhatTheUserSpeaksAndAsksAbout() {
        val prompt = voiceAssistantSystemPrompt(AssistantLanguage.AUTO)
        assertTrue(prompt.contains("in any dialect"))
        assertTrue(prompt.contains("massage"))
        assertTrue(prompt.contains("open_app") && prompt.contains("media_control"))
    }

    @Test
    fun aFixedReplyLanguageIsSaidAsAFirmRuleAtTheStartAndAgainAtTheEnd() {
        for ((language, name) in listOf(AssistantLanguage.ARABIC to "Arabic", AssistantLanguage.ENGLISH to "English", AssistantLanguage.RUSSIAN to "Russian", AssistantLanguage.POLISH to "Polish", AssistantLanguage.INDONESIAN to "Indonesian", AssistantLanguage.CHINESE to "Chinese")) {
            val prompt = voiceAssistantSystemPrompt(language, conversation = true)
            assertTrue(prompt.contains("Always reply in $name."))
            assertTrue(prompt.endsWith("ask the user in $name to say it again."))
            val shortPrompt = voiceAssistantSystemPrompt(language, conversation = false)
            assertTrue(shortPrompt.contains("every reply is in $name"))
        }
        val auto = voiceAssistantSystemPrompt(AssistantLanguage.AUTO, conversation = true)
        assertFalse(auto.contains("Always reply in"))
        assertFalse(auto.contains("Remember: every reply"))
    }

    @Test
    fun aReplyInTheWrongLanguageIsRecognisedByItsLetters() {
        assertEquals(true, ReplyLanguage.matches(AssistantLanguage.ARABIC, "تمام، فتحت النافذة. BYD"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.ARABIC, "Son las nueve y nueve minutos de la noche"))
        assertEquals(true, ReplyLanguage.matches(AssistantLanguage.ENGLISH, "It is nine past one, my friend."))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.ENGLISH, "الساعة الآن واحدة"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.ENGLISH, "Son las nueve, cielo ¿sí?"))
        assertNull(ReplyLanguage.matches(AssistantLanguage.AUTO, "anything at all"))
        assertNull(ReplyLanguage.matches(AssistantLanguage.ARABIC, "..."))
    }

    @Test
    fun aRussianReplyIsRecognisedByItsLetters() {
        assertEquals(true, ReplyLanguage.matches(AssistantLanguage.RUSSIAN, "Хорошо, окно открыто. BYD"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.RUSSIAN, "Okay, the window is open."))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.RUSSIAN, "تمام، فتحت النافذة"))
        // Russian is not English, and not Arabic.
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.ENGLISH, "Сейчас час дня"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.ARABIC, "Сейчас час дня"))
        assertNull(ReplyLanguage.matches(AssistantLanguage.RUSSIAN, "..."))
    }

    @Test
    fun anIndonesianReplyIsOnlyRuledOutByAnotherScript() {
        assertEquals(true, ReplyLanguage.matches(AssistantLanguage.INDONESIAN, "Baik, jendela pengemudi sudah dibuka."))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.INDONESIAN, "Хорошо, окно открыто"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.INDONESIAN, "تمام، فتحت النافذة"))
        assertNull(ReplyLanguage.matches(AssistantLanguage.INDONESIAN, "..."))
    }

    @Test
    fun indonesianIsAskedToSoundNaturalOnlyWhenTheAssistantMaySpeakIt() {
        for (language in listOf(AssistantLanguage.AUTO, AssistantLanguage.INDONESIAN)) {
            val prompt = voiceAssistantSystemPrompt(language)
            assertTrue(prompt, prompt.contains("natural, everyday Bahasa Indonesia"))
        }
        for (language in listOf(AssistantLanguage.ENGLISH, AssistantLanguage.ARABIC, AssistantLanguage.RUSSIAN, AssistantLanguage.POLISH, AssistantLanguage.CHINESE)) {
            assertTrue(!voiceAssistantSystemPrompt(language).contains("Bahasa Indonesia"))
        }
    }

    @Test
    fun aChineseReplyIsRecognisedByItsCharacters() {
        assertEquals(true, ReplyLanguage.matches(AssistantLanguage.CHINESE, "好的，车窗已经打开。BYD"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.CHINESE, "Okay, the window is open."))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.CHINESE, "Хорошо, окно открыто"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.ENGLISH, "好的，车窗已经打开"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.POLISH, "好的，车窗已经打开"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.INDONESIAN, "好的，车窗已经打开"))
        assertNull(ReplyLanguage.matches(AssistantLanguage.CHINESE, "..."))
    }

    @Test
    fun aPolishReplyIsOnlyRuledOutByAnotherScript() {
        assertEquals(true, ReplyLanguage.matches(AssistantLanguage.POLISH, "Dobrze, okno jest otwarte. BYD"))
        // A short Polish reply may have no accented letter at all, so Latin text is never proved wrong.
        assertEquals(true, ReplyLanguage.matches(AssistantLanguage.POLISH, "Dobrze."))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.POLISH, "Хорошо, окно открыто"))
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.POLISH, "تمام، فتحت النافذة"))
        // Polish is not English: its accented letters show.
        assertEquals(false, ReplyLanguage.matches(AssistantLanguage.ENGLISH, "Zamknąłem okno"))
        assertNull(ReplyLanguage.matches(AssistantLanguage.POLISH, "..."))
    }

    @Test
    fun theAutomaticLanguageNamesRussianAmongTheOnesItFollows() {
        val auto = voiceAssistantSystemPrompt(AssistantLanguage.AUTO)
        assertTrue(auto, auto.contains("English, Arabic, Russian, Polish, Indonesian or Chinese"))
        assertTrue(auto, auto.contains("speaks Arabic (in any dialect), Russian, Polish, Indonesian, English and Chinese"))
    }

    @Test
    fun aFixedRussianAssistantIsNotToldWhichArabicToSpeak() {
        val russian = voiceAssistantSystemPrompt(AssistantLanguage.RUSSIAN, dialect = ArabicDialect.GULF)
        assertFalse(russian.contains("Gulf Arabic"))
    }

    @Test
    fun theMusicLineIsInThePromptOnlyWhenAskedFor() {
        val off = voiceAssistantSystemPrompt(AssistantLanguage.AUTO, conversation = true)
        val on = voiceAssistantSystemPrompt(AssistantLanguage.AUTO, conversation = true, musicHint = true)
        assertFalse(off.contains("Music may be playing"))
        assertTrue(on.contains("Music may be playing in the car"))
        assertTrue(on.contains("Sung words and other music are not the driver speaking to you"))
        assertTrue(on.contains("answer only when a person speaks to you"))
    }
}
