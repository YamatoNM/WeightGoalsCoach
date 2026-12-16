package com.polar.pulsecoach.device

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The signed-in account's Polar Verity Sense: pairing, connection, live data and recorded
 * sessions. One device is remembered per account and reconnected automatically.
 *
 * Suspend functions throw [VerityException] (with a user-facing [VerityError]); flows end
 * with a [VerityException] when the sensor refuses a stream. Live flows keep their sensor
 * stream running only while collected: cancel the collecting coroutine to stop them.
 */
interface VerityRepository {
    /** Connection state, battery and problems, for the signed-in account. */
    val status: StateFlow<VerityStatus>

    /** The recording running now, or null. */
    val activeRecording: StateFlow<ActiveRecording?>

    /**
     * The account chose to keep logging HR with the app in the background (all-day resting
     * HR and zone minutes). A recording always keeps running in the background.
     */
    val backgroundLogging: StateFlow<Boolean>

    /** True while the app should stay alive in the background: a recording, or background logging with a paired sensor. */
    val needsBackground: Flow<Boolean>

    fun setBackgroundLogging(enabled: Boolean)

    /**
     * Live heart rate (about one reading a second) while connected. Waits while disconnected
     * and resumes after a reconnect. HR is also logged to the database in the background
     * while the device is connected (every reading during a recording, else a 30 s average).
     */
    val heartRate: Flow<HrReading>

    /**
     * Live pulse-to-pulse intervals from the optical sensor. The sensor takes about 25 s to
     * start them. Only runs while collected, since it costs sensor battery. While it runs,
     * Verity Sense updates HR only every 5 s; [heartRate] fills the gaps from PPI.
     */
    val ppi: Flow<PpiPoint>

    /** Recorded sessions of the signed-in account, newest first. */
    val sessions: Flow<List<RecordedSession>>

    /**
     * Nearby Verity Sense devices, strongest signal first; the list grows as devices are
     * found. Scans until the collector is cancelled.
     */
    fun scan(): Flow<List<NearbyDevice>>

    /** Remembers [deviceId] for this account and connects to it (replacing any earlier device). */
    suspend fun connect(deviceId: String, name: String? = null)

    /** Disconnects and forgets the account's device. Stops a running recording first. */
    suspend fun forget()

    /** Call after the user answered the Bluetooth permission request; reconnects if allowed. */
    fun onPermissionsChanged()

    /** Starts recording a session on the connected device. */
    suspend fun startRecording(): ActiveRecording

    /** Stops the running recording and returns it with its summary, or null when none runs. */
    suspend fun stopRecording(): RecordedSession?

    /** Stored HR of one session. */
    suspend fun sessionSamples(sessionId: Long): List<HrPoint>

    /** Stored HR (sessions and all-day) of the signed-in account in [from, to). */
    suspend fun samplesBetween(from: Long, to: Long): List<HrPoint>

    suspend fun deleteSession(sessionId: Long)
}
