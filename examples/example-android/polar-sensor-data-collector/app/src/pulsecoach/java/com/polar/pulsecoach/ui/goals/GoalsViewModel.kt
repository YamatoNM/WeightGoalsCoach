package com.polar.pulsecoach.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.goals.Goal
import com.polar.pulsecoach.goals.GoalKind
import com.polar.pulsecoach.goals.GoalMath
import com.polar.pulsecoach.goals.GoalMetrics
import com.polar.pulsecoach.goals.GoalRepository
import com.polar.pulsecoach.goals.GoalSource
import com.polar.pulsecoach.goals.GoalSuggester
import com.polar.pulsecoach.goals.GoalSuggestion
import com.polar.pulsecoach.goals.GoalType
import com.polar.pulsecoach.goals.GoalsData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/** One goal as the screen shows it. */
data class GoalCardUi(
    val id: Long,
    val title: String,
    /** Top-right mono label: "by 30 Nov", "4 days left", "new", "reached". */
    val label: String,
    /** Big number, or null while there is no data. */
    val value: String?,
    /** Text after the number: "/ 4", "kg", "/ 90 min". */
    val valueSuffix: String,
    /** Line under the number: "started at 56", "Tracked from your Verity Sense." */
    val note: String?,
    val progress: Float,
    val reached: Boolean,
    /** Short text for the ring: "3/4", "64%". */
    val ringText: String,
    /** Coach hint for the top card. */
    val hint: String
)

data class SuggestionUi(val suggestion: GoalSuggestion, val title: String)

/** The "New goal" form. */
data class NewGoalDraft(
    val type: GoalType = GoalType.SESSIONS_PER_WEEK,
    val target: String = "",
    val zone: Int = 2,
    /** null = no deadline. Only used by TARGET goals. */
    val deadlineWeeks: Int? = null,
    val error: String? = null
)

data class GoalsUiState(
    val loaded: Boolean = false,
    val month: String = "",
    val top: GoalCardUi? = null,
    val others: List<GoalCardUi> = emptyList(),
    val suggestion: SuggestionUi? = null,
    /** Current values for the form's "Now: …" hint. */
    val nowValues: Map<GoalType, String> = emptyMap(),
    val draft: NewGoalDraft? = null,
    val message: String? = null
)

private data class Local(val draft: NewGoalDraft? = null, val message: String? = null)

@HiltViewModel
class GoalsViewModel @Inject constructor(private val repository: GoalRepository) : ViewModel() {

    private val local = MutableStateFlow(Local())

    val state: StateFlow<GoalsUiState> = combine(repository.data, local) { data, l ->
        val base = if (data == null) GoalsUiState() else present(data, LocalDate.now(), System.currentTimeMillis())
        base.copy(draft = l.draft, message = l.message)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalsUiState())

    fun openNewGoal() = local.update { it.copy(draft = NewGoalDraft()) }
    fun closeNewGoal() = local.update { it.copy(draft = null) }
    fun consumeMessage() = local.update { it.copy(message = null) }

    fun onType(type: GoalType) = editDraft { it.copy(type = type, target = "", error = null, deadlineWeeks = if (type.kind == GoalKind.WEEKLY) null else it.deadlineWeeks) }
    fun onTarget(v: String) = editDraft { it.copy(target = v, error = null) }
    fun onZone(z: Int) = editDraft { it.copy(zone = z) }
    fun onDeadline(weeks: Int?) = editDraft { it.copy(deadlineWeeks = weeks) }

    fun saveNewGoal() {
        val d = local.value.draft ?: return
        val t = d.target.trim().replace(',', '.').toFloatOrNull()
        val r = d.type.range
        if (t == null || t !in r) {
            editDraft { it.copy(error = "Enter ${fmt(r.start, d.type.decimals)}–${fmt(r.endInclusive, d.type.decimals)} ${d.type.unit}") }
            return
        }
        val target = if (d.type.decimals == 0) Math.round(t).toFloat() else t
        val deadline = d.deadlineWeeks?.let { LocalDate.now().plusWeeks(it.toLong()).toEpochDay() }
        local.update { it.copy(draft = null) }
        launchSafely { repository.addGoal(d.type, target, d.zone.takeIf { d.type == GoalType.ZONE_MINUTES_PER_WEEK }, deadline) }
    }

    fun deleteGoal(id: Long) = launchSafely { repository.deleteGoal(id) }

    fun acceptSuggestion(s: GoalSuggestion) {
        val deadline = s.deadlineWeeks?.let { LocalDate.now().plusWeeks(it.toLong()).toEpochDay() }
        launchSafely { repository.addGoal(s.type, s.target, s.zone, deadline) }
    }

    fun dismissSuggestion(id: String) = launchSafely { repository.dismissSuggestion(id) }

    private fun present(data: GoalsData, today: LocalDate, now: Long): GoalsUiState =
        Presenter.present(data, GoalSuggester.suggest(data.metrics, data.goals, data.dismissedAt, now), today, now)

    private fun editDraft(f: (NewGoalDraft) -> NewGoalDraft) = local.update { l -> l.draft?.let { l.copy(draft = f(it)) } ?: l }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                local.update { it.copy(message = "Couldn't save. ${e.message ?: ""}".trim()) }
            }
        }
    }
}

/** Turns goal data into screen text. Pure, so it can be unit-tested. */
object Presenter {
    private val DATE = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

