package dev.heartline.app.demo

import dev.heartline.app.ActivityDayUi
import dev.heartline.app.AlarmUi
import dev.heartline.app.AlertUi
import dev.heartline.app.AlexaAlertUi
import dev.heartline.app.AlexaToolUi
import dev.heartline.app.BackgroundUi
import dev.heartline.app.BandTimeUi
import dev.heartline.app.BatteryUi
import dev.heartline.app.CalendarUi
import dev.heartline.app.CaptureAnalysisUi
import dev.heartline.app.CaptureItemUi
import dev.heartline.app.CaptureRunUi
import dev.heartline.app.CheckRunUi
import dev.heartline.app.CheckUi
import dev.heartline.app.ClaudeUi
import dev.heartline.app.ConnectionUi
import dev.heartline.app.DayPoint
import dev.heartline.app.DeviceUi
import dev.heartline.app.EventUi
import dev.heartline.app.Factor
import dev.heartline.app.ForwardingUi
import dev.heartline.app.GpsLiveUi
import dev.heartline.app.GpsUi
import dev.heartline.app.HealthConnectStatus
import dev.heartline.app.HealthConnectUi
import dev.heartline.app.HealthDayUi
import dev.heartline.app.HeartlineController
import dev.heartline.app.HourStatUi
import dev.heartline.app.HrPoint
import dev.heartline.app.HrvCheckUi
import dev.heartline.app.Impact
import dev.heartline.app.InsightsUi
import dev.heartline.app.LinkState
import dev.heartline.app.LiveHrUi
import dev.heartline.app.MinuteState
import dev.heartline.app.MinuteUi
import dev.heartline.app.NightSpan
import dev.heartline.app.NotifyKind
import dev.heartline.app.OvernightUi
import dev.heartline.app.PhoneLinkUi
import dev.heartline.app.PlaceUi
import dev.heartline.app.PrefsUi
import dev.heartline.app.ProfileUi
import dev.heartline.app.RecordingUi
import dev.heartline.app.ReminderSyncUi
import dev.heartline.app.ReminderUi
import dev.heartline.app.RhythmStatus
import dev.heartline.app.RoutePoint
import dev.heartline.app.RrUi
import dev.heartline.app.SatUi
import dev.heartline.app.Sensor
import dev.heartline.app.SensorsUi
import dev.heartline.app.SeriesPoint
import dev.heartline.app.SessionUi
import dev.heartline.app.SleepNightUi
import dev.heartline.app.StepsUi
import dev.heartline.app.SyncUi
import dev.heartline.app.TodayUi
import dev.heartline.app.TrendSeries
import dev.heartline.app.TrendsUi
import dev.heartline.app.WatchSettingUi
import dev.heartline.app.WeatherUi
import dev.heartline.app.WebSearchUi
import dev.heartline.app.WorkoutUi
import dev.heartline.app.ZoneTimeUi
import dev.heartline.app.capture.CoachUi
import dev.heartline.app.capture.LoggedSet
import dev.heartline.app.capture.track
import dev.heartline.app.health.FriendMark
import dev.heartline.app.health.Friends
import dev.heartline.app.health.HealthAgeWeek
import dev.heartline.app.health.healthAgeWeeks
import dev.heartline.app.watch.MenuAppUi
import dev.heartline.app.watch.WatchCustomizeController
import dev.heartline.app.watch.WatchLogSource
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import dev.heartline.analytics.HealthAgeInput
import dev.heartline.analytics.LiveCheck
import dev.heartline.analytics.MinuteSample
import dev.heartline.analytics.Nap
import dev.heartline.analytics.SleepMovement
import dev.heartline.analytics.Vo2Source
import dev.heartline.analytics.WristPose
import dev.heartline.analytics.healthAge
import dev.heartline.protocol.SETTINGS
import dev.heartline.protocol.SettingTarget
import dev.heartline.protocol.TrackPoint
import dev.heartline.protocol.WatchFaceList
import dev.heartline.protocol.settingDefault
import dev.heartline.protocol.settingSection
import dev.heartline.service.phone.AgpsStatus
import dev.heartline.service.assistant.AiContext
import dev.heartline.service.assistant.AlexaSettings
import dev.heartline.service.assistant.AssistantAi
import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceDesigns
import dev.heartline.service.faces.FaceScore
import dev.heartline.service.faces.FaceStore
import dev.heartline.service.faces.FaceStoreState
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.FaceTheme
import dev.heartline.service.assistant.ClaudeAsk
import dev.heartline.service.assistant.ClaudeLink
import dev.heartline.service.assistant.HealthInsights
import dev.heartline.service.assistant.HealthTools
import dev.heartline.service.assistant.Insight
import dev.heartline.service.assistant.InsightReport
import dev.heartline.service.assistant.InsightsSettings
import dev.heartline.service.faces.OtherFace
import dev.heartline.service.faces.PictureFaces
import dev.heartline.service.faces.PictureTime
import dev.heartline.service.assistant.RoundLog
import dev.heartline.service.ScreenPart
import dev.heartline.service.ScreenShareState
import dev.heartline.service.faces.StoreFace
import dev.heartline.service.assistant.ToolCallLog
import dev.heartline.service.assistant.TurnRecord
import dev.heartline.service.faces.WatchFaceStatus
import dev.heartline.service.ai.AiAttempt
import dev.heartline.service.ai.AiCatalog
import dev.heartline.service.ai.AiProvider
import dev.heartline.service.ai.AiSection
import dev.heartline.service.ai.AiSetup
import dev.heartline.service.ai.AiStore
import dev.heartline.service.ai.CatalogModel
import dev.heartline.service.ai.FailKind
import dev.heartline.service.ai.ModelRef
import dev.heartline.service.ai.ProviderKind
import dev.heartline.service.ai.RetryPolicy
import dev.heartline.service.ai.SectionSetup
import dev.heartline.service.faces.saving
import dev.heartline.ui.theme.ThemeMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Synthetic data that behaves like the real watch, for building and screenshotting the UI. */
class DemoController(private val scope: CoroutineScope) : HeartlineController {
    override val watchLog: WatchLogSource = DemoWatchLog()
    private val zone = ZoneId.systemDefault()
    private val rnd = Random(7)
    private fun now() = System.currentTimeMillis() / 1000

