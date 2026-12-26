@file:Suppress("MissingPermission")
package dev.heartline.ble

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Context
import dev.heartline.data.KeyStore
import dev.heartline.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.*
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One instance belongs to WatchService. Its own jobs, and commands sent through WatchService.command, run on the
 * service's serial dispatcher (see the note above [replies]). */
class WatchConnection(
    private val context: Context,
    private val scope: CoroutineScope,
    private val persistence: WatchPersistence,
    private val keys: KeyStore = KeyStore(context),
) {
    private val link = MutableStateFlow(ConnectionStatus())
    val connection = link.asStateFlow()
    private val readyState = MutableStateFlow(false)
    val ready = readyState.asStateFlow()
    private val batteryState = MutableStateFlow<BatteryInfo?>(null)
    val battery = batteryState.asStateFlow()
    private val infoState = MutableStateFlow<Map<String, String>>(emptyMap())
    val deviceInfo = infoState.asStateFlow()
    private val hrState = MutableStateFlow(HrStatus())
    val heartRate = hrState.asStateFlow()
    private val stepsState = MutableStateFlow<StepsNow?>(null)
    val steps = stepsState.asStateFlow()
    private val syncState = MutableStateFlow(SyncStatus())
    val sync = syncState.asStateFlow()
    private val rawState = MutableStateFlow(RawStatus())
    val raw = rawState.asStateFlow()
    private val rawEvents = MutableSharedFlow<RawUpdate>(extraBufferCapacity = 1024)
    val rawUpdates = rawEvents.asSharedFlow()
    private val timedEvents = MutableSharedFlow<TimedSamples>(extraBufferCapacity = 1024)
    /** Raw samples as they are written to the recording, with their times (for the live heart check). */
    val rawTimed = timedEvents.asSharedFlow()
    private val gpsState = MutableStateFlow<GpsState?>(null)
    val gps = gpsState.asStateFlow()
    private val watchEvents = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
    private val decoder2021 = Chunked2021Decoder()
    private var handle2021 = 0
    private val messages2021 = MutableSharedFlow<Message2021>(extraBufferCapacity = 256)
    /** Complete messages the watch sends on the 2021 chunked channel (Alexa is endpoint 0x0011). */
    val chunked2021: SharedFlow<Message2021> = messages2021
    val deviceEvents = watchEvents.asSharedFlow()
    private val actions = Mutex()
    private val sends2021 = Mutex()
    private val syncLock = Mutex()
    /** Raw data can keep streaming; defer alerts during command batches and history/firmware transfers. */
    val canNotify: Boolean get() = ready.value && !actions.isLocked && !syncLock.isLocked
    // Commands should come through WatchService.command (the service's serial dispatcher), as the controllers' do. State
    // that notifications and commands both touch stays safe to share between threads anyway, so a caller that slips
    // past that rule can't corrupt it.
    private val replies = java.util.concurrent.ConcurrentHashMap<UUID, Channel<GattNotification>>()
    @Volatile private var client: GattClient? = null
    private var runner: Job? = null
    private var ping: Job? = null
    private var watchdog: Job? = null
    private var callEnd: Job? = null
    @Volatile private var recording: RawRecording? = null
    @Volatile private var wantConnected = false
    @Volatile private var wantHr = false
    @Volatile private var wantRaw = false
    private var mac: String? = null
    private val quietReconnects = QuietReconnects()
    private var reconnectNotice: Job? = null
    init {
        scope.launch {
            while (isActive) {
                delay(60 * 60_000L)
                quietReconnects.summary()?.let { log("info", it) }
            }
        }
    }
    /** Successful transfers only; WatchService launches export outside the BLE command queue. */
    var onSuccessfulSync: (() -> Unit)? = null

    fun connect(mac: String) {
        wantConnected = true; this.mac = mac
        if (runner?.isActive == true) return
        // A runner that is still stopping (a disconnect cancelled it, or the disconnect itself was cancelled) must finish
        // first: its cleanup closes and clears [client], which would otherwise close the new runner's connection.
        val stopping = runner
        runner = scope.launch {
            stopping?.join()
            var failures = 0
            var lastError: String? = null
            while (isActive && wantConnected) {
                var receiver: Job? = null
                try {
                    link.value = ConnectionStatus(ConnectionState.CONNECTING, error = lastError)
                    val adapter = context.getSystemService(BluetoothManager::class.java).adapter ?: error("Bluetooth unavailable")
                    if (!adapter.isEnabled) {
                        // Wait quietly instead of failing every few seconds; one log line per outage.
                        link.value = ConnectionStatus(ConnectionState.ERROR, error = BLUETOOTH_OFF)
                        if (lastError != BLUETOOTH_OFF) { log("warn", "Bluetooth is off. Heartline reconnects when it's back on."); lastError = BLUETOOTH_OFF }
                        while (!adapter.isEnabled) delay(2000)
                        link.value = ConnectionStatus(ConnectionState.CONNECTING, error = lastError)
                    }
                    val key = keys.load() ?: error("Save the watch key first")
                    var c = GattClient(context); client = c
                    try { c.connect(remoteDevice(adapter, mac)) }
                    catch (e: Exception) { dev.heartline.ble.rethrowIfCancelled(e);
                        c.close()
                        link.value = ConnectionStatus(ConnectionState.SCANNING, error = lastError)
                        val found = scan(mac)
                        // While its bonded phone (Zepp) is connected the watch still advertises, but non-connectably:
                        // scanners see it and every connection attempt times out. Say so instead of retrying blind.
                        if (!found.isConnectable) throw IllegalStateException(WATCH_BUSY)
                        val device = found.device
                        link.value = ConnectionStatus(ConnectionState.CONNECTING, error = lastError)
                        c = GattClient(context); client = c
                        // Connectable and in range, yet refused: most often another phone grabbed it in between.
                        try { c.connect(device) } catch (e: Exception) { dev.heartline.ble.rethrowIfCancelled(e); throw IllegalStateException(WATCH_BUSY, e) }
                    }
                    c.discoverServices(); c.connectionPriority()
                    receiver = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try { c.notifications.collect { receive(it) } }
                        catch (e: Exception) { dev.heartline.ble.rethrowIfCancelled(e); log("error", "Notification processing failed: ${e.message}"); c.close() }
                    }
                    link.value = ConnectionStatus(ConnectionState.AUTHENTICATING)
                    route(setOf(Uuids.AUTH)) { channel ->
                        c.enableNotification(Uuids.AUTH)
                        try {
                            c.write(Uuids.AUTH, Auth.REQUEST_RANDOM)
                            c.write(Uuids.AUTH, Auth.response(key, reply(c, channel, 10_000).value))
                            check(Auth.isSuccess(reply(c, channel, 10_000).value)) { "Authentication rejected; the key may be stale" }
                        } finally { key.fill(0); c.enableNotification(Uuids.AUTH, false) }
                    }
                    link.value = ConnectionStatus(ConnectionState.CONNECTED, now())
                    failures = 0; lastError = null
                    optional("Battery read") { readBattery() }
                    val info = linkedMapOf<String, String>()
                    for ((name, uuid) in DEVICE_INFO) optional("Read $name") { info[name] = decodeInfo(c.read(uuid)) }
                    infoState.value = info
                    optional("Live steps/events") {
                        stepsState.value = parseRealtimeSteps(c.read(Uuids.REALTIME_STEPS))
                        c.enableNotification(Uuids.REALTIME_STEPS); c.enableNotification(Uuids.DEVICE_EVENT)
                    }
                    optional("Workout status") { c.enableNotification(Uuids.WORKOUT_STATUS) }
                    // Charging starts and stops arrive here; without it the 30-minute read left "charging" showing.
                    optional("Battery") { batteryState.value = parseBattery(c.read(Uuids.BATTERY)); c.enableNotification(Uuids.BATTERY) }
                    optional("2021 channel") { c.enableNotification(Uuids.CHUNKED_2021_READ) }
                    // Listen on every other notifying characteristic too: the watch can only send on subscribed ones,
                    // and features like Alexa or workout status may use characteristics nobody has mapped.
                    for ((service, uuid) in c.notifiable()) if (uuid !in handledNotifications) optional("Listen $uuid") {
                        c.enableNotification(uuid); log("info", "Listening on ${uuid.toString().substring(4, 8)} (service ${service.toString().substring(4, 8)})")
                    }
                    if (wantHr) setLiveHr(true)
                    if (wantRaw) startRaw(rawState.value.sensors)
                    readyState.value = true
                    reconnectNotice?.cancel(); reconnectNotice = null
                    for (message in quietReconnects.authenticated(android.os.SystemClock.elapsedRealtime())) log("info", message)
                    c.disconnected.await()?.message?.takeIf { it.startsWith(GattClient.DEAD_LINK) }
                        ?.let { log("warn", "$it. Connecting again.") }
                    quietReconnects.dropped(android.os.SystemClock.elapsedRealtime())
                    reconnectNotice?.cancel()
                    reconnectNotice = scope.launch {
                        delay(30_001)
                        quietReconnects.overdue(android.os.SystemClock.elapsedRealtime())?.let { log("warn", it) }
                    }
                } catch (e: Exception) { dev.heartline.ble.rethrowIfCancelled(e);
                    link.value = ConnectionStatus(ConnectionState.ERROR, error = e.message)
                    // Retries repeat the same failure every backoff step; log it once until something changes.
                    if (e.message != lastError) log("error", "Connection failed: ${e.message}")
                    lastError = e.message
                } finally {
                    withContext(NonCancellable) {
                        readyState.value = false
                        ping?.cancel(); watchdog?.cancel(); callEnd?.cancel()
                        client?.close(); client = null; receiver?.cancelAndJoin()
                        closeRecording()
                        hrState.update { it.copy(streaming = false) }
                        if (link.value.state != ConnectionState.ERROR) link.value = ConnectionStatus()
                    }
                }
                if (wantConnected) delay(SyncPolicy.reconnectDelay(failures++))
            }
        }
    }
    suspend fun disconnect() {
        reconnectNotice?.cancel(); reconnectNotice = null; quietReconnects.clearPending()
        wantConnected = false; wantHr = false; wantRaw = false
        if (link.value.state == ConnectionState.CONNECTED) {
            try {
                withTimeout(5000) {
                    if (hrState.value.streaming) setLiveHr(false)
                    if (rawState.value.streaming) stopRaw()
                }
            } catch (e: CancellationException) { if (e !is TimeoutCancellationException) throw e }
            catch (e: Exception) { log("warn", "Stopping streams: ${e.message}") }
        }
        val stopping = runner
        stopping?.cancelAndJoin()
        // connect() may have started a new runner while this one was stopping; that one stays.
        if (runner === stopping) { runner = null; link.value = ConnectionStatus() }
        log("info", "Disconnected")
    }
    /** The watch uses a random static address (top two bits set); a plain getRemoteDevice assumes a public one. */
    private fun remoteDevice(adapter: android.bluetooth.BluetoothAdapter, mac: String): BluetoothDevice {
        val random = (mac.substring(0, 2).toInt(16) and 0xC0) == 0xC0
        return if (random && android.os.Build.VERSION.SDK_INT >= 33) adapter.getRemoteLeDevice(mac, BluetoothDevice.ADDRESS_TYPE_RANDOM)
        else adapter.getRemoteDevice(mac)
    }
    private suspend fun scan(mac: String): ScanResult = withTimeoutOrNull(15_000) {
        suspendCancellableCoroutine<ScanResult> { continuation ->
            val scanner = checkNotNull(context.getSystemService(BluetoothManager::class.java).adapter.bluetoothLeScanner) { "Bluetooth scanner unavailable" }
            val callback = object : ScanCallback() {
                override fun onScanResult(type: Int, result: ScanResult) {
                    if (continuation.isActive) { scanner.stopScan(this); continuation.resume(result) }
                }
                override fun onScanFailed(code: Int) { if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Scan failed: $code")) }
            }
            continuation.invokeOnCancellation { scanner.stopScan(callback) }
            scanner.startScan(listOf(ScanFilter.Builder().setDeviceAddress(mac).build()), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        }
    } ?: error(NOT_FOUND)
    private fun requireClient(): GattClient {
        check(link.value.state == ConnectionState.CONNECTED) { "The watch is not connected" }
        return client ?: error("The watch is not connected")
    }
    private suspend fun receive(n: GattNotification) {
        replies[n.uuid]?.let { it.send(n); return }
        when (n.uuid) {
            Uuids.HR_MEASURE -> {
                val bpm = parseHeartRate(n.value)
                if (bpm > 0) { val ts = System.currentTimeMillis() / 1000.0; persistence.heartRate(ts, bpm); hrState.update { it.copy(bpm = bpm, ts = ts.toLong()) } }
            }
            Uuids.REALTIME_STEPS -> parseRealtimeSteps(n.value)?.let { stepsState.value = it }
            !in handledNotifications -> log("info", "Unmapped notification on ${n.uuid.toString().substring(4, 8)}: ${n.value.joinToString("") { "%02x".format(it) }}")
            Uuids.CHUNKED_2021_READ -> {
                val r = decoder2021.feed(n.value)
                // Ack straight away, outside the action lock: the watch gives up on Alexa after about 5 s.
                r.ack?.let { ack -> client?.let { c -> scope.launch { optional("2021 ack") { c.write(Uuids.CHUNKED_2021_READ, ack) } } } }
                r.message?.let { m ->
                    if (m.endpoint != Endpoint2021.ALEXA || (m.payload.firstOrNull()?.toInt() ?: 0) != Alexa.VOICE)
                        log("info", "Watch 2021 message on 0x%04x: %s".format(m.endpoint, m.payload.take(48).joinToString("") { "%02x".format(it) }))
                    messages2021.tryEmit(m)
                }
            }
            Uuids.WORKOUT_STATUS -> {
                log("info", "Watch workout ${workoutStatusName(n.value)} (${n.value.joinToString("") { "%02x".format(it) }})")
            }
            Uuids.BATTERY -> runCatching { parseBattery(n.value) }.getOrNull()?.takeIf { it.level in 0..100 }?.let { batteryState.value = it }
            Uuids.DEVICE_EVENT -> {
                log("info", "Watch event: ${deviceEventName(n.value).replace('_', ' ')}")
                watchEvents.emit(n.value.copyOf())
            }
            Uuids.RAW_DATA -> {
                probeSink?.invoke(n.value)
                val r = recording ?: return
                val packet = parseRaw(n.value)
                // Raw packets are saved to the recording; ones the parser doesn't know are logged so they can be studied.
                if (packet is RawPacket.Unknown) BleLog.note("raw type ${packet.type}: ${n.value.joinToString("") { "%02x".format(it) }}")
                r.feed(packet)
                if (packet is RawPacket.GpsText) gpsState.value = r.gps.state
                rawEvents.emit(RawUpdate(packet))
            }
        }
    }
    private suspend fun <T> route(uuids: Set<UUID>, block: suspend (Channel<GattNotification>) -> T): T {
        val channel = Channel<GattNotification>(Channel.UNLIMITED)
        check(uuids.none { replies.containsKey(it) }) { "A transfer is already listening" }
        uuids.forEach { replies[it] = channel }
        try { return block(channel) } finally { uuids.forEach { replies.remove(it) }; channel.close() }
    }
    private suspend fun reply(c: GattClient, channel: Channel<GattNotification>, timeoutMs: Long): GattNotification = withTimeout(timeoutMs) {
        select {
            channel.onReceive { it }
            c.disconnected.onAwait { error("The watch disconnected during transfer") }
        }
    }
    suspend fun readBattery() = actions.withLock { batteryState.value = parseBattery(requireClient().read(Uuids.BATTERY)) }
    suspend fun setLiveHr(on: Boolean) = actions.withLock {
        wantHr = on
        if (!on && link.value.state != ConnectionState.CONNECTED) { hrState.update { it.copy(streaming = false) }; return@withLock }
        val c = requireClient()
        if (on == hrState.value.streaming) return@withLock
        ping?.cancel()
        if (on) {
            c.enableNotification(Uuids.HR_MEASURE)
            c.write(Uuids.HR_CONTROL, HrCommands.STOP_MANUAL, true)
            c.write(Uuids.HR_CONTROL, HrCommands.START_CONTINUOUS, true)
            ping = scope.launch {
                while (isActive) { delay(10_000); optional("Heart-rate keep-alive") { actions.withLock { c.write(Uuids.HR_CONTROL, HrCommands.PING, true) } } }
            }
        } else { c.write(Uuids.HR_CONTROL, HrCommands.STOP_CONTINUOUS, true); c.enableNotification(Uuids.HR_MEASURE, false) }
        hrState.update { it.copy(streaming = on) }
        log("info", "Live heart rate ${if (on) "started" else "stopped"}")
    }
    suspend fun startRaw(sensors: Set<RawSensor>): File = actions.withLock {
        require(sensors.isNotEmpty()) { "Select at least one sensor" }
        val c = requireClient()
        if (recording != null && rawState.value.sensors == sensors) return@withLock recording!!.file
        if (recording != null) stopRawLocked(c)
        wantRaw = true
        val mode = RawPpgMode(FAST_PPG_ENABLED && RawSensor.PPG in sensors, android.os.SystemClock.elapsedRealtime())
        val r = RawRecording(File(context.filesDir, "raw"), sensors, mode.fast, { timedEvents.tryEmit(it) }) { rawEvents.tryEmit(RawUpdate(levels = listOf(it))) }
        recording = r; gpsState.value = null
        rawState.value = RawStatus(false, sensors, r.file)
        try {
            c.enableNotification(Uuids.RAW_DATA); c.enableNotification(Uuids.RAW_CTRL)
            rawBegin(c, sensors, mode.fast)
            rawState.value = RawStatus(true, sensors, r.file)
            watchdog = scope.launch {
                while (isActive) {
                    delay(200); r.flush()
                    if (mode.retrySlow(android.os.SystemClock.elapsedRealtime(), r.ppgPackets)) {
                        log("warn", "No PPG within 5 s with fast PPG (0x80); retrying raw stream once without 0x80")
                        optional("Slow PPG fallback") { actions.withLock {
                            if (recording === r) {
                                c.write(Uuids.RAW_CTRL, RAW_STOP); delay(300)
                                r.lastKick = System.nanoTime()
                                r.restartClock(false); rawBegin(c, sensors, false)
                            }
                        } }
                    }
                    if (r.hasAudio && (!mode.fast || mode.hasPpg(r.ppgPackets)) &&
                        System.nanoTime() - r.lastMic >= 4_000_000_000 && System.nanoTime() - r.lastKick >= 4_000_000_000) {
                        r.lastKick = System.nanoTime()
                        log("warn", "Microphone went quiet; restarting the raw stream")
                        optional("Microphone restart") { actions.withLock {
                            c.write(Uuids.RAW_CTRL, RAW_STOP); delay(300)
                            mode.began(android.os.SystemClock.elapsedRealtime(), r.ppgPackets)
                            r.restartClock(mode.fast); rawBegin(c, sensors, mode.fast)
                        } }
                    }
                }
            }
            log("info", "Raw stream started: ${r.file.name}")
            r.file
        } catch (e: Throwable) {
            wantRaw = false
            // Cancellation between the three start writes must still stop the watch and index the partial file.
            withContext(NonCancellable) {
                try {
                    if (!c.disconnected.isCompleted) {
                        c.write(Uuids.RAW_CTRL, RAW_STOP)
                        c.enableNotification(Uuids.RAW_CTRL, false); c.enableNotification(Uuids.RAW_DATA, false)
                    }
                } catch (cleanup: Exception) { log("warn", "Raw startup cleanup: ${cleanup.message}") }
                finally { closeRecording() }
            }
            throw e
        }
    }
    private suspend fun rawBegin(c: GattClient, sensors: Set<RawSensor>, fastPpg: Boolean = FAST_PPG_ENABLED,
        commands: () -> List<ByteArray> = { rawStartCommands(rawMask(sensors, fastPpg)) }) {
        for (cmd in commands()) { c.write(Uuids.RAW_CTRL, cmd); delay(400) }
    }
    @Volatile private var probeSink: ((ByteArray) -> Unit)? = null

    /**
     * For finding what undocumented characteristics do (debug builds only call it): reads [uuid], or writes [value] to
     * it, whose answers arrive in the event log as unmapped notifications. Refuses the ones that could lose data or the
     * link: the history transfer (an acknowledgement deletes from the watch), firmware, and pairing.
     */
    suspend fun probeCharacteristic(uuid: UUID, value: ByteArray? = null): ByteArray? = actions.withLock {
        val c = requireClient()
        if (value == null) return@withLock c.read(uuid)
        require(uuid in setOf(Uuids.WORKOUT_STATUS, Uuids.ALERT_LEVEL, Uuids.CHUNKED)) { "Only reading is allowed on $uuid" }
        c.write(uuid, value); null
    }
    /**
     * Starts the raw stream with an arbitrary sensor [mask] for [seconds] and reports what came back: packet types,
     * counts, sizes and a sample of each. Used to find what the undocumented mask bits switch on.
     */
    suspend fun probeRawMask(mask: Int, seconds: Long = 8, rate: Int = 0x19): String = actions.withLock {
        val c = requireClient()
        check(recording == null) { "Stop raw streaming first" }
        val packets = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()
        // Every packet goes to the BLE log with its arrival time, so new channels can be decoded offline.
        probeSink = { packets.add(it); BleLog.note("probe 0x%02x r%02x pkt %s".format(mask, rate, it.joinToString("") { b -> "%02x".format(b) })) }
        try {
            c.enableNotification(Uuids.RAW_DATA); c.enableNotification(Uuids.RAW_CTRL)
            rawBegin(c, setOf()) { rawStartCommands(mask, rate) }
            delay(seconds * 1000)
        } finally {
            withContext(NonCancellable) {
                runCatching { c.write(Uuids.RAW_CTRL, RAW_STOP); c.enableNotification(Uuids.RAW_CTRL, false); c.enableNotification(Uuids.RAW_DATA, false) }
                probeSink = null
            }
        }
        val byType = packets.groupBy { it[0].toInt() and 255 }
        val label = if (rate == 0x19) "mask 0x%02x".format(mask) else "mask 0x%02x rate 0x%02x".format(mask, rate)
        val summary = if (byType.isEmpty()) "$label: nothing" else "$label: " + byType.entries.sortedBy { it.key }.joinToString("; ") { (t, list) ->
            "type 0x%02x x%d (%.0f/s, %s bytes)".format(t, list.size, list.size / seconds.toDouble(), list.map { it.size }.distinct().sorted().take(3).joinToString("/"))
        }
        BleLog.note("probe $summary")
        log("info", "Sensor probe, $summary")
        summary
    }
    suspend fun stopRaw(): File? = actions.withLock {
        wantRaw = false
        val file = recording?.file
        if (link.value.state == ConnectionState.CONNECTED) stopRawLocked(requireClient()) else closeRecording()
        file
    }
    private suspend fun stopRawLocked(c: GattClient) {
        watchdog?.cancel(); watchdog = null
        if (recording == null) return
        try { c.write(Uuids.RAW_CTRL, RAW_STOP); c.enableNotification(Uuids.RAW_CTRL, false); c.enableNotification(Uuids.RAW_DATA, false) }
        finally { withContext(NonCancellable) { closeRecording() } }
    }
    private suspend fun closeRecording() {
        val r = recording ?: return
        recording = null
        rawState.update { it.copy(streaming = false) }
        try { r.close() } catch (e: Exception) { log("warn", "Audio close: ${e.message}") }
        persistence.recording(r.file, r.start, System.currentTimeMillis() / 1000.0 - r.start, r.sensors, r.hasAudio)
    }
    suspend fun vibrate() {
        val c = requireClient()
        actions.withLock { c.write(Uuids.ALERT_LEVEL, ALERT_FIND) }; delay(3000)
        actions.withLock { c.write(Uuids.ALERT_LEVEL, ALERT_OFF) }
    }
    /** The watch's full-screen nudge with a small heart ([WatchIcon.CARE]), for a moment worth seeing at once. */
    suspend fun nudge(title: String, body: String) = notify(title, body, NotificationKind.MESSAGE, "Heartline", WatchIcon.CARE)
    /**
     * A call alert rings for 15 s unless [autoEndCall] is off; then whoever sent it ends it with [endCall] (the call
     * forwarder does when the phone stops ringing), with 2 minutes as a backstop.
     */
    suspend fun notify(title: String, body: String, kind: NotificationKind = NotificationKind.MESSAGE, app: String = "Heartline", icon: Int = WatchIcon.GENERIC,
                       autoEndCall: Boolean = true, stillValid: () -> Boolean = { true }) {
        val c = actions.withLock {
            check(stillValid()) { "Notification delivery age limit expired" }
            val current = requireClient()
            chunks(current, notificationPayload(title, body, kind, app, icon)); current
        }
        if (kind == NotificationKind.CALL) {
            val after = if (autoEndCall) 15_000L else 120_000L
            callEnd?.cancel(); callEnd = scope.launch { delay(after); callEnd = null; if (client === c) optional("End call alert") { endCall() } }
        }
        log("info", "Sent notification: $title")
    }
    suspend fun endCall() { callEnd?.cancel(); callEnd = null; actions.withLock { chunks(requireClient(), CALL_END) } }
    suspend fun sendWeather(weather: WatchWeather, fahrenheit: Boolean = false) = actions.withLock {
        val c = requireClient()
        for (packet in weatherPackets(weather, fahrenheit)) chunks(c, packet.payload, packet.type)
    }
    suspend fun sendMusic(music: WatchMusic, volumePercent: Int) = actions.withLock {
        val c = requireClient()
        chunks(c, musicPayload(music), 3); chunks(c, musicVolumePayload(volumePercent), 3)
    }
    /**
     * A UserInfoModule write on the 2021 channel (endpoint 0x17), for watches without characteristic 0008 (the GTR 2e):
     * waits up to 4 s for the watch's answer and fails unless it is 02 01.
     */
    private suspend fun userInfo2021(payload: ByteArray, what: String) = coroutineScope {
        val reply = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(4000) { chunked2021.first { it.endpoint == Endpoint2021.USER_INFO } }
        }
        send2021(Endpoint2021.USER_INFO, payload)
        val answer = reply.await()?.payload
        check(userInfo2021Accepted(answer)) { "The watch didn't accept $what (${answer?.joinToString("") { "%02x".format(it) } ?: "no answer"})" }
    }
    /** Locks the whole 2021 message: the watch's decoder keeps only one handle, so interleaved frames lose a reply.
     * Separate from the action lock so Alexa acknowledgements do not wait behind history or A-GPS transfers. */
    suspend fun send2021(endpoint: Int, payload: ByteArray, stillValid: () -> Boolean = { true }) = sends2021.withLock {
        check(stillValid()) { "Alexa reply window closed" }
        require(!neverSendTo(endpoint)) { "Heartline never writes to the watch's firmware or pairing service" }
        require(!asksForPasscode(endpoint, payload)) { "That would read the watch's passcode into the log" }
        val c = requireClient()
        handle2021 = (handle2021 + 1) and 255
        for (frame in chunked2021Frames(endpoint, payload, handle2021)) {
            check(stillValid()) { "Alexa reply window closed" }
            c.write(Uuids.CHUNKED_2021_WRITE, frame)
        }
    }
    suspend fun acknowledgeFindPhone() = actions.withLock { requireClient().write(Uuids.CONFIG, FIND_PHONE_ACK) }
    private suspend fun chunks(c: GattClient, payload: ByteArray, type: Int = 0) {
        // watch.py:notify: keep MTU 23 here even after negotiating 247 for raw data.
        for (chunk in chunkedWrites(payload, mtu = 23, type = type)) c.write(Uuids.CHUNKED, chunk)
    }
    suspend fun syncTime() = actions.withLock {
        val c = requireClient(); c.write(Uuids.CURRENT_TIME, currentTimeBytes(ZonedDateTime.now()), true)
        log("info", "Watch clock set: ${parseCurrentTime(c.read(Uuids.CURRENT_TIME))}")
    }
    suspend fun applySetting(key: String, value: Any) = actions.withLock {
        val c = requireClient()
        val valid = validateSetting(key, value)
        // Asked before the write, which can reset it; null when the watch doesn't say.
        val lift = key in WatchConfig.LIFT_KEYS
        val sensitive = if (lift && "lift_wrist_sensitive" in readSettingGroup(WatchConfig.DISPLAY)) persistence.settingValues()["lift_wrist_sensitive"] as? Boolean else null
        val (target, cmd) = settingCommand(key, valid, persistence.settingValues())
        if (target == SettingTarget.HR) c.write(Uuids.HR_CONTROL, cmd, true)
        else if (target == SettingTarget.USER) {
            if (c.has(Uuids.USER_SETTINGS)) c.write(Uuids.USER_SETTINGS, cmd, true)
            else userInfo2021(when (key) {
                "wear_location" -> wearLocation2021(valid == "right")
                "step_goal" -> stepGoal2021((valid as Number).toInt())
                else -> error("No 2021 user-info form for $key")
            }, key)
        }
        else if (target == SettingTarget.SERVICE) {
            val answer = askSettings(cmd) { it.size >= 2 && it[0] == 6.toByte() }
            check(WatchConfig.accepted(answer)) { "The watch didn't accept $key (${answer?.joinToString("") { "%02x".format(it) } ?: "no answer"})" }
            persistence.settingWritten(key, valid)
            log("info", "Set $key to $valid")
            // What it says it is now set to, in case it rounded or changed something else with it.
            WatchConfig.groupOf(key)?.let { readSettingGroup(it) }
            return@withLock
        }
        else route(setOf(Uuids.CONFIG)) { channel ->
            c.enableNotification(Uuids.CONFIG)
            try {
                c.write(Uuids.CONFIG, cmd)
                val answer = reply(c, channel, 3000).value
                checkConfigReply(answer, cmd, key)
            } finally { c.enableNotification(Uuids.CONFIG, false) }
        }
        if (sensitive != null) {
            val answer = askSettings(WatchConfig.liftSensitivity(sensitive)) { it.size >= 2 && it[0] == 6.toByte() }
            if (!WatchConfig.accepted(answer)) log("warn", "Lift to wake's sensitivity may have changed: the watch didn't confirm it")
        }
        persistence.settingWritten(key, valid)
        log("info", "Set $key to ${if (key == "passcode_pin") "a new passcode" else valid}")
    }
    /** Sends [message] to the watch's settings service and waits for the answer [wanted] recognises; null when none comes. */
    private suspend fun askSettings(message: ByteArray, wanted: (ByteArray) -> Boolean): ByteArray? = coroutineScope {
        val reply = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(4000) { chunked2021.first { it.endpoint == Endpoint2021.CONFIG && wanted(it.payload) } }
        }
        send2021(Endpoint2021.CONFIG, message)
        reply.await()?.payload
    }
    /** Reads one group and keeps what it says as the settings' values; returns the keys it reported. */
    private suspend fun readSettingGroup(group: Int): Set<String> {
        val found = askSettings(WatchConfig.read(group)) { WatchConfig.answers(it, group) }?.let { WatchConfig.parse(it) }.orEmpty()
        val known = persistence.settingValues()
        for ((key, value) in found) if (known[key] != value) persistence.settingWritten(key, value)
        return found.keys
    }
    /**
     * Reads the settings the watch can report ([WatchConfig.GROUPS]) into the stored ones, so they show what the watch is
     * set to even when it was changed there. Returns the keys it reported; empty when it answers none.
     */
    suspend fun readSettings(): Set<String> = actions.withLock {
        requireClient()
        WatchConfig.GROUPS.flatMapTo(mutableSetOf()) { readSettingGroup(it) }
    }
    /**
     * The watch answers a CONFIG write with `10 cmd ... status`, echoing any sub-command first (language: `10 06 17 00 01`);
     * status 01 is success (Gadgetbridge's HuamiService.SUCCESS).
     */
    private fun checkConfigReply(answer: ByteArray, cmd: ByteArray, what: String) =
        check(answer.size >= 3 && answer[0] == 0x10.toByte() && answer[1] == cmd[0] && answer.last() == 1.toByte()) {
            "Watch did not accept $what (reply ${answer.joinToString("") { "%02x".format(it) }})"
        }
    /** One CONFIG command that the watch answers with `10 cmd status` (like [applySetting], without storing a setting). */
    suspend fun writeConfig(cmd: ByteArray, what: String) = actions.withLock {
        val c = requireClient()
        route(setOf(Uuids.CONFIG)) { channel ->
            c.enableNotification(Uuids.CONFIG)
            try {
                c.write(Uuids.CONFIG, cmd)
                val answer = reply(c, channel, 3000).value
                checkConfigReply(answer, cmd, what)
            } finally { c.enableNotification(Uuids.CONFIG, false) }
        }
        log("info", "Sent $what")
    }
    /**
     * Ask the watch for a value without changing anything, e.g. `FE 05 01` (is sleep breathing quality on?), and
     * return its raw answer on CONFIG, or null when it doesn't answer. Zepp's two-way settings: `FE id 01` reads,
     * `FE id 00 v` writes.
     */
    suspend fun queryConfig(cmd: ByteArray): ByteArray? = actions.withLock {
        val c = requireClient()
        val answer = route(setOf(Uuids.CONFIG)) { channel ->
            c.enableNotification(Uuids.CONFIG)
            try {
                c.write(Uuids.CONFIG, cmd)
                runCatching { reply(c, channel, 3000).value }.getOrNull()
            } finally { c.enableNotification(Uuids.CONFIG, false) }
        }
        log("info", "Asked ${cmd.joinToString("") { "%02x".format(it) }}: ${answer?.joinToString("") { "%02x".format(it) } ?: "no answer"}")
        answer
    }
    /** The id of the face the watch shows now ([WatchFaceFile.CURRENT_QUERY]), or null when it doesn't say. */
    suspend fun currentWatchFace(): Long? = WatchFaceFile.parseCurrent(queryConfig(WatchFaceFile.CURRENT_QUERY))
    /** Shows a face the watch already has ([WatchFaceFile.switchCommand]); its answer ([WatchFaceFile.switchStatus]). */
    suspend fun switchWatchFace(id: Long): Int? = WatchFaceFile.switchStatus(queryConfig(WatchFaceFile.switchCommand(id)))
    /** The ids of the faces the watch has, in its order ([WatchFaceFile.LIST_QUERY]), or null when it doesn't say. */
    suspend fun watchFaces(): List<Long>? = actions.withLock {
        val c = requireClient()
        route(setOf(Uuids.CONFIG)) { channel ->
            c.enableNotification(Uuids.CONFIG)
            try {
                c.write(Uuids.CONFIG, WatchFaceFile.LIST_QUERY)
                val pieces = mutableListOf<ByteArray>()
                withTimeoutOrNull(5000) {
                    do { val a = reply(c, channel, 5000).value; if (WatchFaceFile.isListPiece(a)) pieces += a }
                    while (pieces.isEmpty() || !WatchFaceFile.isLastPiece(pieces.last()))
                    WatchFaceFile.parseList(pieces)
                }
            } finally { c.enableNotification(Uuids.CONFIG, false) }
        }
    }
    /** Takes the face [id] off the watch ([WatchFaceFile.removeCommand]). */
    suspend fun removeWatchFace(id: Long) = writeConfig(WatchFaceFile.removeCommand(listOf(id)), "the removal of watch face $id")

    /**
     * Sends an A-GPS bundle ([Agps.bundle]) over the firmware-transfer service ([sendFile], type FC). The watch takes
     * about 40 s to unpack it before it answers the last step. Nothing here reboots the watch or touches its firmware.
     * [progress] gets 0 to 100 as the data goes.
     */
    suspend fun uploadAgps(bundle: ByteArray, progress: (Int) -> Unit = {}) = actions.withLock {
        require(bundle.size > 32 && String(bundle, 0, 4, Charsets.US_ASCII) == "UIHH" && bundle[4] == 4.toByte()) { "Not an A-GPS bundle" }
        sendFile(FirmwareTransfer.TYPE_AGPS_UIHH, bundle, "A-GPS", progress)
        log("info", "Sent A-GPS data to the watch (${bundle.size / 1024} KB)")
    }

    private var faceShownAt = 0L
    /** How long a face the watch has just saved is left alone before the next send. A test can change it. */
    @Volatile var faceSettleMs = FACE_SETTLE_MS

    /**
     * Installs a watch face file ([WatchFaceFile]) as Gadgetbridge and Zepp do for the GTR 2 family: after the watch says
     * how much it takes at a time, tell it the face's size and id (`39 00 size32 id32` on CONFIG), then send the file as
     * type 08. The watch saves it, adds it to its faces and shows it. Nothing here touches the firmware. With [more], another
     * follows at once, so the two channels stay open (0.15 s a face); [endFaces] closes them.
     */
    suspend fun installWatchFace(face: ByteArray, more: Boolean = false, progress: (Int) -> Unit = {}) = actions.withLock {
        WatchFaceFile.problem(face)?.let { error(it) }
        // A new face makes the watch close the file of the one it shows. While it was still loading or drawing that one, it
        // dropped the face ("parse dial error" in its log) and once restarted (2026-12-24). So the last one gets its time.
        (faceShownAt + faceSettleMs - android.os.SystemClock.elapsedRealtime()).takeIf { it in 1..faceSettleMs }?.let { delay(it) }
        sendFile(WatchFaceFile.TYPE, face, "Watch face", progress, more) { c, channel ->
            c.write(Uuids.CONFIG, WatchFaceFile.sizeCommand(face))
            // The watch answers 10 39 01 on CONFIG; other CONFIG traffic can come first.
            val answer = withTimeoutOrNull(5000) {
                var a: ByteArray
                do { a = reply(c, channel, 6000).let { if (it.uuid == Uuids.CONFIG) it.value else ByteArray(0) } }
                while (!(a.size >= 3 && a[0] == 0x10.toByte() && a[1] == 0x39.toByte()))
                a
            }
            log("info", "Watch face size and id sent: " + (answer?.joinToString("") { "%02x".format(it) } ?: "no answer"))
            if (dev.heartline.protocol.WatchFaceList.isFullAnswer(answer)) throw dev.heartline.protocol.WatchFaceListFull()
            check(answer == null || answer[2] == 1.toByte()) { "The watch refused the watch face (" + answer!!.joinToString("") { "%02x".format(it) } + ")" }
        }
        faceShownAt = android.os.SystemClock.elapsedRealtime()
        log("info", "Installed a watch face, id ${WatchFaceFile.faceId(face)} (${face.size / 1024} KB)")
    }

    /** Closes what [installWatchFace] left open for more. */
    suspend fun endFaces() = actions.withLock {
        val c = client ?: return@withLock
        for (u in listOf(FirmwareTransfer.CONTROL, Uuids.CONFIG)) if (c.isNotifying(u)) runCatching { c.enableNotification(u, false) }
    }

    /**
     * One file over the firmware-transfer service, as Gadgetbridge's UpdateFirmwareOperation2020 sends it: ask the chunk
     * size, [beforeInfo] (the watch-face size command), describe the file (type, size, CRC-32), start, send each chunk
     * and wait for the watch to ask for the next offset, then complete and finalize.
     */
    private suspend fun sendFile(
        type: Int, data: ByteArray, what: String, progress: (Int) -> Unit,
        more: Boolean = false, beforeInfo: (suspend (GattClient, Channel<GattNotification>) -> Unit)? = null,
    ) {
        check(recording == null) { "Stop the raw sensor recording first" }
        val c = requireClient()
        val ctl = FirmwareTransfer.CONTROL
        route(if (beforeInfo != null) setOf(ctl, Uuids.CONFIG) else setOf(ctl)) { channel ->
            if (!c.isNotifying(ctl)) c.enableNotification(ctl)
            if (beforeInfo != null && !c.isNotifying(Uuids.CONFIG)) c.enableNotification(Uuids.CONFIG)
            try {
                suspend fun answer(timeoutMs: Long): ByteArray {
                    while (true) { val n = reply(c, channel, timeoutMs); if (n.uuid == ctl) return n.value }
                }
                suspend fun command(cmd: ByteArray, step: String, timeoutMs: Long = 15_000): ByteArray {
                    c.write(ctl, cmd, true)
                    val answer = answer(timeoutMs)
                    check(FirmwareTransfer.ok(answer, cmd[0].toInt() and 0xFF)) { "$what $step failed: " + FirmwareTransfer.refusal(answer) }
                    return answer
                }
                val chunk = FirmwareTransfer.chunkLength(command(byteArrayOf(FirmwareTransfer.REQUEST_PARAMETERS.toByte()), "start"))
                    ?.takeIf { it > 0 } ?: error("The watch didn't say how much it takes at a time")
                beforeInfo?.invoke(c, channel)
                command(FirmwareTransfer.info(type, data.size, Agps.crc32(data), chunk), "description")
                command(byteArrayOf(FirmwareTransfer.START.toByte(), 1), "transfer")
                val packet = (c.mtu - 3).coerceIn(20, 512)
                var offset = 0
                var rounds = 0
                val maxRounds = data.size / chunk * 3 + 10
                while (offset < data.size) {
                    check(++rounds <= maxRounds) { "The watch kept asking for the same data" }
                    val end = minOf(offset + chunk, data.size)
                    var at = offset
                    while (at < end) { val n = minOf(packet, end - at); c.write(FirmwareTransfer.DATA, data.copyOfRange(at, at + n)); at += n }
                    progress(end * 100 / data.size)
                    val ack = answer(30_000)
                    offset = FirmwareTransfer.progress(ack)?.toInt() ?: error("$what transfer failed: " + FirmwareTransfer.refusal(ack))
                }
                command(byteArrayOf(FirmwareTransfer.COMPLETE.toByte()), "completion")
                command(byteArrayOf(FirmwareTransfer.FINALIZE.toByte()), "unpacking", timeoutMs = 120_000)
            } finally {
                if (!more) {
                    runCatching { c.enableNotification(ctl, false) }
                    if (beforeInfo != null) runCatching { c.enableNotification(Uuids.CONFIG, false) }
                }
            }
        }
    }
    /** Height, weight, age and sex for the watch's own calorie, distance and heart-rate zone estimates ([userInfoCommand]). */
    suspend fun writeUserInfo(command: ByteArray) = actions.withLock {
        require(command.isNotEmpty() && command[0] == 0x4F.toByte())
        val c = requireClient()
        if (c.has(Uuids.USER_SETTINGS)) c.write(Uuids.USER_SETTINGS, command, true) else userInfo2021(userInfo2021FromClassic(command), "user info")
        log("info", "Sent user info to the watch")
    }
    suspend fun writeAlarm(command: ByteArray) = actions.withLock {
        require(command.size == 5 && command[0] == 2.toByte())
        val c = requireClient()
        route(setOf(Uuids.CONFIG)) { channel ->
            c.enableNotification(Uuids.CONFIG)
            try {
                c.write(Uuids.CONFIG, command)
                withTimeout(3000) {
                    while (true) {
                        val answer = reply(c, channel, 3000).value
                        if (answer.size < 2 || answer[0] != 0x10.toByte() || answer[1] != 2.toByte()) continue
                        check(alarmWriteAccepted(answer)) { "Watch rejected alarm slot ${command[1].toInt() and 15}" }
                        break
                    }
                }
            } finally {
                withContext(NonCancellable) { if (!c.disconnected.isCompleted) c.enableNotification(Uuids.CONFIG, false) }
            }
        }
    }
    /** The alarms the watch holds now, including ones made on the watch ([parseAlarmSwitches]). */
    suspend fun readAlarmSwitches(): List<WatchAlarmSwitch> =
        parseAlarmSwitches(queryConfig(ALARM_QUERY)) ?: error("The watch didn't list its alarms")
    /** A chunked type-2 message without a reply, e.g. the app list or a vibration pattern ([what] is for the log). */
    suspend fun writeChunkedType2(payload: ByteArray, what: String) = actions.withLock {
        val c = requireClient()
        for (chunk in chunkedWrites(payload, mtu = 23, type = 2)) c.write(Uuids.CHUNKED, chunk)
        log("info", "Sent $what")
    }
    suspend fun writeCalendarReminder(payload: ByteArray) = actions.withLock {
        require(payload.size >= 20 && payload[0] == 0x0b.toByte())
        val c = requireClient()
        // HuamiSupport.sendCalendarEventsAsReminders/writeToChunkedOld: type 2 has no notification extra header.
        for (chunk in chunkedWrites(payload, mtu = 23, type = 2)) c.write(Uuids.CHUNKED, chunk)
    }
    /**
     * For finding what history the watch keeps (debug builds only call it): asks for each type in [codes] since [since]
     * and logs the ones it answers for. Only the opening question is sent. Without the go-ahead (0x02) nothing is
     * transferred, so no buffer empties, and the 0x03 that deletes data is never sent.
     */
    suspend fun probeHistoryTypes(codes: Iterable<Int>, since: Long): String = syncLock.withLock {
        val c = requireClient()
        route(setOf(Uuids.ACT_CTRL, Uuids.ACT_DATA)) { channel ->
            val answers = LinkedHashMap<String, MutableList<Int>>()
            try {
                actions.withLock { c.enableNotification(Uuids.ACT_CTRL) }
                val from = Instant.ofEpochSecond(since).atZone(ZoneId.systemDefault())
                for (code in codes) {
                    while (channel.tryReceive().isSuccess) Unit
                    actions.withLock { c.write(Uuids.ACT_CTRL, fetchStartCommand(code, from)) }
                    val answer = runCatching { reply(c, channel, 2_500).value.joinToString("") { "%02x".format(it) } }
                        .getOrElse { if (c.disconnected.isCompleted) throw it else "nothing" }
                    answers.getOrPut(answer) { ArrayList() }.add(code)
                    delay(60)
                }
            } finally {
                withContext(NonCancellable) {
                    if (!c.disconnected.isCompleted) actions.withLock { c.enableNotification(Uuids.ACT_CTRL, false) }
                }
            }
            answers.entries.joinToString("\n") { (answer, types) -> "$answer: ${types.joinToString(" ") { "%02x".format(it) }}" }
        }
    }
    /**
     * The watch's diary, and history Heartline has no parser for: transfers type [code] since [since] into [to] as it
     * arrives, so what came through is kept even if the transfer breaks off. Never sends the 0x03 that deletes.
     * Notes where packet counters skip instead of giving up, as a log is still readable with a hole in it.
     */
    suspend fun saveHistory(code: Int, since: Long, to: File): String = syncLock.withLock {
        val c = requireClient()
        route(setOf(Uuids.ACT_CTRL, Uuids.ACT_DATA)) { channel ->
            try {
                actions.withLock { c.enableNotification(Uuids.ACT_CTRL); c.enableNotification(Uuids.ACT_DATA) }
                val from = Instant.ofEpochSecond(since).atZone(ZoneId.systemDefault())
                actions.withLock { c.write(Uuids.ACT_CTRL, fetchStartCommand(code, from)) }
                val header = reply(c, channel, 10_000).value
                val hex = header.joinToString("") { "%02x".format(it) }
                val start = parseFetchStart(header, ZoneId.systemDefault())
                if (start == null || start.count == 0L) return@route "nothing to fetch ($hex)"
                var bytes = 0L; var last = -1; val gaps = ArrayList<Long>(); var end = "stopped arriving"
                to.parentFile?.mkdirs()
                to.outputStream().buffered().use { out ->
                    actions.withLock { c.write(Uuids.ACT_CTRL, FETCH_GO) }
                    while (true) {
                        val n = withTimeoutOrNull(20_000) { reply(c, channel, 20_000) } ?: break
                        if (n.uuid == Uuids.ACT_CTRL) { end = n.value.joinToString("") { "%02x".format(it) }; break }
                        val counter = n.value[0].toInt() and 255
                        if (last >= 0 && counter != ((last + 1) and 255)) gaps += bytes
                        last = counter
                        out.write(n.value, 1, n.value.size - 1); bytes += n.value.size - 1
                    }
                }
                "header $hex, $bytes bytes in ${to.name}, ended $end, ${gaps.size} gaps ${gaps.take(20)}"
            } finally {
                withContext(NonCancellable) {
                    if (!c.disconnected.isCompleted) actions.withLock {
                        c.enableNotification(Uuids.ACT_DATA, false); c.enableNotification(Uuids.ACT_CTRL, false)
                    }
                }
            }
        }
    }
    private suspend fun fetch(type: FetchType, since: Long): HistoryFetch {
        val c = requireClient()
        return route(setOf(Uuids.ACT_CTRL, Uuids.ACT_DATA)) { channel ->
            try {
                actions.withLock {
                    c.enableNotification(Uuids.ACT_CTRL); c.enableNotification(Uuids.ACT_DATA)
                }
                transferHistory(type, Instant.ofEpochSecond(since).atZone(ZoneId.systemDefault()),
                    send = { cmd -> actions.withLock { c.write(Uuids.ACT_CTRL, cmd) } },
                    receive = { timeout -> reply(c, channel, timeout) })
            } finally {
                // Never send the 0x03 acknowledgement: it deletes data from the watch.
                withContext(NonCancellable) {
                    if (!c.disconnected.isCompleted) actions.withLock {
                        c.enableNotification(Uuids.ACT_DATA, false); c.enableNotification(Uuids.ACT_CTRL, false)
                    }
                }
            }
        }
    }
    suspend fun syncActivity() = syncLock.withLock {
        requireClient(); syncState.value = SyncStatus(true, "Syncing activity…")
        try {
            val now = now(); var since = SyncPolicy.activitySince(persistence.lastActivity(), now); var added = 0
            for (round in 0 until 20) {
                if (since > now) break
                val f = fetch(FetchType.ACTIVITY, since)
                // During a workout the watch refuses; the next activity sync (15 minutes) tries again.
                if (f.busy) { log("info", "Activity sync: the watch is busy (a workout is running); trying again later"); break }
                val rows = f.start?.let { parseActivity(f.data, it) }.orEmpty()
                if (rows.isEmpty()) break
                added += persistence.activity(rows)
                since = SyncPolicy.next(since, rows.last().ts) ?: break
            }
            persistence.meta("activity_last_sync", now().toString())
            log("info", "Activity sync done: $added new minutes")
            onSuccessfulSync?.invoke()
        } finally { syncState.value = SyncStatus() }
    }
    suspend fun syncHealth() = syncLock.withLock {
        requireClient(); syncState.value = SyncStatus(true, "Syncing health…")
        try {
            val types = FetchType.entries.filter { it != FetchType.ACTIVITY && it != FetchType.WORKOUT_DETAILS }
            val failed = ArrayList<String>()
            val busy = ArrayList<String>()
            for (type in types) {
                currentCoroutineContext().ensureActive()
                requireClient()
                try { if (type == FetchType.WORKOUTS) syncWorkouts() else syncHealthType(type) }
                catch (e: WatchBusyException) { busy += type.key }
                catch (e: Exception) { rethrowIfCancelled(e); log("warn", "Sync ${type.key} failed: ${e.message}"); failed += type.key }
            }
            // Refused because a workout is running: not done, and the caller tries again in a few minutes.
            if (busy.isNotEmpty()) {
                log("info", "Health sync: the watch is busy (a workout is running), so ${if (busy.size == types.size) "nothing" else busy.joinToString()} " +
                    "came through; trying again in a few minutes")
                throw WatchBusyException()
            }
            // Nothing came through: not done, so the next connection tries again soon (audit, 2026-11-12).
            check(failed.size < types.size) { "Health sync failed for every type" }
            persistence.meta("health_last_sync", now().toString())
            if (failed.isEmpty()) log("info", "Health sync done") else log("warn", "Health sync done, except ${failed.joinToString()}")
            onSuccessfulSync?.invoke()
        } finally { syncState.value = SyncStatus() }
    }
    /**
     * Temperature, stress and SpO2 only. Their buffers empty on transfer, so fetching every few minutes is cheap and adds
     * no duplicates; it turns the hourly temperature into a near-live reading. Logs how old the newest temperature is,
     * which is the watch's own delay in writing records.
     */
    suspend fun syncQuick(types: List<FetchType> = QUICK_TYPES) = syncLock.withLock {
        requireClient()
        var synced = 0
        // A refusal during a workout just waits for the next quick sync.
        for (type in types) optional("Sync ${type.key}") { try { syncHealthType(type); synced++ } catch (e: WatchBusyException) { return@optional } }
        persistence.lastHealth(FetchType.TEMPERATURE.key)?.let { log("info", "Quick sync: newest temperature reading is %d min old".format((now() - it) / 60)) }
        // Successful transfers only ([onSuccessfulSync]): a quick sync where every type failed or was refused exports nothing new.
        if (synced > 0) onSuccessfulSync?.invoke()
    }
    private suspend fun syncHealthType(type: FetchType) {
        var since = SyncPolicy.healthSince(persistence.lastHealth(type.key), now())
        var previous: ByteArray? = null
        for (round in 0 until if (type.consumedOnTransfer) 30 else 5) {
            val f = fetch(type, since)
            if (f.busy) throw WatchBusyException()
            if (f.data.isEmpty()) break
            persistence.rawFetch(type.key, f.reply, f.start, f.data)
            val rows = if (type == FetchType.RESTING_HR) {
                // Whole six-byte records only: a cut-off last record would otherwise fail this type on every sync, since
                // [since] never moves past it. The next sync asks again from the newest whole record.
                val whole = f.data.size - f.data.size % 6
                if (whole != f.data.size) log("warn", "Resting heart rate: dropped ${f.data.size - whole} trailing bytes")
                parseRestingHeartRate(f.data.copyOf(whole))
            } else parseHealth(type, f.data, f.start, now())
            if (rows.all { it.value == null } && !type.consumedOnTransfer) break
            persistence.health(rows)
            // An emptied-on-transfer buffer hands over one page per fetch (the event log: 50 events, while the watch
            // adds one every ~7 s), so keep fetching until it is empty or repeats.
            if (type.consumedOnTransfer) { if (f.data.contentEquals(previous)) break; previous = f.data; continue }
            since = SyncPolicy.next(since, rows.last().ts) ?: break
            if (since > now()) break
        }
        persistence.meta("health_${type.key}_last_sync", now().toString())
    }
    private suspend fun syncWorkouts() {
        var since = SyncPolicy.healthSince(persistence.lastWorkout(), now())
        for (round in 0 until 20) {
            val f = fetch(FetchType.WORKOUTS, since)
            if (f.busy) throw WatchBusyException()
            val summary = parseWorkoutSummary(f.data) ?: break
            persistence.rawFetch("workouts", f.reply, f.start, f.data)
            val d = fetch(FetchType.WORKOUT_DETAILS, summary.start)
            if (d.data.isNotEmpty()) persistence.rawFetch("workout_details", d.reply, d.start, d.data)
            persistence.workout(summary.copy(track = parseWorkoutDetails(d.data)))
            since = SyncPolicy.next(since, summary.start) ?: break
        }
        persistence.meta("health_workouts_last_sync", now().toString())
    }
    /** Runs [block], logging a failure instead of throwing it; false when it failed. */
    private suspend fun optional(name: String, block: suspend () -> Unit): Boolean =
        try { block(); true } catch (e: Exception) { rethrowIfCancelled(e); log("warn", "$name failed: ${e.message}"); false }
    private suspend fun log(level: String, message: String) { BleLog.note("$level: $message"); persistence.event(level, message) }
    private fun now() = System.currentTimeMillis() / 1000

    companion object {
        /** The watch has a face loaded 0.3 to 0.7 s after saving it; 60 of 60 were fine with 1.5 s (its log, 2026-12-24). */
        const val FACE_SETTLE_MS = 2_000L
        const val BLUETOOTH_OFF = "Turn on Bluetooth"
        const val NOT_FOUND = "The watch isn't nearby, or its Bluetooth is off. Heartline keeps trying."
        const val WATCH_BUSY = "The watch is nearby but won't accept a connection. Another phone or the Zepp app is probably connected to it: turn off Bluetooth on that phone."
    }
}

/** Characteristics the app already subscribes to (or must not touch: raw stream, history transfer, live HR). */
private val handledNotifications = setOf(Uuids.CHUNKED_2021_READ, Uuids.AUTH, Uuids.RAW_CTRL, Uuids.RAW_DATA, Uuids.ACT_CTRL, Uuids.ACT_DATA, Uuids.CONFIG,
    Uuids.REALTIME_STEPS, Uuids.DEVICE_EVENT, Uuids.CHUNKED, Uuids.HR_MEASURE, Uuids.WORKOUT_STATUS, Uuids.BATTERY)

/** Statistics carries the watch's workout start/end events (see watchWorkoutMarks), used to start captures. */
val QUICK_TYPES = listOf(FetchType.TEMPERATURE, FetchType.STRESS, FetchType.SPO2, FetchType.STATISTICS)
