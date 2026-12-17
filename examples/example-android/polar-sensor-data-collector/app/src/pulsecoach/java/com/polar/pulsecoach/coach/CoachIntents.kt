package com.polar.pulsecoach.coach

/** What a chat question is about. */
enum class CoachIntent {
    GREETING, STATUS, TODAY, WEIGHT, BODY_FAT, MEASUREMENTS, BMI, GOALS, PHOTOS, ZONES, HEART, HELP
}

/**
 * Matches free text to a [CoachIntent] with keyword and phrase patterns. Each pattern adds its
 * weight to its intent's score; the highest score wins, ties go to the earlier intent in
 * [patterns]. Returns null when nothing matches.
 */
object IntentMatcher {

    private class P(val regex: Regex, val weight: Int)

    private fun p(pattern: String, weight: Int = 2) = P(Regex("\\b(?:$pattern)\\b"), weight)

    /** Order matters for ties: specific topics before broad ones. */
    private val patterns: List<Pair<CoachIntent, List<P>>> = listOf(
        CoachIntent.BODY_FAT to listOf(p("body ?fat|fat ?%|fat percent(?:age)?|bf", 3), p("lean mass|muscle mass|fat mass")),
        CoachIntent.BMI to listOf(p("bmi|body mass index", 3)),
        CoachIntent.WEIGHT to listOf(p("weigh(?:t|ts|ing|ed)?|weigh-?ins?|kg|kilos?|scale|lbs?|pounds?", 3), p("lose|losing|lost|gain(?:ing|ed)?|heavier|lighter")),
        CoachIntent.MEASUREMENTS to listOf(p("measure(?:ment|ments|d)?|tape|waist|hips?|bust|chest|thighs?|biceps|arms?|inches|cm", 3), p("waist.to.(?:height|hip)", 2)),
        CoachIntent.PHOTOS to listOf(p("photos?|pictures?|pics?|selfies?|check-?in", 3)),
        CoachIntent.ZONES to listOf(p("zones?|max hr|max heart rate|z[1-5]", 3)),
        CoachIntent.HEART to listOf(p("heart|hr|hrv|rmssd|resting|pulse|bpm|recover(?:y|ed)?|overtrain(?:ing)?|tired|fatigue|sleep", 3)),
        CoachIntent.GOALS to listOf(p("goals?|targets?|deadline|on track|on pace|pace|aim", 3)),
        CoachIntent.TODAY to listOf(
            p("what should i do|what to do|what do i do|today|tonight|this morning|plan|workout|train(?:ing)?|session|exercise|next step", 3)
        ),
        CoachIntent.STATUS to listOf(
            p("how am i doing|how(?:'s| is) it going|how did i do|progress|overall|summary|summari[sz]e|update|status|report|trends?", 3),
            // Time words alone are a weak hint: "my week" is a status question, "lost this week" is about weight.
            p("week|month|lately", 1)
        ),
        CoachIntent.HELP to listOf(p("help|what can you|what do you know|who are you|how do you work|ai|bot|robot|scripted|script|llm|chat ?gpt|are you (?:real|human)", 3)),
        CoachIntent.GREETING to listOf(p("hi|hello|hey|morning|evening|thanks|thank you", 1))
    )

    fun normalize(text: String): String = text.lowercase()
        .replace('’', '\'')
        .replace(Regex("[^a-z0-9%'\\- ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun match(text: String): CoachIntent? {
        val t = normalize(text)
        if (t.isEmpty()) return null
        var best: CoachIntent? = null
        var bestScore = 0
        for ((intent, ps) in patterns) {
            val score = ps.sumOf { pat -> pat.regex.findAll(t).count() * pat.weight }
            if (score > bestScore) {
                best = intent
                bestScore = score
            }
        }
        return best
    }
}
