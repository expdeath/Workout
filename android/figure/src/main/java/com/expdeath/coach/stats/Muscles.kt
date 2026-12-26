package com.expdeath.coach.stats

/** Which of the seven groups an exercise belongs to, by its name — the rules
 *  behind the charts (Stats.muscleGroupOf) and the body pictures. Order
 *  matters: the first match wins. */
object Muscles {
    private val rules: List<Pair<String, Regex>> = listOf(
        "Cardio" to """bike|cycling|treadmill|stair|elliptical|jump rope|sprint|incline walk|\berg\b|swim|\brun(?:ning)?\b|\bjogg?(?:ing)?\b|\brower\b|row(?:ing)?\s*machine|cross[- ]?trainer|air ?dyne|assault ?bike|brisk walk|walking pad|\bhike\b|hiking|\bruck(?:ing)?\b|\bcardio\b""",
        "Core" to """plank|crunch|\babs?\b|core|russian|leg raise|knee raise|dead bug|pallof|rollout|woodchop""",
        "Legs" to """squat|\bleg\b|lunge|calf|hamstring|quad|glute|hip thrust|\brdl\b|romanian|adductor|abductor|step[- ]?up|nordic|kettlebell swing|\bkb swing\b""",
        "Back" to """\brows?\b|rowing|pulldown|pull[- ]?down|pull[- ]?up|chin[- ]?up|\blats?\b|deadlift|shrug|back extension|face pull|hyperextension""",
        "Shoulders" to """shoulder|overhead|\bohp\b|lateral raise|side raise|rear delt|delt|arnold|military|upright""",
        "Chest" to """bench|chest|\bpecs?\b|\bfly\b|flye|dips?\b|push[- ]?up|crossover|incline.*press""",
        "Arms" to """curl|tricep|bicep|pushdown|push[- ]?down|extension|skull|hammer|preacher|kickback|forearm|wrist""",
    ).map { (group, pattern) -> group to Regex(pattern, RegexOption.IGNORE_CASE) }

    fun groupOf(name: String?): String {
        val n = name ?: ""
        return rules.firstOrNull { (_, rule) -> rule.containsMatchIn(n) }?.first ?: "Other"
    }
}
