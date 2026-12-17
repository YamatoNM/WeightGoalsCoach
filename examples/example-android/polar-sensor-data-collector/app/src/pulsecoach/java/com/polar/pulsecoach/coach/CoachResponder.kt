package com.polar.pulsecoach.coach

import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.coach.CoachFormat.count
import com.polar.pulsecoach.coach.CoachFormat.date
import com.polar.pulsecoach.coach.CoachFormat.days
import com.polar.pulsecoach.coach.CoachFormat.num
import com.polar.pulsecoach.coach.CoachFormat.signed
import com.polar.pulsecoach.coach.CoachFormat.value
import com.polar.pulsecoach.goals.GoalKind
import com.polar.pulsecoach.goals.GoalMath
import com.polar.pulsecoach.goals.GoalSource
import com.polar.pulsecoach.goals.GoalType
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** One Coach chat message: the answer and the numbers behind it. */
data class CoachReply(val text: String, val evidence: String? = null)

/** A quick-prompt chip under the chat. */
data class QuickPrompt(val label: String, val intent: CoachIntent)

/**
 * Answers chat questions from templates filled with the user's own numbers. Every answer
 * comes from [CoachContext] and the ranked insights; when the data isn't there it says so.
 */
object CoachResponder {

    val quickPrompts = listOf(
        QuickPrompt("How am I doing?", CoachIntent.STATUS),
        QuickPrompt("What should I do today?", CoachIntent.TODAY),
        QuickPrompt("My weight trend", CoachIntent.WEIGHT),
        QuickPrompt("Goal progress", CoachIntent.GOALS),
        QuickPrompt("Measurements", CoachIntent.MEASUREMENTS),
        QuickPrompt("Body fat", CoachIntent.BODY_FAT)
    )

    const val FALLBACK =
        "I'm not sure what you mean. I work only from your Body log, goals, profile and Verity Sense data, so I can " +
            "answer about weight, body fat, measurements, BMI, goals, progress photos, heart rate, HRV, HR zones " +
            "and what to do today."

    fun reply(question: String, ctx: CoachContext, insights: List<CoachInsight>): CoachReply =
        answer(IntentMatcher.match(question), ctx, insights)

    fun answer(intent: CoachIntent?, ctx: CoachContext, insights: List<CoachInsight>): CoachReply = when (intent) {
        null -> CoachReply(FALLBACK)
        CoachIntent.GREETING -> CoachReply("Hi ${firstName(ctx)}. Ask me how you're doing, about your weight, measurements or goals, or what to do today.")
        CoachIntent.HELP -> help(ctx)
        CoachIntent.STATUS -> status(ctx, insights)
        CoachIntent.TODAY -> today(ctx, insights)
        CoachIntent.WEIGHT -> weight(ctx)
        CoachIntent.BODY_FAT -> bodyFat(ctx)
        CoachIntent.MEASUREMENTS -> measurements(ctx)
        CoachIntent.BMI -> bmi(ctx)
        CoachIntent.GOALS -> goals(ctx)
        CoachIntent.PHOTOS -> photos(ctx)
        CoachIntent.ZONES -> zones(ctx)
        CoachIntent.HEART -> heart(ctx)
    }

    /** First messages of a chat: a greeting with the top insights. */
    fun opening(ctx: CoachContext, insights: List<CoachInsight>, hour: Int): List<CoachReply> {
        val hello = when (hour) {
            in 5..11 -> "Morning"
            in 12..17 -> "Hi"
            else -> "Evening"
        } + ", ${firstName(ctx)}."
        val shown = insights.filter { it.kind != InsightKind.INFO || it.suggestion == null }.take(3)
        if (shown.isEmpty()) {
            return listOf(CoachReply("$hello Nothing stands out in your log right now. Ask me anything about it.", seen(ctx)))
        }
        return listOf(CoachReply("$hello Here's what stands out in your data.", seen(ctx))) +
            shown.map { CoachReply("${it.title}. ${it.message}", it.evidence) }
    }

    private fun firstName(ctx: CoachContext) = ctx.profile.name.trim().substringBefore(' ').ifEmpty { "there" }

    private fun seen(ctx: CoachContext) =
        count(ctx.weights.size, "weigh-in") + " · " + count(ctx.measurements.size, "measurement") + " · " +
            count(ctx.checkIns.size, "photo check-in") + " · " + count(ctx.goals.size, "goal") +
            (ctx.sessionsThisWeek?.let { " · " + count(it, "session") + " this week" } ?: "")

