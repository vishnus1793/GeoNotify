package com.geonotify.attendance

import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

object Rule {
    const val ADDRESS = "Nithil Innovations, 96, Cholan Street, Chennimalai, Tamil Nadu 638051"
    const val GROUP = "Nithil Innovations Attendance"
    const val RADIUS = 100.0
    const val MAX_ACCURACY = 35.0
    const val MIN_CONFIRM_MS = 5_000L
    const val MAX_CONFIRM_MS = 45_000L
    val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
    val START: LocalTime = LocalTime.of(8, 30)
    val END: LocalTime = LocalTime.of(9, 30)
    private val format = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH)
    fun eligible(t: ZonedDateTime, start: LocalTime = START, end: LocalTime = END, days: Set<Int> = (1..6).toSet()): Boolean {
        val local = t.withZoneSameInstant(ZONE)
        return local.dayOfWeek.value in days && !local.toLocalTime().isBefore(start) && local.toLocalTime().isBefore(end)
    }
    fun now(): ZonedDateTime = ZonedDateTime.now(ZONE)
    fun message(t: ZonedDateTime, template: String = "In Time : {time}"): String = template.replace("{time}", t.withZoneSameInstant(ZONE).format(format))
    fun inside(distance: Double, accuracy: Double, radius: Double = RADIUS): Boolean = distance.isFinite() && accuracy.isFinite() && distance >= 0 && accuracy > 0 && accuracy <= MAX_ACCURACY && distance + accuracy <= radius
}

/** Requires two independent, recent, accurate fixes; resets on an invalid fix or date change. */
class PresenceGate {
    private var firstElapsed: Long? = null
    private var firstDate: LocalDate? = null
    fun reset() { firstElapsed = null; firstDate = null }
    fun accept(t: ZonedDateTime, elapsedMs: Long, distance: Double, accuracy: Double, mock: Boolean, eligible: Boolean = Rule.eligible(t), radius: Double = Rule.RADIUS): Boolean {
        if (mock || !eligible || !Rule.inside(distance, accuracy, radius)) { reset(); return false }
        val day = t.withZoneSameInstant(Rule.ZONE).toLocalDate()
        val first = firstElapsed
        if (first == null || firstDate != day || elapsedMs < first || elapsedMs - first > Rule.MAX_CONFIRM_MS) {
            firstElapsed = elapsedMs; firstDate = day; return false
        }
        if (elapsedMs - first < Rule.MIN_CONFIRM_MS) return false
        reset(); return true
    }
}

/** Display-only classification; never authorizes attendance. */
object PresenceDisplay {
    enum class State { INSIDE, OUTSIDE, UNCERTAIN, WEAK }
    fun classify(distance: Double, accuracy: Double, radius: Double): State {
        if (!distance.isFinite() || distance < 0 || !accuracy.isFinite() || accuracy <= 0 || accuracy > Rule.MAX_ACCURACY || !radius.isFinite() || radius <= 0) return State.WEAK
        return when {
            distance + accuracy <= radius -> State.INSIDE
            distance - accuracy > radius -> State.OUTSIDE
            else -> State.UNCERTAIN
        }
    }
}
