package dev.heartline.app

import dev.heartline.app.capture.CoachUi
import dev.heartline.app.capture.LoggedSet
import dev.heartline.app.health.FriendMark
import dev.heartline.app.health.Friends
import dev.heartline.app.health.HealthAgeWeek
import dev.heartline.app.watch.MenuAppUi
import dev.heartline.app.watch.VibrationUi
import dev.heartline.app.watch.WatchLogSource
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import dev.heartline.analytics.GaitSummary
import dev.heartline.analytics.HealthAge
import dev.heartline.analytics.LapSummary
import dev.heartline.analytics.LiveCheck
import dev.heartline.analytics.Nap
import dev.heartline.analytics.RideSummary
import dev.heartline.analytics.SleepMovement
import dev.heartline.analytics.WorkoutVo2
import dev.heartline.protocol.WatchFaceList
import dev.heartline.service.phone.AgpsStatus
import dev.heartline.service.assistant.AlexaSettings
import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceStoreState
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.FaceTheme
import dev.heartline.service.assistant.ClaudeAsk
import dev.heartline.service.assistant.InsightAttempt
import dev.heartline.service.assistant.InsightReport
import dev.heartline.service.assistant.InsightsPreview
import dev.heartline.service.assistant.InsightsSettings
import dev.heartline.service.faces.OtherFace
import dev.heartline.service.faces.PictureTime
import dev.heartline.service.ScreenPart
import dev.heartline.service.ScreenShareState
import dev.heartline.service.faces.StoreFace
import dev.heartline.service.assistant.TurnRecord
import dev.heartline.service.faces.WatchFaceStatus
import dev.heartline.service.ai.AiAttempt
import dev.heartline.service.ai.AiCatalog
import dev.heartline.service.ai.AiSection
import dev.heartline.service.ai.AiSetup
import dev.heartline.service.ai.ModelRef
import dev.heartline.service.ai.ProviderKind
import dev.heartline.service.ai.SectionSetup
import dev.heartline.ui.theme.ThemeMode
import java.io.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Everything the screens can see and do. The real implementation wires the BLE service, the database and the
 * analytics together; [DemoController] fakes it so the UI can be built and checked without a watch.
 */
interface HeartlineController {
    val connection: StateFlow<ConnectionUi>
    val battery: StateFlow<BatteryUi?>
    val device: StateFlow<DeviceUi?>
    val liveHr: StateFlow<LiveHrUi>
    val steps: StateFlow<StepsUi?>
    val sync: StateFlow<SyncUi>
    val today: StateFlow<TodayUi?>
    val trends: StateFlow<TrendsUi?>
    val checks: StateFlow<List<CheckUi>>
    val checkRun: StateFlow<CheckRunUi?>
    /** What the heart check recording now (started here or automatic) has found so far, about once a second. */
    val liveCheck: StateFlow<LiveCheck?>
    val sensors: StateFlow<SensorsUi>
    val recordings: StateFlow<List<RecordingUi>>
    val watchSettings: StateFlow<List<WatchSettingUi>>
    val events: StateFlow<List<EventUi>>
    val prefs: StateFlow<PrefsUi>
    /** Overnight HRV: settings, what it is doing now, and recent samples. */
    val overnight: StateFlow<OvernightUi>
    /** An automatic heart check recording right now (overnight or daytime HRV), or null. */
    val hrvCheck: StateFlow<HrvCheckUi?>
    /** Stops the automatic heart check recording now, if any, and discards it. */
    fun stopHrvCheck() {}
    fun setOvernight(enabled: Boolean)
    /** Accurate positions on or off (see OvernightSettings.positions). */
    fun setAccuratePositions(enabled: Boolean) {}
    /** One free-text note, kept on the phone (meta "notes"). */
    val notes: StateFlow<String>
    fun saveNotes(text: String)
    fun setAllDayHrv(enabled: Boolean)
    /** The heart on the watch while a daytime check records, on or off (see OvernightSettings.dayAlert). */
    fun setDayCheckAlert(enabled: Boolean)
    /** How often and how long automatic samples run, at night ([night] true) or by day, in minutes. */
    fun setHrvSchedule(night: Boolean, everyMin: Int, lengthMin: Int)

    fun activityDay(date: LocalDate): Flow<ActivityDayUi>
    /** Everything recorded for one local day, for the day detail pages (heart rate, stress, body, steps). */
    fun healthDay(date: LocalDate): Flow<HealthDayUi>
    suspend fun checkDetail(id: String): SessionUi?