    private fun help(ctx: CoachContext) = CoachReply(
        "I'm a rule-based coach that runs on this phone, not a chat AI. I compare your latest numbers with your own " +
            "averages and goals: weight (7-day vs 28-day), body fat month on month, waist-to-height, goal pace and " +
            "deadlines, resting HR and HRV against your baseline, zone minutes and sessions this week, and when " +
            "it's time to log, measure or take photos.",
        "I can see: " + seen(ctx)
    )

    private fun hasBodyData(ctx: CoachContext) = ctx.weights.isNotEmpty() || ctx.measurements.isNotEmpty()

    private fun status(ctx: CoachContext, insights: List<CoachInsight>): CoachReply {
        if (!hasBodyData(ctx) && ctx.goals.isEmpty()) {
            return CoachReply(
                "Not enough data to say yet. Log a weigh-in or a waist measurement on the Body tab and set a goal, and I'll track the trend from there.",
                seen(ctx)
            )
        }
        val parts = mutableListOf<String>()
        val ev = mutableListOf<String>()
        ctx.latestWeight?.let { w ->
            val ch = BodyStats.weightChange(ctx.weights, 30)
            parts += "You weigh ${num(w.weightKg)} kg" + (ch?.let { ", ${signed(it.delta)} kg over ${days(ctx.daysSince(it.sinceTimestamp).coerceAtLeast(1))}" } ?: "") + "."
            ev += count(ctx.weights.size, "weigh-in")
        }
        BodyStats.latestBodyFat(ctx.weights)?.bodyFatPercent?.let { parts += "Body fat ${num(it)} %." }
        if (ctx.goals.isNotEmpty()) {
            val reached = ctx.goals.count { GoalMath.evaluate(it, ctx.metrics).reached }
            parts += "$reached of ${count(ctx.goals.size, "goal")} reached."
            ev += count(ctx.goals.size, "goal")
        }
        val top = insights.firstOrNull { it.kind != InsightKind.INFO }
        if (top != null) {
            parts += "The main thing right now: ${top.title.lowercase()}. ${top.message}"
            ev += top.evidence
        } else {
            parts += "Nothing needs attention; keep doing what you're doing."
        }
        return CoachReply(parts.joinToString(" "), ev.joinToString(" · "))
    }

    private fun today(ctx: CoachContext, insights: List<CoachInsight>): CoachReply {
        val actions = insights.filter { it.kind == InsightKind.NUDGE || it.kind == InsightKind.WARNING }
        val noHeart = if (ctx.restingHr == null) " I can't see heart data yet, so I can't judge recovery; go by how you feel." else ""
        if (actions.isEmpty()) {
            return CoachReply(
                "Nothing in your log needs doing today. Keep your routine: train as planned and log a weigh-in if it's a weigh-in day.$noHeart",
                seen(ctx)
            )
        }
        val first = actions[0]
        val also = actions.drop(1).take(2).joinToString("; ") { it.title.lowercase() }
        return CoachReply(
            "First: ${first.message}" + (if (also.isNotEmpty()) " Then, if you have time: $also." else "") + noHeart,
            first.evidence
        )
    }

    private fun weight(ctx: CoachContext): CoachReply {
        val latest = ctx.latestWeight ?: return CoachReply(
            "I have no weigh-ins yet, so I can't show a trend. Log one on the Body tab; two or three a week is enough."
        )
        val avg7 = ctx.weightAverage(7)
        val avg28 = ctx.weightAverage(28)
        val ch = BodyStats.weightChange(ctx.weights, 30)
        val slope = GoalMath.weightSlopePerDay(ctx.weights, ctx.now)
        val text = StringBuilder("Your latest weigh-in is ${num(latest.weightKg)} kg (${date(dayOf(ctx, latest.timestamp))}).")
        if (ch != null) text.append(" That's ${signed(ch.delta)} kg since ${date(dayOf(ctx, ch.sinceTimestamp))}.")
        if (slope != null) text.append(" Your 4-week trend is ${signed(slope * 7, 2)} kg a week.")
        else text.append(" I need 3 weigh-ins over at least a week to show a pace.")
        ctx.goals.firstOrNull { it.type == GoalType.WEIGHT }?.let { g ->
            val left = abs(g.target - latest.weightKg)
            val eta = GoalMath.daysToWeightTarget(ctx.weights, latest.weightKg, g.target, ctx.now)
            text.append(" ${num(left)} kg to your ${num(g.target)} kg goal")
            text.append(
                when {
                    GoalMath.evaluate(g, ctx.metrics).reached -> ", reached."
                    eta != null -> ", about ${days(eta.toLong())} at this pace."
                    slope != null -> "; the trend is moving away from it."
                    else -> "."
                }
            )
        }
        val ev = listOfNotNull(
            avg7?.let { "7-day avg ${num(it)} kg" },
            avg28?.let { "28-day avg ${num(it)} kg" },
            count(ctx.weights.count { it.timestamp > ctx.now - 28 * BodyStats.DAY_MS }, "weigh-in") + " in 28 days"
        )
        return CoachReply(text.toString(), ev.joinToString(" · "))
    }

