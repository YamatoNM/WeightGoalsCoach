package com.polar.pulsecoach.body

/** One weigh-in. [bodyFatPercent] is null when only weight was logged. */
data class WeightEntry(val id: Long, val timestamp: Long, val weightKg: Float, val bodyFatPercent: Float?)

/** One tape measurement of one [site]. */
data class Measurement(val id: Long, val site: MeasurementSite, val valueCm: Float, val timestamp: Long)

/** A set of progress photos taken around the same day. */
data class PhotoCheckIn(val id: Long, val timestamp: Long, val photos: Map<PhotoAngle, ProgressPhoto>)

data class ProgressPhoto(val id: Long, val checkInId: Long, val angle: PhotoAngle, val path: String, val takenAt: Long)

enum class PhotoAngle(val label: String) { FRONT("Front"), SIDE("Side"), BACK("Back") }

/**
 * Tape-measure sites shown on the body map. Label positions and guide lines use the
 * design's 350×420 body-map coordinates.
 */
enum class MeasurementSite(
    val label: String,
    val displayName: String,
    val tip: String,
    /** Top-left of the value chip on the map. */
    val chipX: Float,
    val chipY: Float
) {
    BICEPS_R("Biceps R", "Right biceps", "Middle of the upper arm, arm relaxed by your side.", 0f, 88f),
    BUST("Bust", "Bust", "Around the fullest part of the chest, tape level all the way round.", 0f, 146f),
    HIPS("Hips", "Hips", "Around the widest part of the hips and buttocks, feet together.", 0f, 240f),
    THIGH("Thigh", "Thigh", "Widest part of the thigh, just below the buttocks.", 0f, 318f),
    BICEPS_L("Biceps L", "Left biceps", "Middle of the upper arm, arm relaxed by your side.", 260f, 88f),
    WAIST("Waist", "Waist", "Narrowest point, usually just above the navel, after breathing out.", 260f, 190f);

    companion object {
        fun fromId(id: String): MeasurementSite? = values().firstOrNull { it.name == id }
    }
}