    fun connect()
    fun disconnect()
    /** When a pause of the watch link (so Zepp can connect) ends, epoch ms; null when not paused. */
    val linkPausedUntil: StateFlow<Long?>
    /** Lets go of the watch for [minutes] so Zepp can connect, then reconnects; null ends a pause now. */
    fun pauseLink(minutes: Int?)
    fun setLiveHr(on: Boolean)
    /** [forFriend]: someone else is wearing the watch; the check is marked as theirs and kept out of your figures. */
    fun startCheck(seconds: Int, forFriend: Boolean = false)
    /** Heart checks, captures and watch workouts marked as a friend's, and watch workouts deleted here. */
    val friends: StateFlow<Friends>
    /** Marks one as a friend's (kept, labelled, and left out of every figure) or as yours again. */
    fun setFriend(kind: FriendMark.Kind, ref: String, from: Long, to: Long, friend: Boolean)
    fun deleteCheck(id: String)
    fun deleteWatchWorkout(start: Long)
    fun deleteRecording(file: String)
    fun cancelCheck()
    fun setRawSensors(sensors: Set<Sensor>, streaming: Boolean)
    fun vibrate()
    /** [asPackage] makes it look like that app's notification (its watch icon and name), e.g. "com.whatsapp". */
    fun sendNotification(title: String, body: String, kind: NotifyKind, asPackage: String = "")
    fun syncNow()
    /** A-GPS for the watch's GPS: the Zepp sign-in it needs, when it was last sent, and an update in progress. */
    val agps: StateFlow<AgpsStatus>
    /** Signs in to Zepp (the password goes to Zepp once and isn't kept); throws with a readable message. */
    suspend fun zeppSignIn(email: String, password: String)
    /** Starts a sign-in in the phone's browser; the Zepp page to open, or null when there's nothing to open (demo). */
    suspend fun zeppBrowserSignIn(): String?
    fun zeppSignOut()
    /** Downloads the week's A-GPS data and sends it to the watch now. */
    fun updateAgps()
    fun setAgpsAuto(on: Boolean)
    /** Watch faces: one being sent and how the last one went. */
    val watchFace: StateFlow<WatchFaceStatus>
    /** The id of the face the watch showed when last asked or sent, or null before the first answer. */
    val currentWatchFace: StateFlow<Long?>
    /** The watch's newest all-day heart rate from the last 2 hours (what its face shows), for the face on the Watch page. */
    val lastHeartRate: StateFlow<Int?>
    /** Asks the watch which face it shows now, when it is connected and nothing is being sent. */
    fun refreshWatchFace()
    /** The faces Heartline has put on the watch and how many it takes, as far as known. */
    val watchFaces: StateFlow<WatchFaceList>
    /** The wearer's design for each of the three faces (a face not edited yet: its own). */
    val faceDesigns: StateFlow<Map<FaceStyle, FaceDesign>>
    /** Keeps a design for its face (its face's own: forgotten), used when it is next sent. */
    fun setFaceDesign(design: FaceDesign)
    /** What the watch writes down about itself: battery, screen, diary, notifications. */
    val watchLog: WatchLogSource
    /** The face colour sets the wearer saved, newest first. */
    val faceThemes: StateFlow<List<FaceTheme>>
    /** Keeps a colour set, in place of the one called [was] (renamed) or of one with the same name. */
    fun saveFaceTheme(theme: FaceTheme, was: String? = null)
    fun deleteFaceTheme(name: String)
    /** What the watch has in each face's place: the design last sent there. */
    /** Which look Weave has: [dev.heartline.service.faces.FaceStyle.WEAVE] (digits) or [dev.heartline.service.faces.FaceStyle.WEAVE_ANALOG] (hands). One face, one place on the watch. */
    val weaveLook: StateFlow<FaceStyle>
    fun setWeaveLook(style: FaceStyle)
    val sentFaceDesigns: StateFlow<Map<FaceStyle, FaceDesign>>
    /** Builds the face's design on the phone and sends it to its place on the watch. */
    fun sendFaceDesign(style: FaceStyle)
    /** Puts [picture] (already cut to the round screen) on the watch as its face, with the live time over it. */
    fun sendPicture(picture: Bitmap, time: PictureTime)
    /** Sends [text] to the watch as a message, in as many as it takes. */
    fun sendText(text: String)
    /** The phone's screen on the watch, one screenshot after another; [permission] is Android's answer to sharing it. */
    val screenShare: StateFlow<ScreenShareState>
    fun startScreenShare(permission: Intent, part: ScreenPart, minutes: Int)
    fun stopScreenShare()
    /** Faces on the watch that aren't Heartline's own, in the watch's order, with the store's pictures of them. */
    val otherWatchFaces: StateFlow<List<OtherFace>>
    /** The numbers of all the faces on the watch, Heartline's too, in the watch's order. */
    val watchFaceOrder: StateFlow<List<Long>>
    /** Reads again which faces the watch has. */
    fun refreshWatchFaces()
    /** Zepp's watch face store: its shelves and the faces on the ones opened. */
    val faceStore: StateFlow<FaceStoreState>
    /** Shows a shelf ([dev.heartline.service.faces.StoreShelf.key]); [again] asks the store even when it was asked lately. */
    fun openFaceShelf(key: String, again: Boolean = false)
    /** Loads the shelf's next [pages]. */
    fun moreFaces(key: String, pages: Int = 1)
    /** Searches the whole store: what it finds is on the shelf called "search/" and the words. */
    fun searchFaces(words: String)
    /** Marks a store face with a heart, or takes it away: the favourites are Heartline's own, and Zepp's stay as they are. */
    fun likeFace(face: StoreFace, on: Boolean)
    /** Scores a store face from 0 to 5 stars; null takes the score away. */
    fun scoreFace(face: StoreFace, stars: Int?)
    fun sendStoreFace(face: StoreFace)
    fun removeWatchFace(id: Long, name: String)
    /** Takes [id] off a full watch and puts [face] on it. */
    fun replaceWatchFace(id: Long, name: String, face: StoreFace)
    fun nameWatchFace(id: Long, name: String)
    /** Shows a face the watch already has, at once and without sending it again. */
    fun switchWatchFace(id: Long, name: String)
    /** Fetches only temperature, stress and SpO2: quick enough to call every minute while a page shows them. */
    fun refreshTemperature()
    fun setWatchClock()
    fun applyWatchSetting(key: String, value: Any)
    fun saveProfile(profile: ProfileUi)
    fun setTheme(mode: ThemeMode)
    fun setMetric(metric: Boolean)
    fun setForwarding(update: ForwardingUi)
    fun saveWatchKey(mac: String, keyHex: String): String?
    fun finishOnboarding()
    fun importPcData(uri: Uri)
    /** Gym logs: every imported or typed-in set, and what the last import found. */
    val gymLog: StateFlow<List<LoggedSet>>
    val gymImport: StateFlow<String?>
    fun importGymLog(uris: List<Uri>)
    /** Treadmill speed and incline for a watch treadmill workout; updates the logged treadmill row for it or adds one. */
    fun saveTreadmill(workoutStart: Long, workoutEnd: Long, speedKmh: Double, inclinePct: Double)
    fun exportData(uri: Uri)
    fun recordingAudio(file: String): Uri?

