package com.polar.pulsecoach.ui.body

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.body.BodyData
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.body.PhotoAngle
import com.polar.pulsecoach.body.PhotoCheckIn
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/** What the user is typing / has selected on the Body screen. */
data class BodyDrafts(
    val weight: String = "",
    val bodyFat: String = "",
    val weightError: String? = null,
    val selectedSite: MeasurementSite = MeasurementSite.WAIST,
    val measurement: String = "",
    val measurementError: String? = null,
    val message: String? = null
)

data class RecentEntry(val id: Long, val date: String, val weight: String, val bodyFat: String?)

data class BodyUiState(
    val loaded: Boolean = false,
    val eyebrow: String = "Manual log",
    // Weight card
    val weight: String? = null,
    val weightDate: String? = null,
    val weightChange: String? = null,
    val weightTrend: List<Float> = emptyList(),
    // Composition tiles
    val bmi: String? = null,
    val bmiLabel: String? = null,
    val bodyFat: String? = null,
    val bodyFatChange: String? = null,
    val fatMass: String? = null,
    val leanMass: String? = null,
    // Measurements
    val siteValues: Map<MeasurementSite, String> = emptyMap(),
    val selectedSite: MeasurementSite = MeasurementSite.WAIST,
    val selectedValue: String? = null,
    val selectedChange: String = "",
    val waistToHip: String? = null,
    val lastFullCheck: String = "No full check yet",
    // Photos
    val photoWeeks: Int = BodyStats.DEFAULT_PHOTO_WEEKS,
    val nextPhotos: String = "No photos yet",
    val currentPhotos: Map<PhotoAngle, String> = emptyMap(),
    val checkIns: List<PhotoCheckIn> = emptyList(),
    // History
    val recent: List<RecentEntry> = emptyList(),
    val drafts: BodyDrafts = BodyDrafts()
)

@HiltViewModel
class BodyViewModel @Inject constructor(private val repository: BodyRepository) : ViewModel() {

    private val drafts = MutableStateFlow(BodyDrafts())

    val state: StateFlow<BodyUiState> = combine(repository.data, drafts) { data, d ->
        if (data == null) BodyUiState(drafts = d) else present(data, d)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BodyUiState())

    /** Camera capture in progress: which angle, and the file the camera writes to. */
    private var pendingCapture: Pair<PhotoAngle, File>? = null

    fun onWeight(v: String) = drafts.update { it.copy(weight = v, weightError = null) }
    fun onBodyFat(v: String) = drafts.update { it.copy(bodyFat = v, weightError = null) }
    fun onSelectSite(site: MeasurementSite) = drafts.update { it.copy(selectedSite = site, measurement = "", measurementError = null) }
    fun onMeasurement(v: String) = drafts.update { it.copy(measurement = v, measurementError = null) }
    fun consumeMessage() = drafts.update { it.copy(message = null) }

    fun saveWeight() {
        val d = drafts.value
        val w = parse(d.weight)
        val f = if (d.bodyFat.isBlank()) null else parse(d.bodyFat)
        when {
            w == null || w !in 30f..300f -> return drafts.update { it.copy(weightError = "Enter a weight of 30–300 kg") }
            d.bodyFat.isNotBlank() && (f == null || f !in 3f..60f) -> return drafts.update { it.copy(weightError = "Body fat must be 3–60 %") }
        }
        drafts.update { it.copy(weight = "", bodyFat = "", weightError = null) }
        launchSafely { repository.addWeight(w!!, f) }
    }

    fun deleteEntry(id: Long) = launchSafely { repository.deleteWeight(id) }

    fun saveMeasurement() {
        val d = drafts.value
        val v = parse(d.measurement)
        if (v == null || v !in 10f..250f) {
            drafts.update { it.copy(measurementError = "Enter 10–250 cm") }
            return
        }
        drafts.update { it.copy(measurement = "", measurementError = null) }
        launchSafely { repository.addMeasurement(d.selectedSite, v) }
    }

    fun setPhotoWeeks(weeks: Int) = launchSafely { repository.setPhotoReminderWeeks(weeks) }

    /** Prepares a camera capture for [angle]; returns the URI to hand to the camera app. */
    fun startCapture(angle: PhotoAngle): Uri? = try {
        val (file, uri) = repository.newCaptureTarget()
        pendingCapture = angle to file
        uri
    } catch (e: Exception) {
        drafts.update { it.copy(message = "Couldn't start the camera.") }
        null
    }

    fun onCaptureResult(success: Boolean) {
        val (angle, file) = pendingCapture ?: return
        pendingCapture = null
        if (!success) {
            repository.discardCapture(file)
            return
        }
        launchSafely { repository.addCapturedPhoto(angle, file) }
    }

