package com.example.reminder

import com.example.data.Note
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class RepeatUnit(val rruleName: String, val singular: String, val plural: String) {
    MINUTE("MINUTELY", "minute", "minutes"),
    HOUR("HOURLY", "hour", "hours"),
    DAY("DAILY", "day", "days"),
    WEEK("WEEKLY", "week", "weeks"),
    MONTH("MONTHLY", "month", "months"),
    YEAR("YEARLY", "year", "years");

    fun labelFor(interval: Int): String = if (interval <= 1) singular else plural

    companion object {
        fun fromRrule(value: String?): RepeatUnit? =
            entries.firstOrNull { it.rruleName.equals(value?.trim(), ignoreCase = true) }
    }
}

enum class RepeatEndType {
    NEVER,
    ON_DATE,
    AFTER_OCCURRENCES
}

enum class MonthlyMode {
    DAY_OF_MONTH,
    NTH_WEEKDAY
}

/**
 * Full Google Tasks-compatible recurrence rule model.
 * Serialized into Note.repeatFrequency as a compact RFC-style RRULE string so it requires
 * zero database migrations and syncs cleanly with Firestore across devices.
 */
data class RecurrenceRule(
    val interval: Int = 1,
    val unit: RepeatUnit = RepeatUnit.WEEK,
    /** Calendar.SUNDAY (1) .. Calendar.SATURDAY (7) */
    val daysOfWeek: Set<Int> = emptySet(),
    val monthlyMode: MonthlyMode = MonthlyMode.DAY_OF_MONTH,
    val hourOfDay: Int? = null,
    val minuteOfHour: Int? = null,
    /** Epoch millis representing the start date (at 00:00 or scheduled time). */
    val startDateMillis: Long? = null,
    val endType: RepeatEndType = RepeatEndType.NEVER,
    /** Epoch millis for end date/time (inclusive). */
    val endDateMillis: Long? = null,
    /** Max total occurrences when endType == AFTER_OCCURRENCES. */
    val maxOccurrences: Int? = null,
    /** Number of occurrences already fired. */
    val completedOccurrences: Int = 0
) {
    fun normalized(): RecurrenceRule {
        val safeInterval = interval.coerceIn(1, 999)
        val safeMax = maxOccurrences?.coerceIn(1, 999)
        val safeDays = if (unit == RepeatUnit.WEEK && daysOfWeek.isEmpty() && startDateMillis != null) {
            val cal = Calendar.getInstance().apply { timeInMillis = startDateMillis }
            setOf(cal.get(Calendar.DAY_OF_WEEK))
        } else {
            daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
        }
        return copy(
            interval = safeInterval,
            daysOfWeek = safeDays,
            maxOccurrences = if (endType == RepeatEndType.AFTER_OCCURRENCES) (safeMax ?: 10) else null,
            endDateMillis = if (endType == RepeatEndType.ON_DATE) endDateMillis else null,
            completedOccurrences = completedOccurrences.coerceAtLeast(0)
        )
    }

    /** Encodes into the string stored in Note.repeatFrequency. */
    fun encode(): String {
        val n = normalized()
        val parts = mutableListOf<String>()
        parts.add("FREQ=${n.unit.rruleName}")
        parts.add("INTERVAL=${n.interval}")
        if (n.unit == RepeatUnit.WEEK && n.daysOfWeek.isNotEmpty()) {
            val codes = n.daysOfWeek
                .sortedBy { weekdaySortOrder(it) }
                .mapNotNull { DAY_CODES[it] }
                .joinToString(",")
            if (codes.isNotEmpty()) {
                parts.add("BYDAY=$codes")
            }
        }
        if (n.unit == RepeatUnit.MONTH) {
            parts.add("MMODE=${n.monthlyMode.name}")
        }
        if (n.hourOfDay != null && n.minuteOfHour != null) {
            val hh = n.hourOfDay.coerceIn(0, 23).toString().padStart(2, '0')
            val mm = n.minuteOfHour.coerceIn(0, 59).toString().padStart(2, '0')
            parts.add("TIME=$hh:$mm")
        }
        if (n.startDateMillis != null) {
            parts.add("START=${n.startDateMillis}")
        }
        when (n.endType) {
            RepeatEndType.ON_DATE -> {
                n.endDateMillis?.let { parts.add("UNTIL=$it") }
            }
            RepeatEndType.AFTER_OCCURRENCES -> {
                n.maxOccurrences?.let { parts.add("COUNT=$it") }
            }
            RepeatEndType.NEVER -> Unit
        }
        if (n.completedOccurrences > 0) {
            parts.add("DONE=${n.completedOccurrences}")
        }
        return RRULE_PREFIX + parts.joinToString(";")
    }

    /** Legacy repeatIntervalMinutes mirror for backwards compatibility. */
    fun legacyIntervalMinutes(): Int? {
        return when (unit) {
            RepeatUnit.MINUTE -> interval.coerceAtLeast(1)
            RepeatUnit.HOUR -> (interval.coerceAtLeast(1)) * 60
            else -> null
        }
    }

    /** Legacy repeatUntilTime mirror for backwards compatibility. */
    fun legacyUntilTime(): Long? {
        return if (endType == RepeatEndType.ON_DATE) endDateMillis else null
    }

    companion object {
        const val RRULE_PREFIX = "RRULE:"

        private val DAY_CODES = mapOf(
            Calendar.SUNDAY to "SU",
            Calendar.MONDAY to "MO",
            Calendar.TUESDAY to "TU",
            Calendar.WEDNESDAY to "WE",
            Calendar.THURSDAY to "TH",
            Calendar.FRIDAY to "FR",
            Calendar.SATURDAY to "SA"
        )

        private val CODE_TO_DAY = DAY_CODES.entries.associate { (k, v) -> v to k }

        private val DAY_SHORT_NAMES = mapOf(
            Calendar.SUNDAY to "Sun",
            Calendar.MONDAY to "Mon",
            Calendar.TUESDAY to "Tue",
            Calendar.WEDNESDAY to "Wed",
            Calendar.THURSDAY to "Thu",
            Calendar.FRIDAY to "Fri",
            Calendar.SATURDAY to "Sat"
        )

        val WEEKDAY_ORDER = listOf(
            Calendar.SUNDAY,
            Calendar.MONDAY,
            Calendar.TUESDAY,
            Calendar.WEDNESDAY,
            Calendar.THURSDAY,
            Calendar.FRIDAY,
            Calendar.SATURDAY
        )

        private val DAY_INITIALS = mapOf(
            Calendar.SUNDAY to "S",
            Calendar.MONDAY to "M",
            Calendar.TUESDAY to "T",
            Calendar.WEDNESDAY to "W",
            Calendar.THURSDAY to "T",
            Calendar.FRIDAY to "F",
            Calendar.SATURDAY to "S"
        )

        fun dayInitial(dayOfWeek: Int): String = DAY_INITIALS[dayOfWeek] ?: ""

        fun dayShortName(dayOfWeek: Int): String = DAY_SHORT_NAMES[dayOfWeek] ?: ""

        fun weekdaySortOrder(dayOfWeek: Int): Int = WEEKDAY_ORDER.indexOf(dayOfWeek).takeIf { it >= 0 } ?: 7

        /** Returns true if the note/string has an active repeating rule (not null, blank, or "once"). */
        fun isRepeating(rawFrequency: String?): Boolean {
            val trimmed = rawFrequency?.trim() ?: return false
            return trimmed.isNotEmpty() && !trimmed.equals("once", ignoreCase = true)
        }

        /**
         * Decodes either a new RRULE:... string or any legacy frequency ("minutes", "daily",
         * "weekly", "monthly", "yearly"). Returns null for one-time / non-repeating notes.
         */
        fun decode(
            rawFrequency: String?,
            legacyIntervalMinutes: Int? = null,
            legacyUntilTime: Long? = null,
            anchorTime: Long? = null
        ): RecurrenceRule? {
            val trimmed = rawFrequency?.trim() ?: return null
            if (trimmed.isEmpty() || trimmed.equals("once", ignoreCase = true)) return null

            val anchorCal = anchorTime?.let { Calendar.getInstance().apply { timeInMillis = it } }

            if (trimmed.startsWith(RRULE_PREFIX, ignoreCase = true)) {
                val body = trimmed.substring(RRULE_PREFIX.length)
                val kv = mutableMapOf<String, String>()
                body.split(";").forEach { token ->
                    val eq = token.indexOf('=')
                    if (eq > 0) {
                        kv[token.substring(0, eq).uppercase(Locale.US)] = token.substring(eq + 1)
                    }
                }
                val unit = RepeatUnit.fromRrule(kv["FREQ"]) ?: RepeatUnit.DAY
                val interval = kv["INTERVAL"]?.toIntOrNull()?.coerceIn(1, 999) ?: 1
                val days = kv["BYDAY"]
                    ?.split(",")
                    ?.mapNotNull { CODE_TO_DAY[it.trim().uppercase(Locale.US)] }
                    ?.toSet()
                    ?: emptySet()
                val monthlyMode = kv["MMODE"]?.let {
                    runCatching { MonthlyMode.valueOf(it) }.getOrNull()
                } ?: MonthlyMode.DAY_OF_MONTH
                val timeParts = kv["TIME"]?.split(":")
                val hour = timeParts?.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..23 }
                    ?: anchorCal?.get(Calendar.HOUR_OF_DAY)
                val minute = timeParts?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..59 }
                    ?: anchorCal?.get(Calendar.MINUTE)
                val startMillis = kv["START"]?.toLongOrNull() ?: anchorTime
                val untilMillis = kv["UNTIL"]?.toLongOrNull() ?: legacyUntilTime
                val count = kv["COUNT"]?.toIntOrNull()?.coerceIn(1, 999)
                val done = kv["DONE"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                val endType = when {
                    count != null -> RepeatEndType.AFTER_OCCURRENCES
                    untilMillis != null -> RepeatEndType.ON_DATE
                    else -> RepeatEndType.NEVER
                }
                return RecurrenceRule(
                    interval = interval,
                    unit = unit,
                    daysOfWeek = days,
                    monthlyMode = monthlyMode,
                    hourOfDay = hour,
                    minuteOfHour = minute,
                    startDateMillis = startMillis,
                    endType = endType,
                    endDateMillis = untilMillis,
                    maxOccurrences = count,
                    completedOccurrences = done
                ).normalized()
            }

            // Legacy format compatibility
            val endType = if (legacyUntilTime != null) RepeatEndType.ON_DATE else RepeatEndType.NEVER
            val hour = anchorCal?.get(Calendar.HOUR_OF_DAY)
            val minute = anchorCal?.get(Calendar.MINUTE)
            val dow = anchorCal?.get(Calendar.DAY_OF_WEEK)

            return when (trimmed.lowercase(Locale.US)) {
                "minutes", "minutely" -> RecurrenceRule(
                    interval = (legacyIntervalMinutes ?: 15).coerceAtLeast(1),
                    unit = RepeatUnit.MINUTE,
                    hourOfDay = hour,
                    minuteOfHour = minute,
                    startDateMillis = anchorTime,
                    endType = endType,
                    endDateMillis = legacyUntilTime
                )
                "hourly", "hour", "hours" -> RecurrenceRule(
                    interval = 1,
                    unit = RepeatUnit.HOUR,
                    hourOfDay = hour,
                    minuteOfHour = minute,
                    startDateMillis = anchorTime,
                    endType = endType,
                    endDateMillis = legacyUntilTime
                )
                "daily", "day", "days" -> RecurrenceRule(
                    interval = 1,
                    unit = RepeatUnit.DAY,
                    hourOfDay = hour,
                    minuteOfHour = minute,
                    startDateMillis = anchorTime,
                    endType = endType,
                    endDateMillis = legacyUntilTime
                )
                "weekly", "week", "weeks" -> RecurrenceRule(
                    interval = 1,
                    unit = RepeatUnit.WEEK,
                    daysOfWeek = if (dow != null) setOf(dow) else setOf(Calendar.SUNDAY),
                    hourOfDay = hour,
                    minuteOfHour = minute,
                    startDateMillis = anchorTime,
                    endType = endType,
                    endDateMillis = legacyUntilTime
                )
                "monthly", "month", "months" -> RecurrenceRule(
                    interval = 1,
                    unit = RepeatUnit.MONTH,
                    monthlyMode = MonthlyMode.DAY_OF_MONTH,
                    hourOfDay = hour,
                    minuteOfHour = minute,
                    startDateMillis = anchorTime,
                    endType = endType,
                    endDateMillis = legacyUntilTime
                )
                "yearly", "year", "years" -> RecurrenceRule(
                    interval = 1,
                    unit = RepeatUnit.YEAR,
                    hourOfDay = hour,
                    minuteOfHour = minute,
                    startDateMillis = anchorTime,
                    endType = endType,
                    endDateMillis = legacyUntilTime
                )
                else -> null
            }
        }

        fun defaultFor(anchorTime: Long): RecurrenceRule {
            val cal = Calendar.getInstance().apply { timeInMillis = anchorTime }
            return RecurrenceRule(
                interval = 1,
                unit = RepeatUnit.WEEK,
                daysOfWeek = setOf(cal.get(Calendar.DAY_OF_WEEK)),
                monthlyMode = MonthlyMode.DAY_OF_MONTH,
                hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                minuteOfHour = cal.get(Calendar.MINUTE),
                startDateMillis = anchorTime,
                endType = RepeatEndType.NEVER
            )
        }

        /**
         * Computes the FIRST valid trigger timestamp >= [minTime] for a newly configured rule.
         */
        fun computeFirstTrigger(rule: RecurrenceRule, nowMillis: Long = System.currentTimeMillis()): Long? {
            val n = rule.normalized()
            if (n.endType == RepeatEndType.AFTER_OCCURRENCES && n.completedOccurrences >= (n.maxOccurrences ?: 0)) {
                return null
            }
            val startBase = n.startDateMillis ?: nowMillis
            val cal = Calendar.getInstance().apply {
                timeInMillis = startBase
                if (n.hourOfDay != null) set(Calendar.HOUR_OF_DAY, n.hourOfDay)
                if (n.minuteOfHour != null) set(Calendar.MINUTE, n.minuteOfHour)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            // If Weekly and selected days don't include start day, advance to first matching day on/after start date
            if (n.unit == RepeatUnit.WEEK && n.daysOfWeek.isNotEmpty()) {
                val candidate = findNextWeeklyOccurrence(
                    fromMillis = cal.timeInMillis,
                    anchorStartMillis = cal.timeInMillis,
                    rule = n,
                    inclusive = true
                ) ?: return null
                return if (candidate > nowMillis) {
                    withinEnd(candidate, n)
                } else {
                    computeNextOccurrenceAfter(candidate, n, nowMillis)
                }
            }

            return if (cal.timeInMillis > nowMillis) {
                withinEnd(cal.timeInMillis, n)
            } else {
                computeNextOccurrenceAfter(cal.timeInMillis, n, nowMillis)
            }
        }

        /**
         * Computes the next trigger strictly after both [lastScheduledTime] and [nowMillis],
         * honoring DST, calendar months/years, selected weekdays, end date, and occurrence limits.
         */
        fun computeNextOccurrenceAfter(
            lastScheduledTime: Long,
            rule: RecurrenceRule,
            nowMillis: Long = System.currentTimeMillis()
        ): Long? {
            val n = rule.normalized()
            if (n.endType == RepeatEndType.AFTER_OCCURRENCES && n.completedOccurrences >= (n.maxOccurrences ?: 0)) {
                return null
            }
            val anchor = n.startDateMillis ?: lastScheduledTime
            val targetTime = maxOf(lastScheduledTime, nowMillis)

            val candidate: Long? = when (n.unit) {
                RepeatUnit.MINUTE -> {
                    val stepMs = n.interval * 60_000L
                    var t = lastScheduledTime + stepMs
                    if (t <= targetTime) {
                        val steps = ((targetTime - t) / stepMs) + 1
                        t += steps * stepMs
                    }
                    t
                }
                RepeatUnit.HOUR -> {
                    val stepMs = n.interval * 3_600_000L
                    var t = lastScheduledTime + stepMs
                    if (t <= targetTime) {
                        val steps = ((targetTime - t) / stepMs) + 1
                        t += steps * stepMs
                    }
                    t
                }
                RepeatUnit.DAY -> {
                    val anchorCal = baseCalWithTime(anchor, n)
                    val cand = baseCalWithTime(lastScheduledTime, n)
                    cand.add(Calendar.DAY_OF_YEAR, n.interval)
                    // Catch up if far in the past
                    while (cand.timeInMillis <= targetTime) {
                        cand.add(Calendar.DAY_OF_YEAR, n.interval)
                    }
                    // Preserve exact configured time-of-day across DST shifts
                    applyTimeOfDay(cand, anchorCal, n)
                    cand.timeInMillis
                }
                RepeatUnit.WEEK -> {
                    findNextWeeklyOccurrence(
                        fromMillis = targetTime + 1_000L,
                        anchorStartMillis = anchor,
                        rule = n,
                        inclusive = true
                    )
                }
                RepeatUnit.MONTH -> {
                    val anchorCal = baseCalWithTime(anchor, n)
                    val anchorDom = anchorCal.get(Calendar.DAY_OF_MONTH)
                    val anchorDow = anchorCal.get(Calendar.DAY_OF_WEEK)
                    val anchorOrdinal = ((anchorDom - 1) / 7) + 1
                    val isLastWeekday = isLastWeekdayOfMonth(anchorCal)

                    var monthOffset = 1
                    val maxIterations = 240 // 20 years safety bound
                    var result: Long? = null
                    val startYear = anchorCal.get(Calendar.YEAR)
                    val startMonth = anchorCal.get(Calendar.MONTH)
                    var iterations = 0
                    while (iterations < maxIterations) {
                        val cand = Calendar.getInstance().apply {
                            clear()
                            set(Calendar.YEAR, startYear)
                            set(Calendar.MONTH, startMonth)
                            set(Calendar.DAY_OF_MONTH, 1)
                            add(Calendar.MONTH, monthOffset * n.interval)
                            if (n.monthlyMode == MonthlyMode.NTH_WEEKDAY) {
                                setToNthWeekdayOfMonth(this, anchorDow, anchorOrdinal, isLastWeekday)
                            } else {
                                val maxDom = getActualMaximum(Calendar.DAY_OF_MONTH)
                                set(Calendar.DAY_OF_MONTH, anchorDom.coerceAtMost(maxDom))
                            }
                            applyTimeOfDay(this, anchorCal, n)
                        }
                        if (cand.timeInMillis > targetTime) {
                            result = cand.timeInMillis
                            break
                        }
                        monthOffset++
                        iterations++
                    }
                    result
                }
                RepeatUnit.YEAR -> {
                    val anchorCal = baseCalWithTime(anchor, n)
                    val anchorMonth = anchorCal.get(Calendar.MONTH)
                    val anchorDom = anchorCal.get(Calendar.DAY_OF_MONTH)
                    val startYear = anchorCal.get(Calendar.YEAR)
                    var yearOffset = 1
                    var result: Long? = null
                    var iterations = 0
                    while (iterations < 100) {
                        val cand = Calendar.getInstance().apply {
                            clear()
                            set(Calendar.YEAR, startYear + (yearOffset * n.interval))
                            set(Calendar.MONTH, anchorMonth)
                            set(Calendar.DAY_OF_MONTH, 1)
                            val maxDom = getActualMaximum(Calendar.DAY_OF_MONTH)
                            set(Calendar.DAY_OF_MONTH, anchorDom.coerceAtMost(maxDom))
                            applyTimeOfDay(this, anchorCal, n)
                        }
                        if (cand.timeInMillis > targetTime) {
                            result = cand.timeInMillis
                            break
                        }
                        yearOffset++
                        iterations++
                    }
                    result
                }
            }

            return candidate?.let { withinEnd(it, n) }
        }

        private fun withinEnd(candidateMillis: Long, rule: RecurrenceRule): Long? {
            if (rule.endType == RepeatEndType.ON_DATE && rule.endDateMillis != null) {
                val endInclusive = if (rule.unit == RepeatUnit.MINUTE || rule.unit == RepeatUnit.HOUR) {
                    rule.endDateMillis
                } else {
                    // For date-based rules, allow any occurrence on the selected end date (up to 23:59:59.999)
                    Calendar.getInstance().apply {
                        timeInMillis = rule.endDateMillis
                        set(Calendar.HOUR_OF_DAY, 23)
                        set(Calendar.MINUTE, 59)
                        set(Calendar.SECOND, 59)
                        set(Calendar.MILLISECOND, 999)
                    }.timeInMillis
                }
                if (candidateMillis > endInclusive) return null
            }
            if (rule.endType == RepeatEndType.AFTER_OCCURRENCES && rule.maxOccurrences != null) {
                if (rule.completedOccurrences >= rule.maxOccurrences) return null
            }
            return candidateMillis
        }

        private fun findNextWeeklyOccurrence(
            fromMillis: Long,
            anchorStartMillis: Long,
            rule: RecurrenceRule,
            inclusive: Boolean
        ): Long? {
            val selectedDays = rule.daysOfWeek.ifEmpty {
                val cal = Calendar.getInstance().apply { timeInMillis = anchorStartMillis }
                setOf(cal.get(Calendar.DAY_OF_WEEK))
            }
            val anchorCal = baseCalWithTime(anchorStartMillis, rule)
            // Normalize anchor week start to Sunday 00:00
            val anchorWeekStart = (anchorCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                val diff = get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
                add(Calendar.DAY_OF_YEAR, -diff)
            }

            val cand = Calendar.getInstance().apply {
                timeInMillis = fromMillis
                applyTimeOfDay(this, anchorCal, rule)
            }
            if (inclusive && cand.timeInMillis < fromMillis) {
                cand.add(Calendar.DAY_OF_YEAR, 1)
                applyTimeOfDay(cand, anchorCal, rule)
            } else if (!inclusive && cand.timeInMillis <= fromMillis) {
                cand.add(Calendar.DAY_OF_YEAR, 1)
                applyTimeOfDay(cand, anchorCal, rule)
            }

            // Scan forward day-by-day up to 4 years (handles any interval up to ~200 weeks)
            for (i in 0 until 1500) {
                val dow = cand.get(Calendar.DAY_OF_WEEK)
                if (dow in selectedDays) {
                    val candWeekStart = (cand.clone() as Calendar).apply {
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                        val diff = get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
                        add(Calendar.DAY_OF_YEAR, -diff)
                    }
                    val daysBetween = Math.round(
                        (candWeekStart.timeInMillis - anchorWeekStart.timeInMillis).toDouble() / 86_400_000.0
                    )
                    val weeksBetween = daysBetween / 7L
                    if (weeksBetween >= 0 && (weeksBetween % rule.interval.toLong()) == 0L) {
                        if ((inclusive && cand.timeInMillis >= fromMillis) || (!inclusive && cand.timeInMillis > fromMillis)) {
                            return cand.timeInMillis
                        }
                    }
                }
                cand.add(Calendar.DAY_OF_YEAR, 1)
                applyTimeOfDay(cand, anchorCal, rule)
            }
            return null
        }

        private fun baseCalWithTime(millis: Long, rule: RecurrenceRule): Calendar {
            return Calendar.getInstance().apply {
                timeInMillis = millis
                if (rule.hourOfDay != null) set(Calendar.HOUR_OF_DAY, rule.hourOfDay)
                if (rule.minuteOfHour != null) set(Calendar.MINUTE, rule.minuteOfHour)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
        }

        private fun applyTimeOfDay(target: Calendar, anchor: Calendar, rule: RecurrenceRule) {
            target.set(Calendar.HOUR_OF_DAY, rule.hourOfDay ?: anchor.get(Calendar.HOUR_OF_DAY))
            target.set(Calendar.MINUTE, rule.minuteOfHour ?: anchor.get(Calendar.MINUTE))
            target.set(Calendar.SECOND, 0)
            target.set(Calendar.MILLISECOND, 0)
        }

        private fun isLastWeekdayOfMonth(cal: Calendar): Boolean {
            val probe = cal.clone() as Calendar
            probe.add(Calendar.DAY_OF_MONTH, 7)
            return probe.get(Calendar.MONTH) != cal.get(Calendar.MONTH)
        }

        private fun setToNthWeekdayOfMonth(
            cal: Calendar,
            dayOfWeek: Int,
            ordinal: Int,
            useLast: Boolean
        ) {
            if (useLast) {
                val maxDom = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                cal.set(Calendar.DAY_OF_MONTH, maxDom)
                while (cal.get(Calendar.DAY_OF_WEEK) != dayOfWeek) {
                    cal.add(Calendar.DAY_OF_MONTH, -1)
                }
            } else {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                while (cal.get(Calendar.DAY_OF_WEEK) != dayOfWeek) {
                    cal.add(Calendar.DAY_OF_MONTH, 1)
                }
                cal.add(Calendar.WEEK_OF_MONTH, (ordinal - 1).coerceAtLeast(0))
                val maxDom = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                if (cal.get(Calendar.DAY_OF_MONTH) > maxDom) {
                    // Fallback to last matching weekday in month
                    cal.set(Calendar.DAY_OF_MONTH, maxDom)
                    while (cal.get(Calendar.DAY_OF_WEEK) != dayOfWeek) {
                        cal.add(Calendar.DAY_OF_MONTH, -1)
                    }
                }
            }
        }

        /**
         * Returns updated Note fields after a scheduled alarm has fired.
         * Increments completedOccurrences and computes the next exact trigger (or deactivates
         * if one-time or end condition reached).
         */
        fun advanceNoteAfterFire(note: Note, firedAtMillis: Long = System.currentTimeMillis()): Note {
            val rule = decode(
                rawFrequency = note.repeatFrequency,
                legacyIntervalMinutes = note.repeatIntervalMinutes,
                legacyUntilTime = note.repeatUntilTime,
                anchorTime = note.scheduledTime ?: firedAtMillis
            ) ?: return note.copy(
                isScheduled = false,
                scheduledTime = null,
                timestamp = firedAtMillis
            )

            val updatedRule = rule.copy(completedOccurrences = rule.completedOccurrences + 1)
            val referenceTime = note.scheduledTime ?: firedAtMillis
            val nextTrigger = computeNextOccurrenceAfter(
                lastScheduledTime = referenceTime,
                rule = updatedRule,
                nowMillis = firedAtMillis
            )

            return if (nextTrigger != null) {
                note.copy(
                    isScheduled = true,
                    scheduledTime = nextTrigger,
                    repeatFrequency = updatedRule.encode(),
                    repeatIntervalMinutes = updatedRule.legacyIntervalMinutes(),
                    repeatUntilTime = updatedRule.legacyUntilTime(),
                    timestamp = firedAtMillis
                )
            } else {
                note.copy(
                    isScheduled = false,
                    scheduledTime = null,
                    repeatFrequency = updatedRule.encode(),
                    repeatIntervalMinutes = updatedRule.legacyIntervalMinutes(),
                    repeatUntilTime = updatedRule.legacyUntilTime(),
                    timestamp = firedAtMillis
                )
            }
        }

        // -------------------- Display Formatting (Google Tasks style) --------------------

        /** Format matching Google Tasks: "Sun, 20 Dec, 2:55 pm" (adds year if different from current year). */
        fun formatStampDateTime(timestamp: Long): String {
            val nowCal = Calendar.getInstance()
            val targetCal = Calendar.getInstance().apply { timeInMillis = timestamp }
            val pattern = if (nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)) {
                "EEE, d MMM, h:mm a"
            } else {
                "EEE, d MMM yyyy, h:mm a"
            }
            return SimpleDateFormat(pattern, Locale.getDefault())
                .format(Date(timestamp))
                .replace("AM", "am")
                .replace("PM", "pm")
        }

        /** Format for Starts date box: "20 December" (adds year if different year). */
        fun formatStartsDate(timestamp: Long): String {
            val nowCal = Calendar.getInstance()
            val targetCal = Calendar.getInstance().apply { timeInMillis = timestamp }
            val pattern = if (nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)) {
                "d MMMM"
            } else {
                "d MMMM yyyy"
            }
            return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(timestamp))
        }

        /** Format for Ends On date box: "21 Mar 2027". */
        fun formatEndDate(timestamp: Long): String {
            return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(timestamp))
        }

        /** Format for Set time box: "2:55 pm". */
        fun formatTimeOfDay(hourOfDay: Int, minute: Int): String {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hourOfDay)
                set(Calendar.MINUTE, minute)
            }
            return SimpleDateFormat("h:mm a", Locale.getDefault())
                .format(cal.time)
                .replace("AM", "am")
                .replace("PM", "pm")
        }

        /** Short ordinal description for monthly mode selector, e.g. "3rd Sunday". */
        fun describeMonthlyNthWeekday(startMillis: Long): String {
            val cal = Calendar.getInstance().apply { timeInMillis = startMillis }
            val dom = cal.get(Calendar.DAY_OF_MONTH)
            val dowName = SimpleDateFormat("EEEE", Locale.getDefault()).format(cal.time)
            return if (isLastWeekdayOfMonth(cal)) {
                "last $dowName"
            } else {
                val ordinal = ((dom - 1) / 7) + 1
                val suffix = when (ordinal) {
                    1 -> "1st"
                    2 -> "2nd"
                    3 -> "3rd"
                    else -> "${ordinal}th"
                }
                "$suffix $dowName"
            }
        }

        /**
         * Google Tasks-style repeat summary stamp text, e.g.:
         *  - "Weekly on Sun, Sat, 2:55 pm"
         *  - "Every 2 weeks on Mon, Wed, 9:00 am"
         *  - "Daily, 9:00 am"
         *  - "Every 15 min"
         *  - "Monthly on day 20, 2:55 pm"
         *  - "Yearly on 20 Dec, 2:55 pm"
         */
        fun formatRepeatSummary(rule: RecurrenceRule, includeTime: Boolean = true, includeEnd: Boolean = false): String {
            val n = rule.normalized()
            val timeStr = if (includeTime && n.hourOfDay != null && n.minuteOfHour != null) {
                formatTimeOfDay(n.hourOfDay, n.minuteOfHour)
            } else null

            val base = when (n.unit) {
                RepeatUnit.MINUTE -> {
                    if (n.interval == 1) "Every minute" else "Every ${n.interval} min"
                }
                RepeatUnit.HOUR -> {
                    if (n.interval == 1) "Hourly" else "Every ${n.interval} hrs"
                }
                RepeatUnit.DAY -> {
                    if (n.interval == 1) "Daily" else "Every ${n.interval} days"
                }
                RepeatUnit.WEEK -> {
                    val daysSorted = n.daysOfWeek.sortedBy { weekdaySortOrder(it) }
                    val dayText = if (daysSorted.size == 7) {
                        "every day"
                    } else {
                        daysSorted.joinToString(", ") { dayShortName(it) }
                    }
                    val prefix = if (n.interval == 1) "Weekly" else "Every ${n.interval} weeks"
                    if (dayText.isNotEmpty() && daysSorted.size < 7) "$prefix on $dayText" else prefix
                }
                RepeatUnit.MONTH -> {
                    val prefix = if (n.interval == 1) "Monthly" else "Every ${n.interval} months"
                    val anchorMillis = n.startDateMillis
                    if (anchorMillis != null) {
                        if (n.monthlyMode == MonthlyMode.NTH_WEEKDAY) {
                            "$prefix on the ${describeMonthlyNthWeekday(anchorMillis)}"
                        } else {
                            val dom = Calendar.getInstance().apply { timeInMillis = anchorMillis }.get(Calendar.DAY_OF_MONTH)
                            "$prefix on day $dom"
                        }
                    } else prefix
                }
                RepeatUnit.YEAR -> {
                    val prefix = if (n.interval == 1) "Yearly" else "Every ${n.interval} years"
                    val anchorMillis = n.startDateMillis
                    if (anchorMillis != null) {
                        val dayMonth = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(anchorMillis))
                        "$prefix on $dayMonth"
                    } else prefix
                }
            }

            val withTime = if (timeStr != null && n.unit != RepeatUnit.MINUTE && n.unit != RepeatUnit.HOUR) {
                "$base, $timeStr"
            } else {
                base
            }

            if (!includeEnd) return withTime

            return when (n.endType) {
                RepeatEndType.ON_DATE -> {
                    val endStr = n.endDateMillis?.let { SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(it)) }
                    if (endStr != null) "$withTime • until $endStr" else withTime
                }
                RepeatEndType.AFTER_OCCURRENCES -> {
                    val remaining = ((n.maxOccurrences ?: 0) - n.completedOccurrences).coerceAtLeast(0)
                    "$withTime • ${n.maxOccurrences ?: remaining}x"
                }
                RepeatEndType.NEVER -> withTime
            }
        }
    }
}