    // Weather on the watch, find phone, music controls
    val weather: StateFlow<WeatherUi>
    val phoneLink: StateFlow<PhoneLinkUi>
    /** Free-text place search (Open-Meteo geocoding); empty query returns nothing. */
    suspend fun searchPlaces(query: String): List<PlaceUi>
    /** A [place] picked here replaces the phone's location. */
    fun setWeather(enabled: Boolean, place: PlaceUi?)
    /** Follow the phone's location (needs location permission) instead of the picked place. */
    fun setWeatherLocation(use: Boolean)
    fun refreshWeather()
    fun setMusicControl(enabled: Boolean)

    /** Everything the Alexa button does that the owner can change: instructions, tools, models, speech, limits. */
    val alexaSettings: StateFlow<AlexaSettings>
    fun updateAlexaSettings(change: (AlexaSettings) -> AlexaSettings)
    /** The conversation log, newest first: every question with its full trace. */
    val alexaTurns: StateFlow<List<TurnRecord>>
    fun clearAlexaTurns()
    /** AI insights from all the health data (the Insights page), apart from the Alexa assistant. */
    val insights: StateFlow<InsightsUi>
    /** Writes insights now: once, to [model] (the section's main model if null), with no retry or fallback. */
    fun refreshInsights(model: ModelRef? = null)
    /** Exactly what the next run would send (instructions, message, data), gathered now; nothing is sent. */
    suspend fun insightsPreview(): InsightsPreview
    /** Which AI writes the insights (Gemini or OpenRouter) and its model. */
    val insightsSettings: StateFlow<InsightsSettings>
    fun setInsightsSettings(s: InsightsSettings)

    // ---- AI models: providers, keys, the models to choose from, and each AI section's chain and rules ----
    /** The setup with every key shown only as its last 4 characters ("…abcd"); keys are changed with [aiAddKey] and friends. */
    val aiSetup: StateFlow<AiSetup>
    /** Every provider's model list as last fetched. */
    val aiCatalog: StateFlow<AiCatalog>
    /** Every AI request lately, newest first. */
    val aiActivity: StateFlow<List<AiAttempt>>
    fun aiAddKey(provider: String, key: String)
    fun aiRemoveKey(provider: String, index: Int)
    fun aiMoveKey(provider: String, index: Int, up: Boolean)
    /** A new provider when [id] is null, else changes [id]'s name and address (its keys stay). Returns the id. */
    fun aiSaveProvider(id: String?, kind: ProviderKind, name: String, baseUrl: String): String
    /** Removes a provider that isn't built in, its keys, and its models from every section. */
    fun aiDeleteProvider(id: String)
    fun aiSetPicked(ref: ModelRef, on: Boolean)
    fun aiSetSection(section: AiSection, setup: SectionSetup)
    /** Fetches the model lists (one provider's, or all), with the first key that works. */
    suspend fun aiRefreshModels(provider: String? = null): AiCatalog
    /** Each of a provider's keys tried: null when it works, else why not. */
    suspend fun aiTestKeys(provider: String): List<String?>
    /** A small request through [section]'s chain and rules; says who answered and what failed on the way. */
    suspend fun aiTrySection(section: AiSection): String
    /** Every tool the brain can be given, as defined (before the owner's choices). */
    val alexaTools: List<AlexaToolUi>
    /** [template] filled in as the brain would get it now. */
    suspend fun alexaPromptPreview(template: String): String
    /** Alarms, timers and reminders set by voice that are still to come. */
    val alexaAlerts: StateFlow<List<AlexaAlertUi>>
    fun cancelAlexaAlert(id: Int)
    /** A question's recording (the name in its log entry) to play, if it's still kept. */
    fun alexaRecording(name: String): Uri?
    /** Web search keys for the brain's web_search tool (last 4 characters only). */
    val webSearch: StateFlow<WebSearchUi>
    /** Saves [key] for [service] ("tavily" or "exa"); blank removes it. */
    fun setWebSearchKey(service: String, key: String)
    /** The scheduled task at Claude that "ask Claude to…" starts (the last 4 characters of its key only), and what was sent to it. */
    val claude: StateFlow<ClaudeUi>
    /** Saves the task's address and key, encrypted; a blank [address] keeps the saved one. Null when saved, else why not. */
    suspend fun saveClaude(address: String, key: String): String?
    fun removeClaude()
    /** Empties the list of what was sent; the sessions stay in Claude. */
    fun clearClaudeAsks()
    /** [question] through the saved key and model, without sending anything to the watch: what the watch would do. */
    suspend fun testAssistantAi(question: String): String

    /** The watch's app list in order; saved locally, sent by [sendWatchMenu]. */
    val watchMenu: StateFlow<List<MenuAppUi>>
    fun setWatchMenu(apps: List<MenuAppUi>)
    fun sendWatchMenu()
    /** Vibration pattern per alert type; [setVibration] saves and sends, [tryVibration] only buzzes. */
    val vibrations: StateFlow<List<VibrationUi>>
    fun setVibration(kind: String, profile: String, repeat: Int)
    fun tryVibration(kind: String, profile: String, repeat: Int)
    fun stopFindPhone()

    // Alarms and calendar reminders on the watch
    val alarms: StateFlow<List<AlarmUi>>
    val reminders: StateFlow<ReminderSyncUi>
    fun saveAlarm(alarm: AlarmUi)
    fun deleteAlarm(slot: Int)
    /** Call after READ_CALENDAR is granted (or to turn sync off); [calendars] are CalendarContract ids. */
    fun setReminderSync(enabled: Boolean, calendars: Set<Long>)