    override val connection = MutableStateFlow(ConnectionUi(LinkState.CONNECTED, since = now() - 754))
    override val battery = MutableStateFlow<BatteryUi?>(BatteryUi(68, false, "31 Oct, 04:10"))
    override val device = MutableStateFlow<DeviceUi?>(DeviceUi("Amazfit GTR 2e", "C1:2A:3B:4C:5D:6E", "V1.7.3.1"))
    override val liveHr = MutableStateFlow(LiveHrUi(streaming = false, bpm = 72, ts = now() - 30, recent = demoHr()))
    override val steps = MutableStateFlow<StepsUi?>(StepsUi(6412, 4630, 288))
    override val sync = MutableStateFlow(SyncUi(lastActivity = now() - 300, lastHealth = now() - 300))
    override val today = MutableStateFlow<TodayUi?>(demoToday())
    override val trends = MutableStateFlow<TrendsUi?>(demoTrends())
    override val checks = MutableStateFlow(demoChecks())
    override val checkRun = MutableStateFlow<CheckRunUi?>(null)
    override val liveCheck = MutableStateFlow<LiveCheck?>(null)
    override val sensors = MutableStateFlow(SensorsUi())
    override val recordings = MutableStateFlow(listOf(RecordingUi("20261101-125835", now() - 3600, 20.6, setOf(Sensor.PPG, Sensor.ACCEL, Sensor.MIC), true)))
    override val watchSettings = MutableStateFlow(demoSettings())
    override val events = MutableStateFlow(listOf(
        EventUi(now() - 40, false, false, "Activity sync done: 12 new minutes"),
        EventUi(now() - 754, false, false, "Connected and authenticated"),
        EventUi(now() - 760, true, false, "Watch not found, retrying scan"),
    ))
    override val prefs = MutableStateFlow(PrefsUi(profile = ProfileUi(age = 27, sex = "male", weightKg = 70.0, heightCm = 175.0), onboarded = true, watchMac = "C1:2A:3B:4C:5D:6E"))

    private var hrJob: Job? = null
    private var rawJob: Job? = null
    private var checkJob: Job? = null

    override fun activityDay(date: LocalDate): Flow<ActivityDayUi> = friends.map { f -> demoDay(date).let { d ->
        d.copy(workouts = d.workouts.filter { it.start !in f.hiddenWorkouts }.map { it.copy(friend = f.covers(it.start)) }) } }
    override fun healthDay(date: LocalDate): Flow<HealthDayUi> = friends.map { f -> demoHealthDay(date).let { d ->
        d.copy(workouts = d.workouts.filter { it.start !in f.hiddenWorkouts }.map { it.copy(friend = f.covers(it.start)) }) } }
    override suspend fun checkDetail(id: String): SessionUi = demoSession(id)

    override fun connect() { connection.value = ConnectionUi(LinkState.CONNECTED, since = now()) }
    override fun disconnect() { connection.value = ConnectionUi(); setLiveHr(false); setRawSensors(sensors.value.selected, false) }

    override fun setLiveHr(on: Boolean) {
        hrJob?.cancel()
        liveHr.update { it.copy(streaming = on) }
        if (!on) return
        hrJob = scope.launch {
            var bpm = 74.0
            while (isActive) {
                delay(1500)
                bpm = (bpm + rnd.nextDouble(-2.0, 2.0)).coerceIn(60.0, 95.0)
                val p = HrPoint(now(), bpm.roundToInt())
                liveHr.update { it.copy(bpm = p.bpm, ts = p.ts, recent = (it.recent + p).takeLast(600)) }
            }
        }
    }

    override fun setRawSensors(sensors: Set<Sensor>, streaming: Boolean) {
        rawJob?.cancel()
        this.sensors.update { it.copy(selected = sensors, streaming = streaming, file = if (streaming) "20261101-130512" else it.file) }
        if (!streaming) return
        rawJob = scope.launch {
            var n = 0
            val window = 8 * 25
            val ppg = ArrayDeque<Float>(); val acc = ArrayDeque<FloatArray>(); val gyro = ArrayDeque<FloatArray>()
            val mag = ArrayDeque<FloatArray>(); val mic = ArrayDeque<Float>()
            while (isActive) {
                repeat(5) {
                    val t = n / 25.0; n++
                    val ph = (t * 1.25) % 1.0
                    val beat = if (ph < 0.15) ph / 0.15 else exp(-(ph - 0.15) * 4) + 0.15 * exp(-((ph - 0.45) * (ph - 0.45)) / 0.003)
                    ppg.addLast((beat * 100 + rnd.nextDouble(-3.0, 3.0)).toFloat())
                    acc.addLast(floatArrayOf(-0.76f + rnd.nextFloat() * 0.01f, -0.17f, -0.63f))
                    gyro.addLast(floatArrayOf((300 * sin(t * 1.7)).toFloat(), (180 * sin(t * 0.9 + 1)).toFloat(), (90 * cos(t * 2.3)).toFloat()))
                    val turn = t * 0.4
                    mag.addLast(floatArrayOf((1500 * cos(turn)).toFloat(), (1500 * sin(turn)).toFloat(), -860f))
                    repeat(2) { mic.addLast((-55 + 18 * max(0.0, sin(t / 1.6)) + rnd.nextDouble(0.0, 4.0)).toFloat()) }
                }
                while (ppg.size > window) ppg.removeFirst()
                while (acc.size > window) acc.removeFirst()
                while (gyro.size > window) gyro.removeFirst()
                while (mag.size > window) mag.removeFirst()
                while (mic.size > 400) mic.removeFirst()
                val m = mag.last()
                val heading = ((atan2(-m[1].toDouble(), m[0].toDouble()) * 180 / PI) + 360) % 360
                this@DemoController.sensors.update {
                    it.copy(
                        ppg = ppg.toFloatArray(), accel = acc.toTypedArray(), gyro = gyro.toTypedArray(), mag = mag.toTypedArray(),
                        micDb = mic.toFloatArray(), ppgBpm = 75, headingDeg = heading, compassCalibration = (n / 600.0).coerceAtMost(1.0),
                        gps = if (Sensor.GPS in it.selected) demoGps() else null,
                    )
                }
                delay(200)
            }
        }
    }

