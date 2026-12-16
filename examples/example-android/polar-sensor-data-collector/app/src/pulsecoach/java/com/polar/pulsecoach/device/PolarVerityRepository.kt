package com.polar.pulsecoach.device

import android.util.Log
import com.polar.androidcommunications.api.ble.exceptions.BleControlPointCommandError
import com.polar.androidcommunications.api.ble.model.gatt.client.pmd.PmdControlPointResponse
import com.polar.androidcommunications.api.ble.model.gatt.client.pmd.PmdMeasurementType
import com.polar.polarsensordatacollector.repository.DeviceConnectionState
import com.polar.polarsensordatacollector.repository.PolarDeviceRepository
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.KeyValueStore
import com.polar.pulsecoach.data.DeviceDao
import com.polar.pulsecoach.data.HrSampleEntity
import com.polar.pulsecoach.data.RecordedSessionEntity
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarBleApi.PolarBleSdkFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [VerityRepository] on the app's single [PolarBleApi] (PSDC's PolarBleSdkModule).
 *
 * The SDK has one callback slot, and PSDC's [PolarDeviceRepository] owns it (it calls
 * `setApiCallback` in its constructor). So this class never sets its own callback: it reads
 * connection state, feature readiness (`bleSdkFeatureReady`), Bluetooth power and battery
 * from [psdc]'s flows, filtered to this account's device. That also keeps the admin-only
 * PSDC screens working alongside Pulse Coach.
 *
 * Device rules from AGENTS.md:
 *  - Feature calls wait for readiness: HR needs FEATURE_HR, PPI needs online streaming.
 *  - Calls to the device are serialised with [deviceLock]; a stream holds the lock until it
 *    delivers its first value (or [STREAM_START_LOCK_MS]) so two stream starts never overlap.
 *  - Every SDK error is mapped with [VerityError.of].
 *  - Streams are shared and stop when nobody collects them, on disconnect, sign-out or forget.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PolarVerityRepository(
    private val api: PolarBleApi,
    private val psdc: PolarDeviceRepository,
    private val dao: DeviceDao,
    private val auth: AuthRepository,
    private val prefs: KeyValueStore,
    private val hasPermissions: () -> Boolean,
    ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis
) : VerityRepository {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val deviceLock = Mutex()
    private val bufferLock = Mutex()

    private val owner: StateFlow<String?> = auth.session.map { it?.profile?.email }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, auth.session.value?.profile?.email)

    private val savedId = MutableStateFlow<String?>(null)
    private val savedName = MutableStateFlow<String?>(null)
    private val link = MutableStateFlow(VerityConnectionState.NO_DEVICE)
    private val battery = MutableStateFlow<Int?>(null)
    private val permissionsGranted = MutableStateFlow(hasPermissions())
    private val lastError = MutableStateFlow<VerityError?>(null)

    /**
     * Latest HR from PPI. While PPI runs, Verity Sense switches to a separate algorithm and its
     * HR service updates only every 5 s (documentation/products/PolarVeritySense.md); on the
     * test sensor (Pixel 9, Dec 2026) it sent 0 the whole time. [heartRate] fills 0s from here.
     */
    private val ppiHr = MutableStateFlow<HrPoint?>(null)

    private val _backgroundLogging = MutableStateFlow(false)
    override val backgroundLogging: StateFlow<Boolean> = _backgroundLogging.asStateFlow()

    private val _activeRecording = MutableStateFlow<ActiveRecording?>(null)
    override val activeRecording: StateFlow<ActiveRecording?> = _activeRecording.asStateFlow()
    private var recordingOwner: String? = null

    /** Samples waiting to be written; flushed in batches so Room observers aren't woken every second. */
    private val pending = mutableListOf<HrSampleEntity>()
    private var lastFlush = 0L

    /** SDK features ready on this account's device right now. */
    private val readyFeatures: StateFlow<Set<PolarBleSdkFeature>> =
        combine(savedId, psdc.sdkFeaturesReady) { id, ev ->
            if (id != null && ev.identifier == id) ev.readyFeatures.toSet() else emptySet()
        }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    override val status: StateFlow<VerityStatus> = combine(
        combine(link, savedId, savedName, battery) { l, id, name, b -> listOf(l, id, name, b) },
        psdc.isPhoneBlePowerOn, permissionsGranted, lastError
    ) { (l, id, name, b), btOn, perm, err ->
        val state = l as VerityConnectionState
        VerityStatus(
            state = state,
            deviceId = id as String?,
            deviceName = name as String?,
            batteryPercent = (b as Int?)?.takeIf { state == VerityConnectionState.CONNECTED },
            bluetoothOn = btOn,
            permissionsGranted = perm,
            error = err
        )
    }.stateIn(scope, SharingStarted.Eagerly, VerityStatus())

    /** This account's device id while connected and its HR is ready, else null. */
    private val hrDevice: StateFlow<String?> = combine(savedId, link, readyFeatures) { id, l, f ->
        id?.takeIf {
            l == VerityConnectionState.CONNECTED && (PolarBleSdkFeature.FEATURE_HR in f || featureReady(it, PolarBleSdkFeature.FEATURE_HR))
        }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    /** This account's device id while connected and online streaming (PPI) is ready, else null. */
    private val streamingDevice: StateFlow<String?> = combine(savedId, link, readyFeatures) { id, l, f ->
        id?.takeIf {
            l == VerityConnectionState.CONNECTED &&
                (PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING in f || featureReady(it, PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING))
        }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    override val heartRate: Flow<HrReading> = hrDevice.flatMapLatest { id ->
        if (id == null) emptyFlow()
        else deviceStream { api.startHrStreaming(id) }.recoverable("HR").transform { data ->
            val now = clock()
            val fromPpi = ppiHr.value?.takeIf { now - it.timestamp <= PPI_HR_FRESH_MS }?.bpm ?: 0
            data.samples.forEach {
                val bpm = if (it.hr > 0) it.hr else fromPpi
                emit(HrReading(now, bpm, it.rrsMs, if (it.contactStatusSupported) it.contactStatus else null))
            }
        }
    }.shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), replay = 0)

    override val ppi: Flow<PpiPoint> = streamingDevice.flatMapLatest { id ->
        if (id == null) emptyFlow()
        else deviceStream(prepare = {
            if (PolarBleApi.PolarDeviceDataType.PPI !in api.getAvailableOnlineStreamDataTypes(id)) {
                throw VerityException(VerityError.UNSUPPORTED)
            }
        }) { api.startPpiStreaming(id) }.recoverable("PPI", onAlreadyRunning = { stopPpi(id) }).transform { data ->
            val now = clock()
            data.samples.forEach {
                val point = PpiPoint(now, it.ppi, it.errorEstimate, it.blockerBit, it.hr)
                HeartStats.bpmOf(point)?.let { bpm -> ppiHr.value = HrPoint(now, bpm) }
                emit(point)
            }
        }
    }.shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0), replay = 0)

    override val needsBackground: Flow<Boolean> =
        combine(_activeRecording, _backgroundLogging, savedId, owner) { rec, bg, id, o ->
            rec != null || (bg && id != null && o != null)
        }.distinctUntilChanged()

    override val sessions: Flow<List<RecordedSession>> = owner.flatMapLatest { o ->
        if (o == null) flowOf(emptyList()) else dao.sessions(o).map { list -> list.map { it.toModel() } }
    }

    init {
        api.setAutomaticReconnection(true)
        scope.launch { closeUnfinishedSessions() }
        scope.launch { followAccount() }
        scope.launch { followLink() }
        scope.launch { followBattery() }
        scope.launch { keepConnected() }
        scope.launch { logHeartRate() }
    }

    // region public API

    override fun scan(): Flow<List<NearbyDevice>> = flow {
        requireRadio()
        val found = LinkedHashMap<String, NearbyDevice>()
        emit(emptyList())
        api.searchForDevice(VERITY_NAME_PREFIX).collect { info ->
            if (info.deviceId.isNotEmpty() && info.isConnectable) {
                found[info.deviceId] = NearbyDevice(info.deviceId, info.name, info.rssi)
                emit(found.values.sortedByDescending { it.rssi })
            }
        }
    }.catch { e ->
        if (e is CancellationException) throw e
        Log.w(TAG, "Scan failed", e)
        throw e as? VerityException ?: VerityException(VerityError.of(e), e)
    }

    override suspend fun connect(deviceId: String, name: String?) {
        val o = owner.value ?: throw VerityException(VerityError.NOT_SIGNED_IN)
        require(deviceId.isNotBlank()) { "deviceId is empty" }
        requireRadio()
        val previous = savedId.value
        if (previous != null && previous != deviceId) {
            stopRecordingQuietly()
            disconnect(previous)
        }
        prefs.putString(idKey(o), deviceId)
        prefs.putString(nameKey(o), name)
        savedName.value = name
        savedId.value = deviceId
        lastError.value = null
        try {
            deviceLock.withLock { psdc.connectToDevice(deviceId) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Connect to $deviceId failed", e)
            throw VerityException(VerityError.of(e), e).also { lastError.value = it.error }
        }
    }

    override suspend fun forget() {
        val o = owner.value ?: throw VerityException(VerityError.NOT_SIGNED_IN)
        stopRecordingQuietly()
        val id = savedId.value
        prefs.putString(idKey(o), null)
        prefs.putString(nameKey(o), null)
        savedId.value = null
        savedName.value = null
        lastError.value = null
        if (id != null) disconnect(id)
    }

    override fun setBackgroundLogging(enabled: Boolean) {
        val o = owner.value ?: return
        prefs.putString(backgroundKey(o), if (enabled) "1" else null)
        _backgroundLogging.value = enabled
    }

    override fun onPermissionsChanged() {
        permissionsGranted.value = hasPermissions()
        if (permissionsGranted.value && lastError.value == VerityError.PERMISSION_DENIED) lastError.value = null
        savedId.value?.let { id -> scope.launch { connectQuietly(id) } }
    }

    override suspend fun startRecording(): ActiveRecording {
        val o = owner.value ?: throw VerityException(VerityError.NOT_SIGNED_IN)
        val id = savedId.value ?: throw VerityException(VerityError.NO_DEVICE)
        if (status.value.state != VerityConnectionState.CONNECTED) throw VerityException(VerityError.NOT_CONNECTED)
        return bufferLock.withLock {
            _activeRecording.value?.let { throw VerityException(VerityError.ALREADY_RECORDING) }
            val start = clock()
            val sessionId = dao.insertSession(RecordedSessionEntity(ownerEmail = o, deviceId = id, startedAt = start))
            recordingOwner = o
            ActiveRecording(sessionId, id, start).also { _activeRecording.value = it }
        }
    }

    override suspend fun stopRecording(): RecordedSession? = withContext(NonCancellable) {
        val (recording, o) = bufferLock.withLock {
            val r = _activeRecording.value ?: return@withContext null
            flushLocked()
            _activeRecording.value = null
            val o = recordingOwner
            recordingOwner = null
            r to (o ?: return@withContext null)
        }
        finish(o, recording.sessionId, clock())?.toModel()
    }

    override suspend fun sessionSamples(sessionId: Long): List<HrPoint> {
        val o = owner.value ?: return emptyList()
        flush()
        return dao.sessionSamples(o, sessionId).map { HrPoint(it.timestamp, it.bpm) }
    }

    override suspend fun samplesBetween(from: Long, to: Long): List<HrPoint> {
        val o = owner.value ?: return emptyList()
        flush()
        return dao.samplesBetween(o, from, to).map { HrPoint(it.timestamp, it.bpm) }
    }

    override suspend fun deleteSession(sessionId: Long) {
        val o = owner.value ?: throw VerityException(VerityError.NOT_SIGNED_IN)
        if (_activeRecording.value?.sessionId == sessionId) stopRecording()
        dao.deleteSessionSamples(o, sessionId)
        dao.deleteSession(o, sessionId)
    }

    // endregion

    // region background work

    /** Loads the device remembered for the signed-in account; disconnects the previous account's one. */
    private suspend fun followAccount() {
        owner.collect { o ->
            if (recordingOwner != null && recordingOwner != o) stopRecordingQuietly()
            val id = o?.let { prefs.getString(idKey(it)) }
            val previous = savedId.value
            if (previous != null && previous != id) disconnect(previous)
            savedName.value = o?.let { prefs.getString(nameKey(it)) }
            _backgroundLogging.value = o?.let { prefs.getString(backgroundKey(it)) } == "1"
            savedId.value = id
            lastError.value = null
            if (id != null) connectQuietly(id)
        }
    }

    /** Mirrors PSDC's connection state for this account's device. */
    private suspend fun followLink() {
        var linkOwner: String? = null
        combine(savedId, psdc.deviceConnectionStatus) { id, s -> id to s }.collect { (id, s) ->
            if (id != linkOwner) {
                // The account's device changed: the old state belongs to the old device.
                linkOwner = id
                link.value = if (id == null) VerityConnectionState.NO_DEVICE else VerityConnectionState.DISCONNECTED
            }
            link.update { current ->
                when {
                    id == null -> VerityConnectionState.NO_DEVICE
                    s.identifier == id -> when (s) {
                        is DeviceConnectionState.DeviceConnected -> VerityConnectionState.CONNECTED
                        is DeviceConnectionState.DeviceConnecting -> VerityConnectionState.CONNECTING
                        is DeviceConnectionState.DeviceDisconnecting -> VerityConnectionState.DISCONNECTING
                        is DeviceConnectionState.DeviceNotConnected -> VerityConnectionState.DISCONNECTED
                    }
                    // Another device's event (PSDC screens): ours is unchanged.
                    else -> current
                }
            }
            if (link.value == VerityConnectionState.CONNECTED) lastError.value = null
            if (link.value != VerityConnectionState.CONNECTED) battery.value = null
        }
    }

    /** Battery from the SDK's battery notifications, read once when the battery service is ready. */
    private suspend fun followBattery() {
        scope.launch {
            combine(savedId, psdc.deviceInformation) { id, info -> info.takeIf { id != null && it.identifier == id }?.batteryLevel }
                .collect { level -> if (level != null) battery.value = level }
        }
        combine(savedId, link, readyFeatures) { id, l, f ->
            id?.takeIf { l == VerityConnectionState.CONNECTED && PolarBleSdkFeature.FEATURE_BATTERY_INFO in f }
        }.distinctUntilChanged().collect { id ->
            if (id != null && battery.value == null) {
                try {
                    val level = deviceLock.withLock { api.getBatteryLevel(id) }
                    if (level in 0..100) battery.value = level
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Battery read failed: ${VerityError.of(e)}", e)
                }
            }
        }
    }

    /**
     * Auto-reconnect. The SDK reconnects a lost link by itself; this also covers app start,
     * Bluetooth turned back on, permission granted later, and a connection attempt that
     * timed out, retrying with a growing pause while the device stays disconnected.
     */
    private suspend fun keepConnected() {
        combine(savedId, link, psdc.isPhoneBlePowerOn, permissionsGranted) { id, l, on, perm ->
            id.takeIf { l == VerityConnectionState.DISCONNECTED && on && perm }
        }.distinctUntilChanged().collectLatest { id ->
            if (id == null) return@collectLatest
            var pause = 15_000L
            while (true) {
                connectQuietly(id)
                delay(pause)
                pause = (pause * 2).coerceAtMost(120_000L)
            }
        }
    }

    /**
     * Stores HR while the device is connected and someone is signed in: every reading during
     * a recording, otherwise a 30 s average (enough for resting HR and zone minutes).
     */
    private suspend fun logHeartRate() {
        combine(owner, hrDevice) { o, id -> o?.takeIf { id != null } }.distinctUntilChanged().collectLatest { o ->
            if (o == null) return@collectLatest
            val averager = HrAverager(AMBIENT_BUCKET_MS)
            try {
                heartRate.collect { r ->
                    bufferLock.withLock {
                        val rec = _activeRecording.value
                        if (rec != null && recordingOwner == o) {
                            if (r.bpm in HeartStats.PLAUSIBLE_BPM) pending += HrSampleEntity(ownerEmail = o, timestamp = r.timestamp, bpm = r.bpm, sessionId = rec.sessionId)
                        } else {
                            averager.add(r.timestamp, r.bpm)?.let { pending += HrSampleEntity(ownerEmail = o, timestamp = it.timestamp, bpm = it.bpm) }
                        }
                        if (pending.size >= FLUSH_SIZE || clock() - lastFlush >= FLUSH_INTERVAL_MS) flushLocked()
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    bufferLock.withLock {
                        averager.flush()?.let { pending += HrSampleEntity(ownerEmail = o, timestamp = it.timestamp, bpm = it.bpm) }
                        flushLocked()
                    }
                }
            }
        }
    }

    /** A recording left open by an app crash or kill is closed at its last sample. */
    private suspend fun closeUnfinishedSessions() {
        try {
            dao.unfinishedSessions().forEach { s ->
                if (_activeRecording.value?.sessionId == s.id) return@forEach
                val last = dao.sessionSamples(s.ownerEmail, s.id).lastOrNull()?.timestamp ?: s.startedAt
                finish(s.ownerEmail, s.id, last)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Closing unfinished sessions failed", e)
        }
    }

    // endregion

    // region helpers

    private fun featureReady(id: String, feature: PolarBleSdkFeature): Boolean =
        try { api.isFeatureReady(id, feature) } catch (e: Exception) { false }

    private fun requireRadio() {
        permissionsGranted.value = hasPermissions()
        if (!permissionsGranted.value) throw VerityException(VerityError.PERMISSION_DENIED)
        if (!psdc.isPhoneBlePowerOn.value) throw VerityException(VerityError.BLUETOOTH_OFF)
    }

    private suspend fun connectQuietly(id: String) {
        permissionsGranted.value = hasPermissions()
        when {
            !permissionsGranted.value -> lastError.value = VerityError.PERMISSION_DENIED
            !psdc.isPhoneBlePowerOn.value -> lastError.value = VerityError.BLUETOOTH_OFF
            link.value == VerityConnectionState.CONNECTED || link.value == VerityConnectionState.CONNECTING -> Unit
            else -> try {
                deviceLock.withLock { psdc.connectToDevice(id) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Reconnect to $id failed", e)
                lastError.value = VerityError.of(e)
            }
        }
    }

    private suspend fun disconnect(id: String) {
        try {
            deviceLock.withLock { psdc.disconnectFromDevice(id) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Disconnect from $id failed: ${VerityError.of(e)}", e)
        }
    }

    private suspend fun stopRecordingQuietly() {
        try { stopRecording() } catch (e: Exception) { Log.w(TAG, "Stopping recording failed", e) }
    }

    private suspend fun flush() = bufferLock.withLock { flushLocked() }

    /** Writes [pending]; call with [bufferLock] held. */
    private suspend fun flushLocked() {
        lastFlush = clock()
        if (pending.isEmpty()) return
        val batch = pending.toList()
        pending.clear()
        try {
            dao.insertSamples(batch)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Storing ${batch.size} HR samples failed", e)
        }
    }

    /** Closes session [id] at [endedAt] and stores its summary. */
    private suspend fun finish(o: String, id: Long, endedAt: Long): RecordedSessionEntity? {
        val s = dao.session(o, id) ?: return null
        val samples = dao.sessionSamples(o, id).map { HrPoint(it.timestamp, it.bpm) }
        val (avg, max) = HeartStats.summary(samples)
        val done = s.copy(endedAt = maxOf(endedAt, s.startedAt), sampleCount = samples.size, avgBpm = avg, maxBpm = max)
        dao.updateSession(done)
        return done
    }

    /**
     * Starts a device stream while holding [deviceLock] until its first value (or
     * [STREAM_START_LOCK_MS]), so stream starts and one-shot calls never overlap on the link.
     * [prepare] runs first, under the same lock.
     */
    private fun <T> deviceStream(prepare: suspend () -> Unit = {}, start: () -> Flow<T>): Flow<T> = channelFlow {
        val first = CompletableDeferred<Unit>()
        deviceLock.withLock {
            prepare()
            launch {
                start().collect {
                    first.complete(Unit)
                    send(it)
                }
                first.complete(Unit)
            }
            withTimeoutOrNull(STREAM_START_LOCK_MS) { first.await() }
        }
    }

    /**
     * Retries a stream that failed while the device is still connected (e.g. readiness
     * races), a few times with a pause; reports the error otherwise. A disconnect ends the
     * stream quietly: it restarts when the device is back.
     */
    private fun <T> Flow<T>.recoverable(name: String, onAlreadyRunning: (suspend () -> Unit)? = null): Flow<T> = retryWhen { cause, attempt ->
        if (cause is CancellationException) return@retryWhen false
        if (onAlreadyRunning != null && cause.isAlreadyRunning() && attempt < 3) {
            Log.i(TAG, "$name still running on the sensor; stopping it and starting again")
            onAlreadyRunning()
            delay(1_000L)
            return@retryWhen true
        }
        val error = VerityError.of(cause)
        Log.w(TAG, "$name stream failed ($error), attempt $attempt", cause)
        val transient = error == VerityError.NOT_READY || error == VerityError.TIMEOUT || error == VerityError.INTERNAL
        if (transient && attempt < 3) {
            delay(2_000L * (attempt + 1))
            true
        } else false
    }.catch { cause ->
        val error = VerityError.of(cause)
        if (error != VerityError.DISCONNECTED && error != VerityError.NOT_CONNECTED) lastError.value = error
        if (error == VerityError.UNSUPPORTED) throw VerityException(error, cause)
    }

    /**
     * The sensor still measures from an earlier stream: the SDK sends the stop command in the
     * background when a stream is cancelled, and it can be lost (e.g. when the screen locks).
     */
    private fun Throwable.isAlreadyRunning(): Boolean =
        this is BleControlPointCommandError && error == PmdControlPointResponse.PmdControlPointResponseCode.ERROR_ALREADY_IN_STATE

    private suspend fun stopPpi(id: String) {
        try {
            deviceLock.withLock { api.stopStreaming(id, PmdMeasurementType.PPI) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Stopping PPI failed: ${VerityError.of(e)}", e)
        }
    }

    private fun RecordedSessionEntity.toModel() = RecordedSession(id, deviceId, startedAt, endedAt, sampleCount, avgBpm, maxBpm)

    private fun idKey(o: String) = "verity_device_id:$o"
    private fun nameKey(o: String) = "verity_device_name:$o"
    private fun backgroundKey(o: String) = "verity_background:$o"

    // endregion

    companion object {
        private const val TAG = "VerityRepository"

        /** Verity Sense advertises as "Polar Sense <device id>". */
        const val VERITY_NAME_PREFIX = "Polar Sense"
        const val AMBIENT_BUCKET_MS = 30_000L
        private const val FLUSH_SIZE = 60
        private const val FLUSH_INTERVAL_MS = 30_000L
        private const val STREAM_START_LOCK_MS = 5_000L
        private const val PPI_HR_FRESH_MS = 6_000L
    }
}