    // Health Connect and staying alive in the background
    val healthConnect: StateFlow<HealthConnectUi>
    val background: StateFlow<BackgroundUi>
    /** Health Connect permission strings the UI must request with PermissionController's contract. */
    val healthConnectPermissions: Set<String>
    fun setHealthConnect(enabled: Boolean)
    fun exportHealthConnectNow()
    /** Re-reads battery-optimisation, notification-access and permission state (call on resume). */
    fun refreshBackground()

    // Workout capture: every useful sensor at full rate for a session, analysed afterwards
    val captureRun: StateFlow<CaptureRunUi?>
    val captures: StateFlow<List<CaptureItemUi>>
    /** Streams pulse, motion, gyroscope and compass plus the watch's own live heart rate until [minutes] pass or [stopCapture]. */
    /** [phoneGps]: record the phone's GPS alongside, for a run or walk. */
    fun startCapture(label: String, minutes: Int, forFriend: Boolean = false, phoneGps: Boolean = false)
    /** Runs and walks record the phone's GPS too, including ones the watch starts. */
    val phoneGps: StateFlow<Boolean>
    fun setPhoneGps(enabled: Boolean)
    /** Start a capture automatically when a workout is opened on the watch (if the watch reports it). */
    val autoCapture: StateFlow<Boolean>
    fun setAutoCapture(enabled: Boolean)
    fun stopCapture()
    suspend fun captureDetail(id: String): CaptureAnalysisUi?
    fun deleteCapture(id: String)
    /** A short AI coach's note on a capture from the page's own numbers ([facts]); throws with a readable message. */
    suspend fun captureCoach(id: String, facts: String, refresh: Boolean = false): CoachUi
    /** The note saved for a session, without asking the AI. */
    suspend fun savedCaptureCoach(id: String): CoachUi?
    /** The night from [start] to [end] split into still stretches and movements, with positions from the overnight HRV recordings. */
    suspend fun sleepMovement(start: Long, end: Long): SleepMovement? = null

    /** Tries the raw-stream mask bits nobody has mapped yet; one line of results per bit. */
    val probe: StateFlow<List<String>>
    /** The keys of the settings the watch reported itself when last asked; null until [readWatchSettings] has an answer. */
    val watchReadback: StateFlow<Set<String>?>
    /** Asks the watch what it is set to and shows that in [watchSettings]. */
    fun readWatchSettings()
    fun probeUnknownSensors()
}

data class SeriesPoint(val t: Double, val v: Double)
/** Time in one heart-rate zone; zone 1..5, bounds in bpm (high null for the top zone). */
data class ZoneTimeUi(val zone: Int, val name: String, val lowBpm: Int, val highBpm: Int?, val seconds: Int)
/** A labelled value range and how long the day spent in it (stress bands, SpO2 bands). */
data class BandTimeUi(val name: String, val low: Int, val high: Int, val minutes: Int)
/** Per-hour summary; hour is 0-23 local, null fields mean no data that hour. */
data class HourStatUi(val hour: Int, val min: Double?, val avg: Double?, val max: Double?, val total: Double? = null)
/**
 * One local day. All series use epoch seconds in [SeriesPoint.t]. [hr] merges the watch's per-minute history with the
 * finer live readings; [stress] is the watch's automatic stress (0-100); [spo2] its SpO2 readings (%); [temperature] /
 * [temperature2] the two words of the per-minute temperature record (°C). [steps] is steps per minute.
 * Bands follow Zepp: stress relaxed 1-39, normal 40-59, medium 60-79, high 80-100.
 */
data class HealthDayUi(
    val date: LocalDate, val dayStart: Long,
    val hr: List<SeriesPoint>, val hrLiveSamples: Int, val restingHr: Int?, val hrMin: Int?, val hrAvg: Int?, val hrMax: Int?,
    val hrZones: List<ZoneTimeUi>, val hrByHour: List<HourStatUi>, val hrHighMinutes: Int,
    val stress: List<SeriesPoint>, val stressAvg: Int?, val stressMax: Int?, val stressBands: List<BandTimeUi>, val stressByHour: List<HourStatUi>,
    val spo2: List<SeriesPoint>, val spo2Avg: Double?, val spo2Min: Double?, val spo2Bands: List<BandTimeUi>,
    val temperature: List<SeriesPoint>, val temperature2: List<SeriesPoint>, val tempAvg: Double?, val tempMin: Double?, val tempMax: Double?,
    val steps: List<SeriesPoint>, val stepsTotal: Int, val stepsByHour: List<HourStatUi>, val distanceM: Int?, val caloriesKcal: Int?,
    val activeMinutes: Int, val wornMinutes: Int,
    val paiToday: Double?, val paiTotal: Double?,
    val minutes: List<MinuteUi>, val sleep: SleepNightUi?, val workouts: List<WorkoutUi>,
    /** Lowest 10-minute median while awake and still ([restingHr] is the sleeping value). */
    val awakeRestingHr: Int? = null,
    /** Naps that started this day. */
    val naps: List<Nap> = emptyList(),
    /** Temperature readings left out of skin temperature: off the wrist, settling after putting it on, or a one-off spike. */
    val temperatureSetAside: List<SeriesPoint> = emptyList(),
    /** Overnight SpO2 readings left out of [spo2] as pressure on the sensor (cleanSpo2). */
    val spo2SetAside: List<SeriesPoint> = emptyList(),
    /** RMSSD worked back from the watch's stress scores, about every five minutes ([dev.heartline.analytics.rmssdFromStress]). */
    val watchHrv: List<SeriesPoint> = emptyList(),
    /** Falls in blood oxygen the watch's sleep breathing recorded, with each second around them. */
    val breathingDips: List<BreathingDipUi> = emptyList(),
    /** The watch's own body temperature estimates, from 80-second measurements. */
    val bodyTemperature: List<SeriesPoint> = emptyList(),
)
/** One fall of [drop] points in blood oxygen from [start]; a null is a second without a reading. */
data class BreathingDipUi(val start: Long, val drop: Int, val lowest: Int?, val spo2: List<Int?>, val pulse: List<Int?>)
data class LapUi(val index: Int, val durationS: Int, val distanceM: Int?, val avgHr: Int?, val paceSPerKm: Double?)
/** Everything decoded beyond the basic summary. Any decoded field without a dedicated slot goes in [extras] as label to value. */
data class WorkoutDetailUi(
    val activeS: Int? = null, val avgPaceSPerKm: Double? = null, val bestPaceSPerKm: Double? = null,
    val avgSpeedKmh: Double? = null, val maxSpeedKmh: Double? = null, val avgCadence: Int? = null, val maxCadence: Int? = null,
    val avgStrideCm: Int? = null, val ascentM: Double? = null, val descentM: Double? = null, val minAltM: Double? = null, val maxAltM: Double? = null,
    val minHr: Int? = null, val trainingEffect: Double? = null, val load: Double? = null, val recoveryHours: Int? = null,
    val zones: List<ZoneTimeUi> = emptyList(), val speedKmh: List<SeriesPoint> = emptyList(), val cadence: List<SeriesPoint> = emptyList(),
    val altitude: List<SeriesPoint> = emptyList(), val laps: List<LapUi> = emptyList(), val extras: List<Pair<String, String>> = emptyList(),
    /** Running and walking bouts from the watch's per-second cadence, for runs and walks. */
    val gait: GaitSummary? = null,
    /** Set when the GPS track wandered: the watch's distance doesn't hold, and distance and pace come from its speed. */
    val gps: GpsCheckUi? = null,
    /** Laps of a loop in the track, with their running and walking ([dev.heartline.analytics.findLapLine]). */
    val loop: LapSummary? = null,
    /** Metres by the phone's GPS, when a capture recorded it during the workout: distance, pace and laps come from it. */
    val phoneM: Int? = null,
    /** For a ride ([isRideType]): speed, stops, climbing and kilometre splits from its track. */
    val ride: RideSummary? = null,
)