    override val agps = MutableStateFlow(AgpsStatus(signedInAs = "you@example.com", lastUpdate = now() - 2 * 86_400))
    override suspend fun zeppSignIn(email: String, password: String) { agps.update { it.copy(signedInAs = email) } }
    override suspend fun zeppBrowserSignIn(): String? { agps.update { it.copy(signedInAs = "Zepp account, through your browser") }; return null }
    override fun zeppSignOut() { agps.update { it.copy(signedInAs = null) } }
    override fun updateAgps() { agps.update { it.copy(lastUpdate = now(), message = null, failed = false) } }
    override fun setAgpsAuto(on: Boolean) { agps.update { it.copy(auto = on) } }
    override val watchFace = MutableStateFlow(WatchFaceStatus())
    override val currentWatchFace = MutableStateFlow<Long?>(61013L)
    override fun refreshWatchFace() {}
    override val lastHeartRate = MutableStateFlow<Int?>(64)
    override val watchFaces = MutableStateFlow(WatchFaceList(listOf(61001L, 61011L, 61012L, 61021L), 4))
    override val faceDesigns = MutableStateFlow(FaceStyle.entries.associateWith { FaceDesigns.default(it) })
    override fun setFaceDesign(design: FaceDesign) { faceDesigns.update { it + (design.style to design) } }
    override val faceThemes = MutableStateFlow<List<FaceTheme>>(emptyList())
    override fun saveFaceTheme(theme: FaceTheme, was: String?) { faceThemes.update { it.saving(theme, was) } }
    override fun deleteFaceTheme(name: String) { faceThemes.update { all -> all.filter { it.name != name } } }
    override val weaveLook = MutableStateFlow(FaceStyle.WEAVE)
    override fun setWeaveLook(style: FaceStyle) { weaveLook.value = style }
    override val sentFaceDesigns = MutableStateFlow<Map<FaceStyle, FaceDesign>>(emptyMap())
    override fun sendFaceDesign(style: FaceStyle) {
        sentFaceDesigns.update { it + (style to faceDesigns.value.getValue(style)) }
        currentWatchFace.value = style.id
        watchFace.value = WatchFaceStatus(message = "${style.title} is on the watch")
    }
    override fun sendPicture(picture: Bitmap, time: PictureTime) {
        currentWatchFace.value = PictureFaces.ID
        watchFace.value = WatchFaceStatus(message = "${PictureFaces.TITLE} is on the watch")
    }
    override fun sendText(text: String) = addEvent("Sent notification: Note")
    override val screenShare = MutableStateFlow(ScreenShareState())
    override fun startScreenShare(permission: Intent, part: ScreenPart, minutes: Int) {
        screenShare.value = ScreenShareState(running = true, sent = 6, lastSeconds = 3.9, until = System.currentTimeMillis() + minutes * 60_000L)
    }
    override fun stopScreenShare() { screenShare.value = ScreenShareState(message = "Stopped. The watch got 6 screenshots.") }
    override val watchFaceOrder = MutableStateFlow(emptyList<Long>())
    override val otherWatchFaces = MutableStateFlow(listOf(OtherFace(1, "Classic"), OtherFace(101), OtherFace(241)))
    override fun refreshWatchFaces() {}
    override val faceStore = MutableStateFlow(FaceStoreState(signedIn = true, faces = mapOf(FaceStore.ALL to
        listOf("Dream of the Deep", "Golden Age", "Color Card", "Katyusha").mapIndexed { i, n -> StoreFace(300L + i, n, "", "", 300_000) })))
    override fun openFaceShelf(key: String, again: Boolean) { faceStore.update { it.copy(faces = mapOf(key to it.faces[key].orEmpty()) + it.faces) } }
    override fun moreFaces(key: String, pages: Int) {}
    override fun searchFaces(words: String) { faceStore.update { s -> s.copy(faces = s.faces + ("search/$words" to s.faces.values.flatten().distinctBy { it.id }.filter { it.name.contains(words, true) })) } }
    override fun likeFace(face: StoreFace, on: Boolean) { faceStore.update { s -> s.liked.filter { it.id != face.id }.let { s.copy(liked = if (on) listOf(face) + it else it) } } }
    override fun scoreFace(face: StoreFace, stars: Int?) { faceStore.update { s -> s.scored.filter { it.face.id != face.id }.let { s.copy(scored = if (stars != null) listOf(FaceScore(face, stars, 0)) + it else it) } } }
    override fun sendStoreFace(face: StoreFace) {
        otherWatchFaces.update { it + OtherFace(face.id, face.name) }
        currentWatchFace.value = face.id
        watchFace.value = WatchFaceStatus(message = "${face.name} is on the watch")
    }
    override fun removeWatchFace(id: Long, name: String) { otherWatchFaces.update { all -> all.filter { it.id != id } }; watchFace.value = WatchFaceStatus(message = "$name is off the watch") }
    override fun replaceWatchFace(id: Long, name: String, face: StoreFace) { removeWatchFace(id, name); sendStoreFace(face) }
    override fun nameWatchFace(id: Long, name: String) { otherWatchFaces.update { all -> all.map { if (it.id == id) it.copy(name = name.ifBlank { null }) else it } } }
    override fun switchWatchFace(id: Long, name: String) {
        currentWatchFace.value = id
        watchFace.value = WatchFaceStatus(message = "$name is on your wrist")
    }
    override val friends = MutableStateFlow(Friends())
    override fun setFriend(kind: FriendMark.Kind, ref: String, from: Long, to: Long, friend: Boolean) {
        friends.update { it.with(FriendMark(kind, ref, from, to), friend) }
        when (kind) {
            FriendMark.Kind.CHECK -> checks.update { l -> l.map { if (it.id == ref) it.copy(friend = friend) else it } }
            FriendMark.Kind.CAPTURE -> captures.update { l -> l.map { if (it.id == ref) it.copy(friend = friend) else it } }
            FriendMark.Kind.WORKOUT -> Unit
        }
    }
    override fun deleteCheck(id: String) { checks.update { l -> l.filter { it.id != id } } }
    override fun deleteWatchWorkout(start: Long) { friends.update { it.copy(hiddenWorkouts = it.hiddenWorkouts + start) } }
    override fun deleteRecording(file: String) { recordings.update { l -> l.filter { it.file != file } } }
    override fun startCheck(seconds: Int, forFriend: Boolean) {
        checkJob?.cancel()
        checkRun.value = CheckRunUi(seconds, now(), analysing = false, result = null, error = null)
        setRawSensors(setOf(Sensor.PPG, Sensor.ACCEL), true)
        checkJob = scope.launch {
            val stream = DemoLiveStream()
            val live = launch { while (isActive) { stream.next(); liveCheck.value = withContext(Dispatchers.Default) { dev.heartline.analytics.liveCheck(stream.samples.recording()) }; delay(1000) } }
            delay(seconds * 1000L)
            live.cancel()
            checkRun.update { it?.copy(analysing = true) }
            delay(1200)
            setRawSensors(sensors.value.selected, false)
            val s = demoSession("c-${now()}")
            checkRun.update { it?.copy(analysing = false, result = s) }
            liveCheck.value = null
            checks.update { listOf(CheckUi(s.id, s.start, seconds, s.hr, s.rmssd, s.rhythm)) + it }
        }
    }

