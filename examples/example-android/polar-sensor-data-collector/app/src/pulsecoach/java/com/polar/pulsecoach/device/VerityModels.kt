package com.polar.pulsecoach.device

import com.polar.sdk.api.errors.PolarBleSdkInstanceException
import com.polar.sdk.api.errors.PolarBleSdkInternalException
import com.polar.sdk.api.errors.PolarDeviceDisconnected
import com.polar.sdk.api.errors.PolarDeviceNotConnected
import com.polar.sdk.api.errors.PolarDeviceNotFound
import com.polar.sdk.api.errors.PolarInvalidArgument
import com.polar.sdk.api.errors.PolarInvalidSensorSettingsError
import com.polar.sdk.api.errors.PolarNotificationNotEnabled
import com.polar.sdk.api.errors.PolarOfflineRecordingError
import com.polar.sdk.api.errors.PolarOperationNotSupported
import com.polar.sdk.api.errors.PolarServiceNotAvailable
import com.polar.sdk.api.errors.PolarTimeoutException
import kotlinx.coroutines.TimeoutCancellationException

enum class VerityConnectionState {
    /** No device chosen for this account. */
    NO_DEVICE,
    DISCONNECTED,
    CONNECTING,
    /** Connected and the features Pulse Coach needs are ready. */
    CONNECTED,
    DISCONNECTING
}

/** Where the Verity Sense stands, for the signed-in account. */
data class VerityStatus(
    val state: VerityConnectionState = VerityConnectionState.NO_DEVICE,
    /** The device remembered for this account, e.g. "B5E4A12F". */
    val deviceId: String? = null,
    val deviceName: String? = null,
    val batteryPercent: Int? = null,
    val bluetoothOn: Boolean = true,
    /** Bluetooth runtime permissions are granted. */
    val permissionsGranted: Boolean = true,
    /** The latest problem worth telling the user, cleared on the next successful connect. */
    val error: VerityError? = null
) {
    val isConnected: Boolean get() = state == VerityConnectionState.CONNECTED
}

/** A Verity Sense found by [VerityRepository.scan]. */
data class NearbyDevice(val deviceId: String, val name: String, val rssi: Int)

/** A live HR reading. [rrsMs] are the RR intervals in this notification (may be empty). */
data class HrReading(val timestamp: Long, val bpm: Int, val rrsMs: List<Int>, val contact: Boolean?)

/** A recording running now. */
data class ActiveRecording(val sessionId: Long, val deviceId: String, val startedAt: Long)

/** A stored recording. [endedAt] is null while it runs. */
data class RecordedSession(
    val id: Long,
    val deviceId: String,
    val startedAt: Long,
    val endedAt: Long?,
    val sampleCount: Int,
    val avgBpm: Int?,
    val maxBpm: Int?
) {
    val durationMs: Long? get() = endedAt?.let { it - startedAt }
}

/** Problems the device layer reports, with a message ready for the UI. */
enum class VerityError(val message: String) {
    BLUETOOTH_OFF("Bluetooth is off. Turn it on to use your Verity Sense."),
    PERMISSION_DENIED("Pulse Coach needs the Nearby devices permission to find and connect to your Verity Sense."),
    NOT_SIGNED_IN("You're signed out. Log in again."),
    NO_DEVICE("Connect your Verity Sense first."),
    NOT_CONNECTED("Your Verity Sense isn't connected."),
    DISCONNECTED("Your Verity Sense disconnected. Pulse Coach reconnects when it's back in range."),
    NOT_READY("Your Verity Sense is still getting ready. Try again in a moment."),
    NOT_FOUND("Couldn't find your Verity Sense. Make sure it's on and close to the phone."),
    UNSUPPORTED("Your Verity Sense doesn't support this. Updating its firmware may help."),
    TIMEOUT("Your Verity Sense didn't answer in time. Try again."),
    ALREADY_RECORDING("A session is already recording."),
    INTERNAL("Something went wrong talking to your Verity Sense. Try again.");

    companion object {
        /** Maps every SDK error type (see sdk/api/errors) to a user-facing error. */
        fun of(t: Throwable): VerityError = when (t) {
            is VerityException -> t.error
            is SecurityException -> PERMISSION_DENIED
            is PolarServiceNotAvailable -> NOT_READY
            is PolarDeviceDisconnected -> DISCONNECTED
            is PolarDeviceNotConnected -> NOT_CONNECTED
            is PolarDeviceNotFound -> NOT_FOUND
            is PolarOperationNotSupported -> UNSUPPORTED
            is PolarNotificationNotEnabled -> NOT_READY
            is PolarTimeoutException, is TimeoutCancellationException -> TIMEOUT
            is PolarInvalidArgument, is PolarInvalidSensorSettingsError, is PolarOfflineRecordingError,
            is PolarBleSdkInstanceException, is PolarBleSdkInternalException -> INTERNAL
            else -> INTERNAL
        }
    }
}

/** Thrown by [VerityRepository] calls; [error] carries the message for the UI. */
class VerityException(val error: VerityError, cause: Throwable? = null) : Exception(error.message, cause)