/**
 * A workout whose GPS track wandered: the watch's distance [watchM] is [ratio] times what was really covered
 * ([distanceM]: from the steps at [walkStepM] and [runStepM] a step when [fromSteps], else from the watch's speed), and
 * the track is [wander] times as long as its 15-second line.
 */
data class GpsCheckUi(val wander: Double?, val ratio: Double, val watchM: Int?, val distanceM: Int, val fromSteps: Boolean = true,
                      val walkStepM: Double? = null, val runStepM: Double? = null)

data class CaptureRunUi(val label: String, val startedAt: Long, val plannedS: Int, val hr: Int?, val seconds: Int, val samples: Long, val error: String? = null,
                        /** The phone's GPS while it records alongside: null when it isn't. */ val gps: GpsLiveUi? = null)
/** The phone's GPS so far in a capture: [fixes] good fixes, distance, pace over the last 30 s, the latest fix's accuracy, laps. */
data class GpsLiveUi(val fixes: Int, val distanceM: Double, val paceSPerKm: Double?, val accuracyM: Float?, val laps: Int, val lastLapS: Double?)
data class CaptureItemUi(val id: String, val label: String, val start: Long, val durationS: Int, val avgHr: Int?, val sets: Int?, val load: Double?,
                         /** Recorded while a friend wore the watch. */ val friend: Boolean = false,
                         /** A run or walk rather than a gym session ([captureOnFoot]). */ val onFoot: Boolean = false,
                         /** Five minutes or more of it was a ride ([captureRideS]). */ val ride: Boolean = false)
/** One repetition. [t] is seconds from the capture start; [slowS] + [fastS] = [durationS]; [arcDeg] is wrist rotation. */
data class RepUi(val t: Double, val durationS: Double, val slowS: Double, val fastS: Double, val arcDeg: Double)
/**
 * [start]/[end] are seconds from the capture start. [group] numbers runs of consecutive sets that look like the same
 * exercise (0, 1, 2…). [activity] is the overlapping watch workout's name, if any. [slowdownS] is the change in rep time
 * per rep (positive = slowing). [partialLast] means the last rep's arc fell well short of the set's typical arc.
 */
data class SetUi(
    val start: Double, val end: Double, val reps: Int, val avgHr: Int?, val peakHr: Int?, val tempoS: Double?,
    val repDetail: List<RepUi> = emptyList(), val group: Int = 0, val activity: String? = null,
    val slowdownS: Double? = null, val partialLast: Boolean = false, val startHr: Int? = null, val hrRise: Int? = null,
    /** From the gym log: exercise, "Set 2" or "Warm-up", load and logged reps. */
    val exercise: String? = null, val setLabel: String? = null, val loadKg: Double? = null, val loggedReps: Double? = null,
    val warmUp: Boolean = false,
    /** "watch" found by the watch alone, "both" logged and found, "log" logged but missed by the detector. */
    val source: String = "watch",
)
data class RestUi(val start: Double, val end: Double, val startHr: Int?, val endHr: Int?, val drop60: Int?)
/** kind: "lifting", "walking", "running", "rest" or "other". */
data class SegmentUi(val start: Double, val end: Double, val kind: String, val avgHr: Int?, val cadenceSpm: Int?)
/** A watch workout that overlaps the capture, clipped to it. Times are seconds from the capture start. */
data class CaptureActivityUi(
    val start: Double, val end: Double, val type: String, val activeS: Int?, val distanceM: Int?, val steps: Int?,
    val calories: Int?, val avgHr: Int?, val maxHr: Int?,
)
/** Average heart-rate change [delta] (bpm) [t] seconds after a set's peak, over [n] rests. */
data class RecoveryPointUi(val t: Int, val delta: Double, val n: Int)
/**
 * A sustained walking/running block (3 min or more). [name] comes from an overlapping watch workout (e.g. "Treadmill").
 * [riseTauS]/[recoveryTauS] are exponential time constants; [drop60]/[drop120] are bpm fallen after the block ends.
 */