    override fun cancelCheck() { checkJob?.cancel(); checkRun.value = null; liveCheck.value = null; setRawSensors(sensors.value.selected, false) }
    override fun vibrate() = addEvent("Watch vibrated")
    override fun sendNotification(title: String, body: String, kind: NotifyKind, asPackage: String) = addEvent("Sent notification: $title")
    override fun refreshTemperature() {}
    override fun syncNow() {
        scope.launch {
            sync.update { it.copy(running = true, message = "Syncing activity…") }
            delay(1500)
            sync.update { SyncUi(false, now(), now(), "Up to date") }
        }
    }
    override fun setWatchClock() = addEvent("Watch clock set")
    override fun applyWatchSetting(key: String, value: Any) {
        watchSettings.update { list -> list.map { if (it.key == key) it.copy(value = value) else it } }
    }
    override fun saveProfile(profile: ProfileUi) = prefs.update { it.copy(profile = profile) }
    override fun setTheme(mode: ThemeMode) = prefs.update { it.copy(theme = mode) }
    override fun setMetric(metric: Boolean) = prefs.update { it.copy(metric = metric) }
    override fun setForwarding(update: ForwardingUi) = prefs.update { it.copy(forwarding = update) }
    override fun saveWatchKey(mac: String, keyHex: String): String? {
        if (!Regex("[0-9a-fA-F]{32}").matches(keyHex.trim().removePrefix("0x"))) return "The key is 32 hex characters, like 7ff5d4a1…"
        prefs.update { it.copy(watchMac = mac) }
        return null
    }
    override fun finishOnboarding() = prefs.update { it.copy(onboarded = true) }
    override fun importPcData(uri: Uri) = addEvent("Imported PC data")
    override val gymLog = MutableStateFlow<List<LoggedSet>>(emptyList())
    override val gymImport = MutableStateFlow<String?>(null)
    override fun importGymLog(uris: List<Uri>) = addEvent("Imported gym log")
    override fun saveTreadmill(workoutStart: Long, workoutEnd: Long, speedKmh: Double, inclinePct: Double) = addEvent("Saved treadmill settings")
    override fun exportData(uri: Uri) = addEvent("Exported data")
    override fun recordingAudio(file: String): Uri? = null