    private fun bodyFat(ctx: CoachContext): CoachReply {
        val latest = BodyStats.latestBodyFat(ctx.weights)
        val bf = latest?.bodyFatPercent ?: ctx.profile.bodyFatPercent ?: return CoachReply(
            "I have no body-fat values yet. Add one with your next weigh-in on the Body tab, from the same scale each time."
        )
        val w = latest?.weightKg ?: ctx.profile.weightKg
        val text = StringBuilder("Your body fat is ${num(bf)} %")
        if (w != null) text.append(": ${num(w * bf / 100f)} kg fat and ${num(w * (1 - bf / 100f))} kg lean mass")
        text.append(".")
        val ch = BodyStats.bodyFatChangeVsLastMonth(ctx.weights)
        if (ch != null) text.append(" That's ${signed(ch.delta)} points since ${date(dayOf(ctx, ch.sinceTimestamp))}.")
        else text.append(" I need a value from at least 4 weeks ago to show a change.")
        ctx.goals.firstOrNull { it.type == GoalType.BODY_FAT }?.let {
            text.append(" ${num(abs(bf - it.target))} points to your ${num(it.target)} % goal.")
        }
        val count = ctx.weights.count { it.bodyFatPercent != null }
        return CoachReply(text.toString(), "$count body-fat readings" + (latest?.let { " · latest ${date(dayOf(ctx, it.timestamp))}" } ?: ""))
    }

    private fun measurements(ctx: CoachContext): CoachReply {
        val latest = ctx.latestMeasurements
        if (latest.isEmpty()) return CoachReply(
            "No tape measurements yet. Tap a site on the Body tab's body map to add one; waist is the most useful to start with."
        )
        val sites = MeasurementSite.values().filter { it in latest }.joinToString(", ") { site ->
            val v = latest.getValue(site).valueCm
            val ch = BodyStats.measurementChange(ctx.measurements, site)
            "${site.displayName.lowercase()} ${num(v)} cm" + (ch?.let { " (${signed(it)})" } ?: "")
        }
        val text = StringBuilder("Latest: ${sites.replaceFirstChar { it.uppercase() }}.")
        val waist = latest[MeasurementSite.WAIST]?.valueCm
        val h = ctx.heightCm
        if (waist != null && h != null) {
            val r = waist / h
            text.append(" Waist-to-height is ${num(r, 2)}, " + if (r < 0.5f) "under the 0.5 line." else "over the 0.5 line by ${num(waist - h * 0.5f)} cm.")
        }
        BodyStats.waistToHip(latest)?.let { text.append(" Waist-to-hip is ${num(it, 2)}.") }
        val last = ctx.measurements.maxOf { it.timestamp }
        val full = BodyStats.lastFullCheck(ctx.measurements, ctx.zone)
        return CoachReply(
            text.toString(),
            "${ctx.measurements.size} measurements · last ${date(dayOf(ctx, last))}" + (full?.let { " · last full check ${date(it)}" } ?: "")
        )
    }

    private fun bmi(ctx: CoachContext): CoachReply {
        val w = ctx.metrics.weightKg ?: return CoachReply("I need a weight to work out your BMI. Log a weigh-in on the Body tab.")
        val h = ctx.heightCm ?: return CoachReply("I need your height to work out your BMI. Add it in Settings → Profile.")
        val bmi = BodyStats.bmi(w, h) ?: return CoachReply(FALLBACK)
        return CoachReply(
            "Your BMI is ${num(bmi)} (${BodyStats.bmiLabel(bmi).lowercase()}). BMI ignores muscle, so waist-to-height and body fat tell you more.",
            "${num(w)} kg / (${num(h / 100f, 2)} m)²"
        )
    }