data class CardioUi(
    val start: Double, val end: Double, val kind: String, val name: String?, val avgHr: Int?, val steadyHr: Int?, val peakHr: Int?,
    val riseTauS: Int?, val driftPerMin: Double?, val drop60: Int?, val drop120: Int?, val recoveryTauS: Int?,
    val cadenceSpm: Int?, val distanceM: Int?, val speedKmh: Double?,
)
/** Beat-level check of one still stretch. status: "regular", "irregular", "possible_af" or "unreliable". */
data class PulseWindowUi(val start: Double, val end: Double, val beats: Int, val hrPpg: Int, val hrWatch: Int?, val rmssdMs: Double, val nrmssd: Double, val status: String)
/**
 * Pulse regularity from raw PPG in still stretches. status: "regular", "irregular", "possible_af" or "insufficient_data".
 * [pairs] are consecutive clean beat intervals in ms (Poincaré). [excerpt] is band-passed PPG at [excerptFs] Hz starting
 * [excerptStart] s into the capture, with [excerptBeats] in seconds from the excerpt start.
 */
data class PulseUi(
    val status: String, val usableS: Int, val windows: List<PulseWindowUi>, val nrmssd: Double?, val entropy: Double?,
    val ectopic: Int, val pairs: List<Pair<Double, Double>>, val excerpt: List<Double>, val excerptFs: Double,
    val excerptStart: Double, val excerptBeats: List<Double>, val notes: List<String>,
)
data class CaptureAnalysisUi(
    val id: String, val label: String, val start: Long, val durationS: Int,
    val avgHr: Int?, val maxHr: Int?, val minHr: Int?, val zones: List<ZoneTimeUi>, val load: Double?, val calories: Int?,
    val steps: Int?, val hr: List<SeriesPoint>, val motion: List<SeriesPoint>, val segments: List<SegmentUi>,
    val sets: List<SetUi>, val rests: List<RestUi>, val hrSource: String, val notes: List<String>,
    val activities: List<CaptureActivityUi> = emptyList(), val recovery: List<RecoveryPointUi> = emptyList(),
    /** Lowest-decile heart rate per 5-minute window: the session's rising baseline. */
    val floor: List<SeriesPoint> = emptyList(), val workS: Int? = null, val restS: Int? = null,
    val cardio: List<CardioUi> = emptyList(), val pulse: PulseUi? = null,
    /** With a gym log over the capture: logged sets the watch found by itself, of how many, and finds not in the log. */
    val logMatched: Int? = null, val logTotal: Int? = null, val unlogged: List<SetUi> = emptyList(),
    /** Seconds at each heart rate, and the maximum and sex the load was scored with (see [dev.heartline.analytics.captureLoad]). */
    val hrSeconds: Map<Int, Int> = emptyMap(), val loadMaxHr: Int? = null, val loadSex: String? = null,
    /** The GPS track over the capture, [RoutePoint.t] in seconds from its start: the phone's, else the watch workouts'. */
    val route: List<RoutePoint> = emptyList(),
    /** Metres each second over the capture when the route's own length doesn't hold (a watch track that wandered: steps). */
    val metres: DoubleArray? = null,
    /** Where [route] came from. */
    val routeSource: RouteSource = RouteSource.PHONE,
    /** The watch's own GPS over the capture when [route] is the phone's, to compare the two on the map. */
    val watchRoute: List<RoutePoint> = emptyList(),
)

/** Where a session's route and distance came from: the phone's GPS, the watch's, or the watch's passes with distances by steps. */
enum class RouteSource { PHONE, WATCH, WATCH_STEPS }

data class PlaceUi(val name: String, val region: String?, val lat: Double, val lon: Double)
data class AlexaToolUi(val name: String, val group: String, val description: String, val parameters: String)
data class AlexaAlertUi(val id: Int, val kind: String, val text: String, val at: Long)
/** The latest insights, whether new ones are being written, and why the last attempt failed. */
data class InsightsUi(val report: InsightReport? = null, val running: Boolean = false, val error: String? = null,
    /** Every request of the last failed run, to show which models were tried and what each answered. */
    val failedAttempts: List<InsightAttempt> = emptyList())
/** [keyEnd] is null until an address and key are saved. */
data class ClaudeUi(val keyEnd: String? = null, val asks: List<ClaudeAsk> = emptyList())
data class WebSearchUi(val tavilyEnd: String? = null, val exaEnd: String? = null)

data class WeatherUi(
    val enabled: Boolean = false, val place: PlaceUi? = null, val useLocation: Boolean = true, val tempC: Int? = null, val condition: String? = null,
    val highC: Int? = null, val lowC: Int? = null, val updatedAt: Long? = null, val sentToWatchAt: Long? = null, val error: String? = null,
)
data class PhoneLinkUi(val findPhoneRinging: Boolean = false, val musicEnabled: Boolean = false, val musicAccess: Boolean = false, val nowPlaying: String? = null)

/** The watch has a fixed number of alarm slots; [slot] is 0-based. */
data class AlarmUi(val slot: Int, val enabled: Boolean, val hour: Int, val minute: Int, val days: Set<DayOfWeek>, val smart: Boolean = false)
data class CalendarUi(val id: Long, val name: String, val account: String?)
data class ReminderUi(val title: String, val start: Long)
data class ReminderSyncUi(
    val enabled: Boolean = false, val permission: Boolean = false, val calendars: List<CalendarUi> = emptyList(),
    val selected: Set<Long> = emptySet(), val upcoming: List<ReminderUi> = emptyList(), val lastSync: Long? = null, val maxSlots: Int = 10,
)

