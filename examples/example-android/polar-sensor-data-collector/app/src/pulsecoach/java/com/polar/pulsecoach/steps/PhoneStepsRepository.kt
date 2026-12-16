package com.polar.pulsecoach.steps

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.KeyValueStore
import com.polar.pulsecoach.data.DailyStepsEntity
import com.polar.pulsecoach.data.StepsDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

/** [StepsRepository] on Android's TYPE_STEP_COUNTER sensor. App-wide singleton. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneStepsRepository(
    context: Context,
    private val dao: StepsDao,
    auth: AuthRepository,
    private val prefs: KeyValueStore,
    private val hasPermission: () -> Boolean,
    ioDispatcher: CoroutineDispatcher,
    private val zone: () -> ZoneId = ZoneId::systemDefault
) : StepsRepository {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val lock = Mutex()
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    private val owner: StateFlow<String?> = auth.session.map { it?.profile?.email }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, auth.session.value?.profile?.email)

    private val _status = MutableStateFlow(StepsStatus(sensor != null, hasPermission()))
    override val status: StateFlow<StepsStatus> = _status.asStateFlow()

    /** Today's epoch day, checked every minute so screens roll over at midnight. */
    private val todayDay: Flow<Long> = flow {
        while (true) {
            emit(LocalDate.now(zone()).toEpochDay())
            delay(60_000)
        }
    }.distinctUntilChanged()

    override val today: Flow<Int?> = combine(owner, todayDay) { o, d -> o to d }.flatMapLatest { (o, d) ->
        if (o == null) flowOf(null) else dao.observeStepsOn(o, d).map { it ?: 0 }
    }

    override fun lastDays(days: Int): Flow<List<DailySteps>> = combine(owner, todayDay) { o, d -> o to d }.flatMapLatest { (o, d) ->
        if (o == null) flowOf(emptyList())
        else dao.between(o, d - days + 1, d).map { rows ->
            val byDay = rows.associate { it.epochDay to it.steps }
            (d - days + 1..d).map { DailySteps(it, byDay[it] ?: 0) }
        }
    }

    init {
        scope.launch {
            combine(owner, _status) { o, s -> o.takeIf { s.counting } }.distinctUntilChanged().collectLatest { o ->
                if (o != null) counterReadings().collect { record(o, it) }
            }
        }
    }

    override fun onPermissionsChanged() {
        _status.value = StepsStatus(sensor != null, hasPermission())
    }

    /**
     * Raw counter values. Batched by the sensor hub for up to a minute to save battery; the
     * listener is removed when the collector is cancelled (sign-out, permission revoked).
     */
    private fun counterReadings(): Flow<Long> = callbackFlow {
        val s = sensor ?: run { close(); return@callbackFlow }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                trySend(event.values[0].toLong())
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val ok = try {
            sensorManager?.registerListener(listener, s, SensorManager.SENSOR_DELAY_NORMAL, MAX_BATCH_US) == true
        } catch (e: SecurityException) {
            false
        }
        if (!ok) {
            Log.w(TAG, "Couldn't listen to the step counter")
            _status.value = StepsStatus(sensor != null, hasPermission())
        }
        awaitClose { sensorManager?.unregisterListener(listener) }
    }

    private suspend fun record(o: String, counter: Long) = lock.withLock {
        try {
            val day = LocalDate.now(zone()).toEpochDay()
            val prev = StepState.decode(prefs.getString(STATE_KEY))
            val sameDay = prev != null && prev.owner == o && prev.epochDay == day
            val stored = if (sameDay) 0 else dao.stepsOn(o, day) ?: 0
            val next = StepTally.next(prev, o, counter, day, stored)
            prefs.putString(STATE_KEY, next.encode())
            if (!sameDay || next.stepsToday != prev?.stepsToday) dao.upsert(DailyStepsEntity(o, day, next.stepsToday))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Saving steps failed", e)
        }
    }

    private companion object {
        const val TAG = "PhoneSteps"
        /** One state for the phone: the counter is phone-wide, StepTally re-baselines on account switch. */
        const val STATE_KEY = "steps_state"
        const val MAX_BATCH_US = 60_000_000
    }
}