    private fun goals(ctx: CoachContext): CoachReply {
        if (ctx.goals.isEmpty()) {
            val s = com.polar.pulsecoach.goals.GoalSuggester.suggest(ctx.metrics, ctx.goals, ctx.dismissedSuggestions, ctx.now)
            return CoachReply(
                "You have no goals yet." + (s?.let { " A good first one: ${it.type.label.lowercase()} to ${goalTarget(it.type, it.target)}. ${it.reason}" } ?: " Add one on the Goals tab."),
                "0 goals"
            )
        }
        val lines = ctx.goals.map { g ->
            val st = GoalMath.evaluate(g, ctx.metrics)
            val name = g.type.label
            val target = goalTarget(g.type, g.target)
            when {
                st.current == null && g.type.source == GoalSource.DEVICE -> "$name $target: tracked from your Verity Sense once it records data"
                st.current == null -> "$name $target: no data yet"
                st.reached -> "$name $target: reached"
                g.type.kind == GoalKind.WEEKLY -> "$name $target: ${num(st.current, 0)} so far this week"
                else -> "$name $target: ${value(st.current, g.type)} now, ${(st.progress * 100).roundToInt()} % of the way" +
                    (g.deadlineEpochDay?.let { ", due ${date(LocalDate.ofEpochDay(it))}" } ?: "")
            }
        }
        val reached = ctx.goals.count { GoalMath.evaluate(it, ctx.metrics).reached }
        return CoachReply(lines.joinToString(". ") + ".", "$reached of ${count(ctx.goals.size, "goal")} reached")
    }

    private fun goalTarget(type: GoalType, target: Float) =
        if (type.kind == GoalKind.WEEKLY) "${num(target, 0)} a week" else value(target, type)

    private fun photos(ctx: CoachContext): CoachReply {
        val weeks = ctx.profile.photoReminderWeeks ?: BodyStats.DEFAULT_PHOTO_WEEKS
        val until = BodyStats.daysUntilNextPhotos(ctx.checkIns, weeks, ctx.today, ctx.zone)
            ?: return CoachReply("No progress photos yet. Take front, side and back on the Body tab, in the same light each time.", "Reminder every $weeks weeks")
        val last = ctx.checkIns.maxOf { it.timestamp }
        return CoachReply(
            "${BodyStats.nextPhotosLabel(until)}. Your last set is from ${date(dayOf(ctx, last))}.",
            count(ctx.checkIns.size, "check-in") + " · reminder every $weeks weeks"
        )
    }

    private fun zones(ctx: CoachContext): CoachReply {
        val p = ctx.profile
        val max = p.maxHr ?: return CoachReply("I need your age or a measured max HR to set your zones. Add it in Settings → Profile.")
        val zones = p.zones.joinToString(", ") { z -> if (z.highBpm == null) "Z${z.number} ${z.lowBpm}+" else "Z${z.number} ${z.lowBpm}–${z.highBpm}" }
        val source = if (p.maxHrOverride != null) "measured max HR $max bpm" else "max HR $max bpm estimated from age ${p.age} (208 − 0.7 × age)"
        return CoachReply("Your zones: $zones bpm. Most easy training belongs in Zone 2.", "Based on $source")
    }

    private fun heart(ctx: CoachContext): CoachReply {
        val rhr = ctx.restingHr
        if (rhr == null) {
            return CoachReply(
                "I can't see heart data yet. Once your Verity Sense records resting HR and HRV, I'll compare them with your own baseline each morning and tell you when to ease off.",
                "Heart rate · no data yet"
            )
        }
        val base = ctx.restingHrBaseline
        val hrv = ctx.rmssdMs
        val text = StringBuilder("Your resting HR is ${num(rhr, 0)} bpm")
        if (base != null) text.append(", ${signed(rhr - base, 0)} on your 28-day average")
        text.append(".")
        if (hrv != null) text.append(" HRV is ${num(hrv, 0)} ms" + (ctx.rmssdBaselineMs?.let { " (average ${num(it, 0)} ms)" } ?: "") + ".")
        return CoachReply(text.toString(), listOfNotNull(base?.let { "28-day avg ${num(it, 0)} bpm" }, ctx.rmssdBaselineMs?.let { "14-day HRV ${num(it, 0)} ms" }).joinToString(" · ").ifEmpty { null })
    }

    private fun dayOf(ctx: CoachContext, ts: Long): LocalDate = Instant.ofEpochMilli(ts).atZone(ctx.zone).toLocalDate()
}