enum class HealthConnectStatus { UNAVAILABLE, NEEDS_INSTALL, NEEDS_PERMISSION, READY }
data class HealthConnectUi(val status: HealthConnectStatus = HealthConnectStatus.UNAVAILABLE, val enabled: Boolean = false, val lastExport: Long? = null, val lastResult: String? = null)
data class BackgroundUi(
    val batteryUnrestricted: Boolean = false, val notificationAccess: Boolean = false, val miui: Boolean = false,
    val bluetoothOn: Boolean = true, val postNotifications: Boolean = true, val companionLinked: Boolean = false,
    /** Do Not Disturb access: lets the watch and the assistant set the phone to silent rather than vibrate. Optional. */
    val dndAccess: Boolean = false,
)

enum class LinkState { DISCONNECTED, SCANNING, CONNECTING, AUTHENTICATING, CONNECTED, ERROR }

data class ConnectionUi(val state: LinkState = LinkState.DISCONNECTED, val since: Long? = null, val error: String? = null)
data class BatteryUi(val level: Int, val charging: Boolean, val lastCharged: String?)
data class DeviceUi(val model: String, val mac: String, val firmware: String?)
data class HrPoint(val ts: Long, val bpm: Int)
data class LiveHrUi(val streaming: Boolean = false, val bpm: Int? = null, val ts: Long? = null, val recent: List<HrPoint> = emptyList())
data class StepsUi(val steps: Int, val distanceM: Int?, val calories: Int?)
data class SyncUi(val running: Boolean = false, val lastActivity: Long? = null, val lastHealth: Long? = null, val message: String? = null)

enum class Impact { POSITIVE, NEUTRAL, NEGATIVE }
data class Factor(
    val name: String, val impact: Impact, val detail: String,
    val z: Double = 0.0, val weight: Double = 0.0, val points: Double = 0.0, val value: Double? = null, val usual: Double? = null, val unit: String = "",
) : Serializable
data class AlertUi(val warn: Boolean, val title: String, val detail: String) : Serializable
data class SleepNightUi(val start: Long, val end: Long, val deepMin: Int, val lightMin: Int, val remMin: Int, val awakeMin: Int, val ongoing: Boolean = false,
                        /** Overnight HRV's part of the sleep score, when it has one. */
                        val hrv: SleepHrvUi? = null) : Serializable
/** Overnight HRV in the sleep score: [ms] against the [usual] of [nights] earlier nights, earning [points] of [possible]. */
data class SleepHrvUi(val ms: Double, val usual: Double, val z: Double, val nights: Int, val points: Double, val possible: Double) : Serializable

data class TodayUi(
    val readiness: Int?,
    val readinessLabel: String,          // "Readiness" or "Readiness, 31 Oct" before tonight's sleep is in
    val recommendation: String?,
    val strain: Double?,
    val sleepScore: Int?,
    val bodyBattery: Int?,
    /** Sleeping heart rate: the lowest 30-minute median of last night's sleep (shown as "sleeping"). */
    val restingHr: Int?,
    val factors: List<Factor>,
    val alerts: List<AlertUi>,
    val lastNight: SleepNightUi?,
    val stepsToday: Int?,
    val activeMinutes: Int?,
    /** Lowest 10-minute median while awake and still, today. */
    val awakeRestingHr: Int? = null,
    /** Naps today; they charge body battery but stay out of the night's sleep. */
    val napsToday: List<Nap> = emptyList(),
) : Serializable

data class DayPoint(val date: LocalDate, val value: Double?) : Serializable
data class TrendSeries(val key: String, val title: String, val unit: String, val points: List<DayPoint>, val baseline: Double? = null, val bars: Boolean = false, val accent: Boolean = false) : Serializable
data class TrendsUi(
    val vo2max: Double?, val fitnessAge: Int?, val sleepRegularity: Int?, val load7d: Double?, val acwr: Double?,
    val series: List<TrendSeries>,
    /** One per day: when the night ending that morning started and ended (null when no sleep was recorded). */
    val nights: List<NightSpan> = emptyList(),
    /** VO2max detail: from workouts or the heart-rate stand-in, the stand-in's value, the workouts used and how many were left out. */
    val vo2FromWorkouts: Boolean = false, val vo2StandIn: Double? = null,
    val vo2Used: List<WorkoutVo2> = emptyList(), val vo2Skipped: List<String> = emptyList(),
    /** Resting heart rate the daily figures use (profile, else awake resting); workout calories and load use it too. */
    val hrRest: Double? = null,
    /** Health age from the last 28 days (null without an age in the profile or a week of data), and one value a week so far. */
    val healthAge: HealthAge? = null,
    val healthAgeWeeks: List<HealthAgeWeek> = emptyList(),
) : Serializable
data class NightSpan(val date: LocalDate, val start: Long?, val end: Long?, val asleepMin: Int?, val ongoing: Boolean = false,
                     /** Minutes asleep in naps that started this day, kept apart from the night. */
                     val napMin: Int = 0, val naps: Int = 0) : Serializable

enum class MinuteState { NOT_WORN, SLEEP_LIGHT, SLEEP_DEEP, SLEEP_REM, ACTIVE, IDLE, CHARGING, UNKNOWN }
data class MinuteUi(val ts: Long, val state: MinuteState, val steps: Int, val hr: Int?, /** The watch's movement score for the minute. */ val intensity: Int = 0)
data class RoutePoint(val t: Int, val lat: Double, val lon: Double, val altM: Double? = null)
data class WorkoutUi(val start: Long, val durationS: Int, val type: String, val avgHr: Int?, val maxHr: Int?, val calories: Int?, val steps: Int?, val distanceM: Int?, val track: List<HrPoint>, val route: List<RoutePoint> = emptyList(), val detail: WorkoutDetailUi? = null,
    /** Recorded while a friend wore the watch. */ val friend: Boolean = false,
    /** The watch's own GPS track when [route] is the phone's (a capture ran alongside), to compare the two on the map. */
    val watchRoute: List<RoutePoint> = emptyList())