    fun onPicked(angle: PhotoAngle, uri: Uri?) {
        if (uri == null) return
        launchSafely { repository.addPickedPhoto(angle, uri) }
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                drafts.update { it.copy(message = "Couldn't save. ${e.message ?: ""}".trim()) }
            }
        }
    }

    private fun parse(text: String): Float? = text.trim().replace(',', '.').toFloatOrNull()

    companion object {
        private val DATE = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        private val zone: ZoneId get() = ZoneId.systemDefault()

        fun date(ts: Long): String = Instant.ofEpochMilli(ts).atZone(zone).format(DATE)
        fun one(v: Float): String = String.format(Locale.getDefault(), "%.1f", v)
        /** Signed with a real minus sign, e.g. "−1.4". */
        fun signed(v: Float): String = (if (v < 0) "−" else "+") + one(abs(v))

        fun present(data: BodyData, d: BodyDrafts, today: LocalDate = LocalDate.now()): BodyUiState {
            val p = data.profile
            val latest = BodyStats.latest(data.weights)
            // Before the first weigh-in, show the values from profile setup.
            val weight = latest?.weightKg ?: p.weightKg
            val fatEntry = BodyStats.latestBodyFat(data.weights)
            val fat = fatEntry?.bodyFatPercent ?: p.bodyFatPercent
            val bmi = if (weight != null && p.heightCm != null) BodyStats.bmi(weight, p.heightCm) else null
            val fatMass = if (weight != null && fat != null) weight * fat / 100f else null

            val weightChange = BodyStats.weightChange(data.weights)?.let { "${signed(it.delta)} kg since ${date(it.sinceTimestamp)}" }
                ?: if (latest != null) "First entry in 30 days" else null
            val trend = latest?.let { l ->
                data.weights.filter { it.timestamp >= l.timestamp - 30 * BodyStats.DAY_MS }
                    .sortedBy { it.timestamp }.map { it.weightKg }
            } ?: emptyList()

            val latestMeasurements = BodyStats.latestMeasurements(data.measurements)
            val selected = latestMeasurements[d.selectedSite]
            val change = BodyStats.measurementChange(data.measurements, d.selectedSite)

            val weeks = p.photoReminderWeeks?.takeIf { it > 0 } ?: BodyStats.DEFAULT_PHOTO_WEEKS
            val sortedCheckIns = data.checkIns.sortedBy { it.timestamp }
            val current = BodyStats.openCheckIn(data.checkIns, System.currentTimeMillis())

            return BodyUiState(
                loaded = true,
                eyebrow = p.heightCm?.let { "Manual log · height ${it.toInt()} cm" } ?: "Manual log",
                weight = weight?.let(::one),
                weightDate = latest?.let { "Last entry ${date(it.timestamp)}" } ?: if (weight != null) "From your profile" else null,
                weightChange = weightChange,
                weightTrend = trend,
                bmi = bmi?.let(::one),
                bmiLabel = bmi?.let(BodyStats::bmiLabel),
                bodyFat = fat?.let(::one),
                bodyFatChange = BodyStats.bodyFatChangeVsLastMonth(data.weights)?.let { "${signed(it.delta)} vs last month" },
                fatMass = fatMass?.let(::one),
                leanMass = if (weight != null && fatMass != null) one(weight - fatMass) else null,
                siteValues = latestMeasurements.mapValues { one(it.value.valueCm) },
                selectedSite = d.selectedSite,
                selectedValue = selected?.let { one(it.valueCm) },
                selectedChange = when {
                    selected == null -> "not measured"
                    change == null -> "first value"
                    abs(change) < 0.05f -> "no change"
                    else -> "${signed(change)} since last"
                },
                waistToHip = BodyStats.waistToHip(latestMeasurements)?.let { String.format(Locale.getDefault(), "%.2f", it) },
                lastFullCheck = BodyStats.lastFullCheck(data.measurements)?.let { "Last full check ${it.format(DATE)}" } ?: "No full check yet",
                photoWeeks = weeks,
                nextPhotos = BodyStats.nextPhotosLabel(BodyStats.daysUntilNextPhotos(data.checkIns, weeks, today)),
                currentPhotos = (current ?: sortedCheckIns.lastOrNull())?.photos?.mapValues { it.value.path } ?: emptyMap(),
                checkIns = sortedCheckIns,
                recent = data.weights.sortedByDescending { it.timestamp }.take(10).map {
                    RecentEntry(it.id, date(it.timestamp), one(it.weightKg), it.bodyFatPercent?.let(::one))
                },
                drafts = d
            )
        }
    }
}