    fun present(data: GoalsData, suggestion: GoalSuggestion?, today: LocalDate, now: Long): GoalsUiState {
        val m = data.metrics
        val cards = data.goals.map { card(it, m, today, now) }
        // The ring card shows the first weekly goal, as in the design; else the first goal.
        val topIndex = data.goals.indexOfFirst { it.type.kind == GoalKind.WEEKLY }.takeIf { it >= 0 } ?: 0
        return GoalsUiState(
            loaded = true,
            month = today.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
            top = cards.getOrNull(topIndex),
            others = cards.filterIndexed { i, _ -> i != topIndex },
            suggestion = suggestion?.let { SuggestionUi(it, title(it.type, it.target, it.zone)) },
            nowValues = GoalType.values().mapNotNull { t ->
                GoalMath.currentValue(Goal(0, t, 1f, 2, null, 0), m)?.let { t to "${fmt(it, t.decimals)} ${t.unit}" }
            }.toMap()
        )
    }

    fun title(type: GoalType, target: Float, zone: Int?): String {
        val t = fmt(target, type.decimals)
        return when (type) {
            GoalType.SESSIONS_PER_WEEK -> "Train $t× a week"
            GoalType.ZONE_MINUTES_PER_WEEK -> "$t min in Zone ${zone ?: 2} a week"
            GoalType.WEIGHT -> "Weight to $t kg"
            GoalType.BODY_FAT -> "Body fat to $t %"
            GoalType.WAIST -> "Waist to $t cm"
            GoalType.RESTING_HR -> "Resting HR to $t bpm"
        }
    }

    fun card(goal: Goal, m: GoalMetrics, today: LocalDate, now: Long): GoalCardUi {
        val type = goal.type
        val status = GoalMath.evaluate(goal, m)
        val cur = status.current
        val createdToday = Instant.ofEpochMilli(goal.createdAt).atZone(ZoneId.systemDefault()).toLocalDate() == today
        val daysLeft = GoalMath.daysLeftInWeek(today)

        val label = when {
            status.reached && type.kind == GoalKind.WEEKLY -> "done"
            status.reached -> "reached"
            createdToday -> "new"
            type.kind == GoalKind.WEEKLY -> if (daysLeft == 0) "last day" else "${daysLeft + 1} days left"
            goal.deadlineEpochDay == null -> "no deadline"
            today.toEpochDay() > goal.deadlineEpochDay -> "overdue"
            else -> "by ${LocalDate.ofEpochDay(goal.deadlineEpochDay).format(DATE)}"
        }
        val suffix = when (type.kind) {
            GoalKind.WEEKLY -> "/ ${fmt(goal.target, 0)}" + if (type == GoalType.ZONE_MINUTES_PER_WEEK) " min" else ""
            GoalKind.TARGET -> type.unit
        }
        val note = when {
            cur == null && type.source == GoalSource.DEVICE -> "Tracked from your Verity Sense."
            cur == null -> "Log it on the Body tab to start tracking."
            type.kind == GoalKind.TARGET && goal.startValue != null -> "started at ${fmt(goal.startValue, type.decimals)}"
            else -> null
        }
        val ring = when {
            cur == null -> "–"
            type.kind == GoalKind.WEEKLY -> "${fmt(cur, 0)}/${fmt(goal.target, 0)}"
            else -> "${Math.round(status.progress * 100)}%"
        }
        return GoalCardUi(
            id = goal.id,
            title = title(type, goal.target, goal.zone),
            label = label,
            value = cur?.let { fmt(it, type.decimals) },
            valueSuffix = suffix,
            note = note,
            progress = status.progress,
            reached = status.reached,
            ringText = ring,
            hint = hint(goal, cur, status.reached, m, today, now)
        )
    }

    /** Rule-based one-liner for the ring card. */
    fun hint(goal: Goal, cur: Float?, reached: Boolean, m: GoalMetrics, today: LocalDate, now: Long): String {
        val type = goal.type
        if (cur == null) {
            return if (type.source == GoalSource.DEVICE) "Connect your Verity Sense to start tracking this goal."
            else "Add a ${type.label.lowercase()} entry on the Body tab to start tracking."
        }
        val daysLeft = GoalMath.daysLeftInWeek(today)
        return when (type) {
            GoalType.SESSIONS_PER_WEEK -> {
                val left = (goal.target - cur).toInt()
                when {
                    left <= 0 -> "Done for this week. Easy days and sleep count too."
                    left == 1 -> "One session to go. An easy 30-min Zone 2 session would close it out without adding fatigue."
                    left > daysLeft + 1 -> "$left sessions to go and ${daysLeft + 1} days left. Don't stack hard days to catch up."
                    else -> "$left sessions to go with ${daysLeft + 1} days left this week."
                }
            }
            GoalType.ZONE_MINUTES_PER_WEEK -> {
                val left = (goal.target - cur).toInt()
                if (left <= 0) "Zone ${goal.zone ?: 2} done for this week."
                else "$left min of Zone ${goal.zone ?: 2} to go with ${daysLeft + 1} days left this week."
            }
            GoalType.WEIGHT -> {
                val left = abs(goal.target - cur)
                if (reached) "Target reached. Keep logging to hold it."
                else {
                    val days = GoalMath.daysToWeightTarget(m.weights, cur, goal.target, now)
                    val base = "${fmt(left, 1)} kg to go."
                    when {
                        days != null -> "$base At your 4-week pace you'd get there around ${today.plusDays(days.toLong()).format(DATE)}."
                        GoalMath.weightSlopePerDay(m.weights, now) != null -> "$base Your 4-week trend is moving away from it."
                        else -> "$base Weigh in a few times a week to see your pace."
                    }
                }
            }
            else -> if (reached) "Target reached." else "${fmt(abs(goal.target - cur), type.decimals)} ${type.unit} to go."
        }
    }
}

internal fun fmt(v: Float, decimals: Int): String =
    if (decimals == 0) Math.round(v).toString() else String.format(Locale.getDefault(), "%.${decimals}f", v)