data class ActivityDayUi(
    val date: LocalDate, val minutes: List<MinuteUi>, val steps: Int, val activeMinutes: Int, val sleepMinutes: Int,
    val wornMinutes: Int, val hrMin: Int?, val hrAvg: Int?, val hrMax: Int?, val sleep: SleepNightUi?, val workouts: List<WorkoutUi>,
    /** Naps that started this day (the watch's sleep minutes away from the night). */
    val naps: List<Nap> = emptyList(),
)

enum class RhythmStatus { REGULAR, IRREGULAR, POSSIBLE_AF, INSUFFICIENT }
data class CheckUi(val id: String, val start: Long, val durationS: Int, val hr: Double?, val rmssd: Double?, val rhythm: RhythmStatus,
                   /** Taken for a friend. */ val friend: Boolean = false)
data class RrUi(val t: Double, val rrMs: Double, val ectopic: Boolean)
data class SessionUi(
    val id: String, val start: Long, val durationS: Double, val signalQuality: Double, val hr: Double?,
    val rmssd: Double?, val sdnn: Double?, val pnn50: Double?, val stressIndex: Double?, val lfHf: Double?,
    val respiratoryRate: Double?, val rhythm: RhythmStatus, val ectopic: Int, val notes: List<String>,
    val rr: List<RrUi>, val ppgPreview: FloatArray, val previewFs: Double, val beatTimes: DoubleArray,
    /** Seconds of clean beat intervals; the HRV trend needs 45. */
    val usableS: Double = 0.0,
    /** For each of [beatTimes]: whether the beat passed the shape, size and movement checks. Empty for old checks. */
    val beatGood: BooleanArray = BooleanArray(0),
)
data class CheckRunUi(val seconds: Int, val startedAt: Long, val analysing: Boolean, val result: SessionUi?, val error: String?)

enum class Sensor { PPG, ACCEL, GYRO, MAG, GPS, MIC }
data class SatUi(val id: String, val system: String, val elev: Double, val az: Double, val snr: Double?)
data class GpsUi(val fix: Boolean, val satsUsed: Int, val sats: List<SatUi>, val lat: Double?, val lon: Double?, val altM: Double?, val speedMps: Double?, val hdop: Double?, val utc: String?)

/** Live sensor buffers: the newest WINDOW seconds, oldest first. Arrays are replaced, never mutated after emit. */
data class SensorsUi(
    val streaming: Boolean = false,
    val selected: Set<Sensor> = setOf(Sensor.PPG, Sensor.ACCEL),
    val ppg: FloatArray = FloatArray(0),
    val accel: Array<FloatArray> = emptyArray(),
    val gyro: Array<FloatArray> = emptyArray(),
    val mag: Array<FloatArray> = emptyArray(),
    val headingDeg: Double? = null,
    val compassCalibration: Double = 0.0,
    val gps: GpsUi? = null,
    val micDb: FloatArray = FloatArray(0),
    val ppgBpm: Int? = null,
    val file: String? = null,
)

data class RecordingUi(val file: String, val start: Long, val durationS: Double, val sensors: Set<Sensor>, val hasAudio: Boolean)
data class WatchSettingUi(val key: String, val label: String, val type: String, val value: Any?, val options: List<Pair<Any, String>>, val min: Int?, val max: Int?, val section: String = "Health")
data class EventUi(val ts: Long, val warn: Boolean, val error: Boolean, val message: String)
enum class NotifyKind { MESSAGE, CALL, GENERIC }

data class ProfileUi(val age: Int? = null, val sex: String? = null, val weightKg: Double? = null, val heightCm: Double? = null, val maxHr: Int? = null, val restingHr: Int? = null)
data class ForwardingUi(val enabled: Boolean = false, val calls: Boolean = true, val allowed: Set<String> = emptySet(), val quietStart: Int? = 23, val quietEnd: Int? = 7)
data class PrefsUi(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val metric: Boolean = true,
    val profile: ProfileUi = ProfileUi(),
    val forwarding: ForwardingUi = ForwardingUi(),
    val onboarded: Boolean = false,
    val watchMac: String? = null,
)

/** Apps the test composer can imitate: package to display name. */
val SAMPLE_APPS = listOf("" to "Heartline", "com.whatsapp" to "WhatsApp", "org.telegram.messenger" to "Telegram",
    "com.instagram.android" to "Instagram", "com.google.android.gm" to "Gmail", "com.samsung.android.messaging" to "Messages",
    "com.google.android.calendar" to "Calendar", "com.discord" to "Discord")

/** One automatic overnight sample: RMSSD when clean, else why it was set aside. [night] is the morning it belongs to. */
data class OvernightSampleUi(val ts: Long, val night: LocalDate?, val rmssd: Double?, val hr: Double?, val breathing: Double?, val quality: Double, val usableS: Double, val reason: String?,
    val attempt: Int = 0)
/** An automatic heart check in progress: [night] for overnight HRV, else daytime; [attempt] counts tries since the last clean one. */
data class HrvCheckUi(val night: Boolean, val startedAt: Long, val seconds: Int, val attempt: Int)
data class OvernightUi(val enabled: Boolean = false, val status: String = "Off", val samples: List<OvernightSampleUi> = emptyList(),
    val allDay: Boolean = false, val dayStatus: String = "Off", val daySamples: List<OvernightSampleUi> = emptyList(),
    val nightEvery: Int = 15, val nightLen: Int = 3, val dayEvery: Int = 30, val dayLen: Int = 2,
    /** Accurate positions: motion-only recordings every 5 minutes while asleep. */
    val positions: Boolean = false,
    /** The watch shows a heart while a daytime check records. */
    val dayAlert: Boolean = true)