    private val bengaluru = PlaceUi("Bengaluru", "Karnataka, India", 12.97, 77.59)
    override val weather = MutableStateFlow(WeatherUi(true, bengaluru, false, 24, "Partly cloudy", 29, 19, now() - 1200, now() - 1180))
    override val phoneLink = MutableStateFlow(PhoneLinkUi(musicEnabled = true, musicAccess = true, nowPlaying = "Kesariya, Arijit Singh"))
    override suspend fun searchPlaces(query: String): List<PlaceUi> =
        if (query.isBlank()) emptyList() else listOf(bengaluru, PlaceUi("Bengaluru Rural", "Karnataka, India", 13.28, 77.53)).filter { it.name.contains(query, true) }
    override val alexaSettings = MutableStateFlow(AlexaSettings())
    override fun updateAlexaSettings(change: (AlexaSettings) -> AlexaSettings) { alexaSettings.update { change(it).clamped() } }
    override val alexaTurns = MutableStateFlow(listOf(TurnRecord(System.currentTimeMillis() - 600_000, "Watch", "How did I sleep?", 2.1, 900,
        "You are the voice assistant...", 0, listOf(RoundLog("nvidia/nemotron-3.5-super-vl:free", 1, "off", 2100, 2900, 40,
            listOf(ToolCallLog("get_sleep", "{\"date\":\"today\"}", "Sleep 23:40 to 06:55: 6 h 50 min asleep", 12)), null),
            RoundLog("nvidia/nemotron-3.5-super-vl:free", 1, "off", 1800, 3100, 60, emptyList(), "You slept 6 h 50 min with 1 h 20 min deep.")),
        "You slept 6 h 50 min with 1 h 20 min deep.", "Reply on the watch", null, 5200, null)))
    override fun clearAlexaTurns() { alexaTurns.value = emptyList() }
    override val insights = MutableStateFlow(InsightsUi(InsightReport(System.currentTimeMillis() / 1000 - 3600, "demo", "Sleep is your lever this week.",
        listOf(Insight("sleep", "Short nights add up", "You averaged 5.3 h over 14 nights, 1.5 h under your best weeks.", "Aim for lights out by 23:30.", "watch")))))
    override fun refreshInsights(model: ModelRef?) {}
    override suspend fun insightsPreview() = HealthInsights(HealthTools(this),
        AiStore({ null }, { _, _ -> })).preview()
    override val insightsSettings = MutableStateFlow(InsightsSettings())
    override fun setInsightsSettings(s: InsightsSettings) { insightsSettings.value = s }
    private val demoRefs = listOf(ModelRef("openrouter", "nvidia/nemotron-3.5-super-vl:free"), ModelRef("openrouter", "google/gemma-4-31b-it:free"),
        ModelRef("gemini", "gemini-3.8-flash"), ModelRef("gemini", "gemini-3.8-flash-lite"), ModelRef("gemini", "gemini-3.5-transcribe-live"))
    override val aiSetup = MutableStateFlow(AiSetup(
        AiSetup.defaultProviders().map { if (it.id == "openrouter") it.copy(keys = listOf("…a1f3", "…77c0")) else it.copy(keys = listOf("…9q2e")) },
        demoRefs).let { s -> AiSection.entries.fold(s) { acc, sec ->
            val chain = when (sec) { AiSection.VOICE -> listOf(demoRefs[4]); AiSection.ASSISTANT -> listOf(demoRefs[0], demoRefs[2], demoRefs[1])
                else -> listOf(demoRefs[2], demoRefs[3], demoRefs[0]) }
            acc.withSection(sec, SectionSetup(chain.getOrNull(0), chain.getOrNull(1), chain.getOrNull(2), RetryPolicy.default(sec)))
        } })
    override val aiCatalog = MutableStateFlow(AiCatalog(demoRefs.map { r ->
        CatalogModel(r, r.model.substringAfter('/'), 131_072, tools = !r.model.contains("live"), audio = r.provider == "gemini", live = r.model.contains("live"), free = r.model.endsWith(":free"))
    } + (1..40).map { i -> CatalogModel(ModelRef("openrouter", "vendor$i/model-$i"), "Vendor $i Model", 32_768 * (1 + i % 4), tools = i % 3 != 0, audio = i % 7 == 0, free = i % 2 == 0) },
        mapOf("openrouter" to now() - 7200, "gemini" to now() - 7200)))
    override val aiActivity = MutableStateFlow(listOf(
        AiAttempt(System.currentTimeMillis() - 60_000, "assistant", "openrouter", "nvidia/nemotron-3.5-super-vl:free", 1, "77c0", 0, 1830),
        AiAttempt(System.currentTimeMillis() - 61_000, "assistant", "openrouter", "nvidia/nemotron-3.5-super-vl:free", 0, "a1f3", 0, 420, FailKind.QUOTA, "OpenRouter 429: Rate limit exceeded: free-models-per-day"),
        AiAttempt(System.currentTimeMillis() - 3_600_000, "insights", "gemini", "gemini-3.8-flash", 0, "9q2e", 0, 14_200)))
    override fun aiAddKey(provider: String, key: String) { aiSetup.update { s -> s.provider(provider)?.let { s.withProvider(it.copy(keys = it.keys + "…" + key.trim().takeLast(4))) } ?: s } }
    override fun aiRemoveKey(provider: String, index: Int) { aiSetup.update { s -> s.provider(provider)?.let { s.withProvider(it.copy(keys = it.keys.filterIndexed { i, _ -> i != index })) } ?: s } }
    override fun aiMoveKey(provider: String, index: Int, up: Boolean) {}
    override fun aiSaveProvider(id: String?, kind: ProviderKind, name: String, baseUrl: String): String {
        val pid = id ?: name.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "custom" }
        aiSetup.update { s -> s.withProvider((s.provider(pid) ?: AiProvider(pid, kind, name, baseUrl)).copy(name = name, baseUrl = baseUrl)) }
        return pid
    }
    override fun aiDeleteProvider(id: String) { aiSetup.update { s -> s.copy(providers = s.providers.filter { it.id != id || it.builtIn }) } }
    override fun aiSetPicked(ref: ModelRef, on: Boolean) { aiSetup.update { s -> s.copy(picked = if (on) (s.picked + ref).distinct() else s.picked - ref) } }
    override fun aiSetSection(section: AiSection, setup: SectionSetup) { aiSetup.update { it.withSection(section, setup) } }
    override suspend fun aiRefreshModels(provider: String?) = aiCatalog.value
    override suspend fun aiTestKeys(provider: String): List<String?> = aiSetup.value.provider(provider)?.keys?.mapIndexed { i, _ -> if (i == 0) "Out of quota: Rate limit exceeded: free-models-per-day" else null }.orEmpty()
    override suspend fun aiTrySection(section: AiSection) = "OK from Gemini: gemini-3.8-flash with key 1 in 1.4 s."
    override val alexaTools = listOf(AlexaToolUi("get_sleep", "Health data", "The night's sleep that ended on the morning of a date.", "{}"),
        AlexaToolUi("web_search", "Web", "Search the web.", "{}"), AlexaToolUi("set_timer", "Watch and Heartline actions", "Start a countdown timer on the watch.", "{}"),
        AlexaToolUi("ask_claude", "Claude", "Hand what they just said to Claude, when they ask for it by name.", "{}"))
    override suspend fun alexaPromptPreview(template: String) = AssistantAi.renderPrompt(template,
        AiContext(ZonedDateTime.now(), "62 bpm at 10:02", 4210, null, emptyList(), "10:05", "Readiness: 78 out of 100"))
    override val alexaAlerts = MutableStateFlow(listOf(AlexaAlertUi(1, "Reminder", "reminder at 18:00 to call home", now() + 3600)))
    override fun cancelAlexaAlert(id: Int) { alexaAlerts.update { l -> l.filter { it.id != id } } }
    override fun alexaRecording(name: String): Uri? = null
    override val webSearch = MutableStateFlow(WebSearchUi())
    override fun setWebSearchKey(service: String, key: String) {
        val end = key.trim().takeLast(4).ifEmpty { null }
        webSearch.update { if (service == "exa") it.copy(exaEnd = end) else it.copy(tavilyEnd = end) }
    }
    override val claude = MutableStateFlow(ClaudeUi("x4Qw", listOf(
        ClaudeAsk(System.currentTimeMillis() - 1_500_000, "Ask Claude to add a dark theme to the settings page", ClaudeAsk.State.STARTED, "https://claude.ai/code/session_demo"),
        ClaudeAsk(System.currentTimeMillis() - 90_000_000, "Get Claude to find out why the tests are slow", ClaudeAsk.State.FAILED, note = "You've reached Claude's limit for now. Try again in 25 minutes."))))
    override suspend fun saveClaude(address: String, key: String): String? = when {
        address.isNotBlank() && ClaudeLink.idOf(address) == null -> "That isn't a scheduled task's address."
        ClaudeLink.keyOf(key) == null -> "That isn't a scheduled task's key."
        else -> { claude.update { it.copy(keyEnd = key.trim().takeLast(4)) }; null }
    }
    override fun removeClaude() { claude.update { it.copy(keyEnd = null) } }
    override fun clearClaudeAsks() { claude.update { it.copy(asks = emptyList()) } }
    override suspend fun testAssistantAi(question: String) = "The watch would show: Alarm set for Sat 9:30 AM. (sets a watch alarm)\nOpenRouter took 0.9 s."
    override fun setWeather(enabled: Boolean, place: PlaceUi?) = weather.update { it.copy(enabled = enabled, place = place ?: it.place, useLocation = if (place != null) false else it.useLocation) }
    override fun setWeatherLocation(use: Boolean) = weather.update { it.copy(useLocation = use) }
    override fun refreshWeather() = weather.update { it.copy(updatedAt = now(), sentToWatchAt = now()) }
    override fun setMusicControl(enabled: Boolean) = phoneLink.update { it.copy(musicEnabled = enabled) }
    override val autoCapture = MutableStateFlow(false)
    override fun setAutoCapture(enabled: Boolean) { autoCapture.value = enabled }
    override val watchMenu = MutableStateFlow(WatchCustomizeController.parseMenu(null))
    override fun setWatchMenu(apps: List<MenuAppUi>) { watchMenu.value = apps }
    override fun sendWatchMenu() = addEvent("Sent the watch app list")
    override val vibrations = MutableStateFlow(WatchCustomizeController.parseVibrations(null))
    override fun setVibration(kind: String, profile: String, repeat: Int) = vibrations.update { l -> l.map { if (it.kind == kind) it.copy(profile = profile, repeat = repeat) else it } }
    override fun tryVibration(kind: String, profile: String, repeat: Int) = addEvent("Watch tried a vibration pattern")
    override fun stopFindPhone() = phoneLink.update { it.copy(findPhoneRinging = false) }

    override val alarms = MutableStateFlow(listOf(
        AlarmUi(0, true, 6, 30, setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)),
        AlarmUi(1, false, 8, 0, setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)),
    ))
    override val reminders = MutableStateFlow(ReminderSyncUi(
        enabled = true, permission = true, calendars = listOf(CalendarUi(1, "Personal", "you@example.com"), CalendarUi(2, "Holidays in India", null)),
        selected = setOf(1L), upcoming = listOf(ReminderUi("Dentist", now() + 26 * 3600), ReminderUi("Team sync", now() + 50 * 3600)), lastSync = now() - 600,
    ))
    override fun saveAlarm(alarm: AlarmUi) = alarms.update { list -> (list.filter { it.slot != alarm.slot } + alarm).sortedBy { it.slot } }
    override fun deleteAlarm(slot: Int) = alarms.update { list -> list.filter { it.slot != slot } }
    override fun setReminderSync(enabled: Boolean, calendars: Set<Long>) = reminders.update { it.copy(enabled = enabled, selected = calendars) }

    override val healthConnect = MutableStateFlow(HealthConnectUi(HealthConnectStatus.READY, true, now() - 3600, "Wrote 1,212 heart rate samples, 3 nights of sleep and 7 days of steps"))
    override val background = MutableStateFlow(BackgroundUi(batteryUnrestricted = false, notificationAccess = true, miui = true))
    override val healthConnectPermissions: Set<String> = emptySet()
    override fun setHealthConnect(enabled: Boolean) = healthConnect.update { it.copy(enabled = enabled) }
    override fun exportHealthConnectNow() = healthConnect.update { it.copy(lastExport = now()) }
    override fun refreshBackground() {}

    override val captureRun = MutableStateFlow<CaptureRunUi?>(null)
    override val captures = MutableStateFlow(listOf(CaptureItemUi("demo-gym", "Gym", now() - 7200, 3600, 128, 14, 96.0),
        CaptureItemUi("demo-run", "Run", now() - 86_400 - 3 * 3600, 3600, 148, null, 142.0)))
    override fun startCapture(label: String, minutes: Int, forFriend: Boolean, phoneGps: Boolean) {
        captureRun.value = CaptureRunUi(label, now(), minutes * 60, 92, 0, 0, gps = if (phoneGps) GpsLiveUi(312, 1184.0, 402.0, 4f, 1, 441.0) else null)
    }
    override val linkPausedUntil = MutableStateFlow<Long?>(null)
    override fun pauseLink(minutes: Int?) { linkPausedUntil.value = minutes?.let { System.currentTimeMillis() + it * 60_000L } }
    override val phoneGps = MutableStateFlow(true)
    override fun setPhoneGps(enabled: Boolean) { phoneGps.value = enabled }
    override fun stopCapture() { captureRun.value = null }
    override suspend fun captureDetail(id: String): CaptureAnalysisUi? = if (id == "demo-run") demoRunCapture(now() - 86_400 - 3 * 3600) else demoCapture()
    override fun deleteCapture(id: String) = captures.update { l -> l.filter { it.id != id } }
    override suspend fun savedCaptureCoach(id: String): CoachUi? = null
    override suspend fun captureCoach(id: String, facts: String, refresh: Boolean) = CoachUi(
        "A steady session: every working set reached its target and rests stayed near three minutes. The last set of each lift was the hardest.",
        listOf("Bench press: stay at the same load and aim for one more rep on the last set."), "demo", System.currentTimeMillis() / 1000)
    override val probe = MutableStateFlow<List<String>>(emptyList())
    override val watchReadback = MutableStateFlow<Set<String>?>(null)
    override val overnight = MutableStateFlow(OvernightUi())
    override val hrvCheck = MutableStateFlow<HrvCheckUi?>(null)
    override fun stopHrvCheck() { hrvCheck.value = null }
    override val notes = MutableStateFlow("")
    override fun saveNotes(text: String) { notes.value = text }
    override fun setHrvSchedule(night: Boolean, everyMin: Int, lengthMin: Int) {
        overnight.value = if (night) overnight.value.copy(nightEvery = everyMin, nightLen = lengthMin) else overnight.value.copy(dayEvery = everyMin, dayLen = lengthMin)
    }
    override fun setDayCheckAlert(enabled: Boolean) { overnight.value = overnight.value.copy(dayAlert = enabled) }
    override fun setAllDayHrv(enabled: Boolean) { overnight.value = overnight.value.copy(allDay = enabled, dayStatus = if (enabled) "Waiting for a minute without steps" else "Off") }
    override fun setOvernight(enabled: Boolean) { overnight.value = overnight.value.copy(enabled = enabled, status = if (enabled) "Waiting for the night window" else "Off") }
    override fun readWatchSettings() {
        watchReadback.value = SETTINGS.filter { it.target == SettingTarget.SERVICE }.map { it.key }.toSet() +
            setOf("stress_monitoring", "lift_wrist", "lift_wrist_when", "lift_wrist_sensitive")
    }
    override fun probeUnknownSensors() { probe.value = listOf("mask 0x04: nothing", "mask 0x80: nothing") }

    private fun addEvent(msg: String) = events.update { listOf(EventUi(now(), false, false, msg)) + it }

    // ---------- synthetic content ----------

    private fun demoHr(): List<HrPoint> {
        val t0 = now() - 3600
        return (0 until 3600 step 20).map { HrPoint(t0 + it, (66 + 8 * sin(it / 900.0) + rnd.nextDouble(-3.0, 3.0)).roundToInt()) }
    }

    private fun demoToday() = TodayUi(
        readiness = 74, readinessLabel = "Readiness",
        recommendation = "You recovered well. A moderate session fits today; keep the hard effort under an hour.",
        strain = 9.4, sleepScore = 81, bodyBattery = 63, restingHr = 56,
        factors = listOf(
            Factor("HRV", Impact.POSITIVE, "8% above your 28-day baseline."),
            Factor("Resting heart rate", Impact.NEUTRAL, "matches your baseline at 57 bpm."),
            Factor("Sleep", Impact.POSITIVE, "7 h 12 min with 1 h 24 min of deep sleep."),
            Factor("Training load", Impact.NEGATIVE, "the last 3 days were above your usual load."),
        ),
        alerts = listOf(AlertUi(false, "Late bedtimes", "Three of the last five nights started after 1 AM, which lowers sleep regularity.")),
        lastNight = SleepNightUi(now() - 8 * 3600, now() - 3600, 84, 248, 92, 18),
        stepsToday = 6412, activeMinutes = 47,
        napsToday = demoNaps(LocalDate.now(zone)),
    )

    private fun demoTrends(): TrendsUi {
        val days = (13 downTo 0).map { LocalDate.now(zone).minusDays(it.toLong()) }
        fun s(key: String, title: String, unit: String, lo: Double, hi: Double, base: Double? = null, bars: Boolean = false, accent: Boolean = false) =
            TrendSeries(key, title, unit, days.map { DayPoint(it, rnd.nextDouble(lo, hi)) }, base, bars, accent)
        val sleep = days.map { DayPoint(it, rnd.nextDouble(5.6, 7.9)) }
        val nights = days.map { d ->
            val st = d.atStartOfDay(zone).toEpochSecond() - rnd.nextLong(0, 5400); val h = sleep.first { it.date == d }.value!!
            NightSpan(d, st, st + (h * 3600).toLong() + 1200, (h * 60).roundToInt(), napMin = demoNaps(d).sumOf { it.asleepMin }, naps = demoNaps(d).size)
        }
        return TrendsUi(
            vo2max = 44.6, fitnessAge = 29, sleepRegularity = 78, load7d = 612.0, acwr = 1.18,
            series = listOf(
                s("readiness", "Readiness", "", 52.0, 86.0),
                s("rhr", "Resting heart rate", "bpm", 54.0, 61.0, base = 57.0),
                s("hrv", "HRV", "ms", 38.0, 62.0, base = 48.0),
                TrendSeries("sleep", "Sleep", "h", sleep, null, bars = true),
                s("sleep_score", "Sleep score", "", 62.0, 88.0),
                s("steps", "Steps", "", 3500.0, 12500.0, bars = true),
                s("strain", "Strain", "", 6.0, 16.0, accent = true),
                s("active", "Active time", "min", 25.0, 110.0, bars = true, accent = true),
                s("spo2", "Blood oxygen", "%", 95.0, 98.0),
                s("stress", "Stress", "", 22.0, 48.0, accent = true),
                s("pai", "PAI", "", 40.0, 90.0, bars = true),
                s("temp", "Skin temperature", "°C", 31.0, 33.5),
            ),
            nights = nights,
            // A 34-year-old a little fitter than typical, sleeping irregularly: a few years younger, with room in the rhythm.
            healthAge = healthAge(HealthAgeInput(34, "male", 44.6, Vo2Source.MEASURED, 4,
                57.0, 0.16, 8400.0, 6.9, 58.0, 50.0, 26)),
            healthAgeWeeks = (7 downTo 0).map { w -> HealthAgeWeek(LocalDate.now(zone).with(DayOfWeek.MONDAY).minusWeeks(w.toLong()), 33.9 - (7 - w) * 0.35 + rnd.nextDouble(-0.3, 0.3)) },
        )
    }

    private fun demoChecks(): List<CheckUi> = (0 until 6).map {
        CheckUi("c$it", now() - it * 86400L - 3600, 120, rnd.nextDouble(62.0, 80.0), rnd.nextDouble(38.0, 60.0), if (it == 3) RhythmStatus.IRREGULAR else RhythmStatus.REGULAR)
    }

    fun demoSession(id: String): SessionUi {
        val rr = ArrayList<RrUi>()
        var t = 0.0
        for (i in 0 until 90) {
            val v = 820 + 45 * sin(i / 2.6) + rnd.nextDouble(-18.0, 18.0) + if (i == 31) -260.0 else if (i == 32) 240.0 else 0.0
            t += v / 1000
            rr += RrUi(t, v, i == 31)
        }
        val preview = FloatArray(60 * 25) { i ->
            val ph = (i / 25.0 * 1.22) % 1.0
            ((if (ph < 0.15) ph / 0.15 else exp(-(ph - 0.15) * 4)) * 100 + rnd.nextDouble(-4.0, 4.0)).toFloat()
        }
        return SessionUi(
            id, now() - 600, 75.0, 0.94, 72.8, 44.0, 48.0, 0.21, 96.0, 1.27, 14.2, RhythmStatus.REGULAR, 1,
            listOf("One premature beat with a compensatory pause."), rr, preview, 25.0, rr.map { it.t }.toDoubleArray(),
        )
    }

    private fun demoDay(date: LocalDate): ActivityDayUi {
        val start = date.atStartOfDay(zone).toEpochSecond()
        val mins = (0 until 1440).map { m ->
            val h = m / 60.0
            when {
                h < 7 -> {
                    val c = ((h * 60) % 90)
                    MinuteUi(start + m * 60, if (c < 20) MinuteState.SLEEP_LIGHT else if (c < 50) MinuteState.SLEEP_DEEP else if (c < 70) MinuteState.SLEEP_LIGHT else MinuteState.SLEEP_REM, 0, 52 + rnd.nextInt(6))
                }
                // An afternoon nap on nap days: drifting off, light, a little deep, REM, then up.
                hasNap(date) && h >= 14.0 && h < 14.0 + 40 / 60.0 -> {
                    val n = m - 14 * 60
                    MinuteUi(start + m * 60, when { n < 4 -> MinuteState.IDLE; n in 18 until 24 -> MinuteState.SLEEP_DEEP; n >= 32 -> MinuteState.SLEEP_REM; else -> MinuteState.SLEEP_LIGHT }, 0,
                        if (n < 4) 64 + rnd.nextInt(4) else 54 + rnd.nextInt(5))
                }
                h in 8.0..8.6 || h in 18.0..19.2 -> MinuteUi(start + m * 60, MinuteState.ACTIVE, 70 + rnd.nextInt(50), 100 + rnd.nextInt(30))
                h in 22.5..23.2 -> MinuteUi(start + m * 60, MinuteState.NOT_WORN, 0, null)
                else -> MinuteUi(start + m * 60, MinuteState.IDLE, if (rnd.nextDouble() < 0.08) rnd.nextInt(30) else 0, 62 + rnd.nextInt(12))
            }
        }
        val run = demoRunWalk(2700)
        val track = (0 until 45 * 60 step 10).map { HrPoint(start + 18 * 3600 + it, run.hr[it] + rnd.nextInt(4)) }
        return ActivityDayUi(
            date, mins, mins.sumOf { it.steps }, mins.count { it.state == MinuteState.ACTIVE }, 420, 1395, 51, 71, 162,
            SleepNightUi(start, start + 7 * 3600, 84, 248, 92, 18),
            listOf(WorkoutUi(start + 18 * 3600, 2700, "Outdoor run", 148, 172, 412, 5980, 5210, track,
                (0..180).map { i -> val a = i / 180.0 * 2 * Math.PI; RoutePoint(i * 15, 12.9716 + 0.006 * Math.sin(a) + 0.0015 * Math.sin(3 * a), 77.5946 + 0.009 * Math.cos(a), 900.0 + 6 * Math.sin(2 * a)) },
                detail = run.detail(track.map { TrackPoint((it.ts - start - 18 * 3600).toInt(), it.bpm) }))),
            naps = demoNaps(date),
        )
    }

    /** Naps on two days in three, and always today, so the Sleep page and Today show one. */
    private fun hasNap(date: LocalDate) = date == LocalDate.now(zone) || date.toEpochDay() % 3 != 1L
    private fun demoNaps(date: LocalDate): List<Nap> {
        if (!hasNap(date)) return emptyList()
        val t = date.atStartOfDay(zone).toEpochSecond() + 14 * 3600
        return listOf(Nap(t, t + 40 * 60, 36, 6, 24, 6, lowHr = 54, avgHr = 57))
    }

    /** Movement and positions from the real calculation, over a night of turns every 30 to 80 minutes. */
    override suspend fun sleepMovement(start: Long, end: Long): SleepMovement {
        val r = Random(start / 3600)
        val turns = generateSequence(start + r.nextLong(1800, 4800)) { it + r.nextLong(1800, 4800) }.takeWhile { it < end - 600 }.toList()
        val minutes = (start until end step 60).map { ts ->
            val i = if (turns.any { ts in it until it + 120 }) 20 + r.nextInt(30) else if (r.nextDouble() < 0.03) 4 else 0
            MinuteSample(ts, 0, i, 0, 55, 1, 0, 0, "sleep_light")
        }
        // On the back, either side, the front: each still stretch lies in one of the night's few positions.
        val facings = listOf(doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.96, 0.0, 0.28), doubleArrayOf(-0.96, 0.0, 0.28), doubleArrayOf(0.0, 0.2, -0.98))
        val count = 2 + r.nextInt(3)
        val poses = (listOf(start) + turns).map { t -> val f = facings[r.nextInt(count)]; WristPose(t + 600, f[0], f[1], f[2]) }
        return dev.heartline.analytics.sleepMovement(minutes, start, end, poses)
    }

    /** A full day with the shapes a real one has: sleep dip, morning walk, desk stress, evening run. */
    private fun demoHealthDay(date: LocalDate): HealthDayUi {
        val day = demoDay(date); val start = date.atStartOfDay(zone).toEpochSecond()
        val r = Random(date.toEpochDay())
        val hr = day.minutes.mapNotNull { m -> m.hr?.let { SeriesPoint(m.ts.toDouble(), it.toDouble()) } } +
            day.workouts.flatMap { w -> w.track.map { SeriesPoint(it.ts.toDouble(), it.bpm.toDouble()) } }
        val hrs = hr.sortedBy { it.t }
        fun hours(series: List<SeriesPoint>, sum: Boolean = false) = (0 until 24).map { h ->
            val v = series.filter { ((it.t - start) / 3600).toInt() == h }.map { it.v }
            if (v.isEmpty()) HourStatUi(h, null, null, null, if (sum) 0.0 else null) else HourStatUi(h, v.min(), v.average(), v.max(), if (sum) v.sum() else null)
        }
        val stress = (7 * 60 until 23 * 60 step 5).map { m ->
            val h = m / 60.0
            val base = when { h < 9 -> 28.0; h < 13 -> 52.0; h < 14 -> 35.0; h < 18 -> 61.0; h < 19.5 -> 74.0; else -> 30.0 }
            SeriesPoint(start + m * 60.0, (base + 12 * sin(m / 37.0) + r.nextInt(-8, 9)).coerceIn(1.0, 100.0))
        }
        val spo2 = (0 until 7 * 60 step 10).map { m -> SeriesPoint(start + m * 60.0, (96.5 + 1.5 * sin(m / 50.0) - (if (m in 180..200) 4.0 else 0.0) + r.nextDouble(-1.0, 1.0)).coerceAtMost(100.0)) }
        val temp = (0 until 1440).filter { it !in (22 * 60 + 30)..(23 * 60 + 12) }.map { m ->
            val h = m / 60.0; val skin = if (h < 7) 34.2 + 0.4 * sin(h) else 32.3 + 0.8 * sin(h / 2.3) - (if (h in 18.0..19.2) 1.6 else 0.0)
            SeriesPoint(start + m * 60.0, skin + r.nextDouble(-0.15, 0.15))
        }
        val steps = day.minutes.filter { it.steps > 0 }.map { SeriesPoint(it.ts.toDouble(), it.steps.toDouble()) }
        fun bands(v: List<Double>, defs: List<Triple<String, Int, Int>>, perPoint: Int) = defs.map { (n, lo, hi) -> BandTimeUi(n, lo, hi, v.count { it >= lo && it <= hi } * perPoint) }
        val maxHr = 193
        val zones = listOf(1 to "Warm-up", 2 to "Fat burn", 3 to "Aerobic", 4 to "Anaerobic", 5 to "Max").map { (z, n) ->
            val lo = (maxHr * (z + 4) / 10.0).toInt(); val hi = if (z == 5) null else (maxHr * (z + 5) / 10.0).toInt()
            ZoneTimeUi(z, n, lo, hi, hrs.count { it.v >= lo && (hi == null || it.v < hi) } * 60)
        }
        return HealthDayUi(date, start, hrs, 1340, 54, hrs.minOf { it.v }.toInt(), hrs.map { it.v }.average().roundToInt(), hrs.maxOf { it.v }.toInt(),
            zones, hours(hrs), 6,
            stress, stress.map { it.v }.average().roundToInt(), stress.maxOf { it.v }.toInt(),
            bands(stress.map { it.v }, listOf(Triple("Relaxed", 1, 39), Triple("Normal", 40, 59), Triple("Medium", 60, 79), Triple("High", 80, 100)), 5), hours(stress),
            spo2, spo2.map { it.v }.average(), spo2.minOf { it.v }, bands(spo2.map { it.v }, listOf(Triple("Normal", 95, 100), Triple("Slightly low", 90, 94), Triple("Low", 70, 89)), 10),
            temp, temp.map { SeriesPoint(it.t, it.v - 2.1) }, temp.map { it.v }.average(), temp.minOf { it.v }, temp.maxOf { it.v },
            steps, day.steps, hours(steps, sum = true), 6420, 2140, day.activeMinutes, day.wornMinutes,
            8.4, 63.0, day.minutes, day.sleep, day.workouts).copy(naps = day.naps)
    }

    private fun demoGps() = GpsUi(
        fix = false, satsUsed = 0,
        sats = listOf(SatUi("05", "GPS", 62.0, 40.0, 41.0), SatUi("12", "GPS", 28.0, 300.0, 33.0), SatUi("18", "GPS", 15.0, 120.0, null),
            SatUi("24", "GPS", 45.0, 210.0, 22.0), SatUi("65", "GLONASS", 35.0, 80.0, 19.0), SatUi("72", "GLONASS", 10.0, 250.0, null)),
        lat = null, lon = null, altM = null, speedMps = null, hdop = 2.2, utc = null,
    )

    private fun demoSettings(): List<WatchSettingUi> {
        val values = mapOf<String, Any>("hr_interval" to 1, "hr_sleep_detection" to true, "stress_monitoring" to true, "hr_alert" to false,
            "hr_alert_threshold" to 150, "lift_wrist" to true, "inactivity_warnings" to false, "time_24h" to true,
            "lift_wrist_when" to "always", "screen_timeout" to 10, "auto_brightness" to true, "brightness" to 60, "aod_mode" to "auto",
            "aod_start" to "07:00", "aod_end" to "22:00", "notification_vibration" to true, "system_vibration" to true, "offline_voice" to "off",
            "language" to "auto", "wear_location" to "left", "step_goal" to 8000)
        return SETTINGS.map { s -> WatchSettingUi(s.key, s.label, s.type, values[s.key] ?: settingDefault(s.key), s.options.map { it.value to it.label }, s.min, s.max,
            settingSection(s)) }
    }
}
