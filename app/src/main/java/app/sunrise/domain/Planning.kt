package app.sunrise.domain

import java.time.*

data class Alarm(
    val id: Long,
    val name: String,
    val time: LocalTime,
    val days: Set<DayOfWeek> = emptySet(),
    val date: LocalDate? = null,              // réveil exceptionnel
    val from: LocalDate? = null,
    val until: LocalDate? = null,
    val enabled: Boolean = true,
    val pausedUntil: LocalDate? = null,       // dernier jour suspendu inclus
    val skipHolidays: Boolean = false,
    val cancelled: Set<LocalDate> = emptySet(),
    val leadMinutes: Long = 30,               // début de la première piste avant le réveil
    val maxRingMinutes: Long = 5,
    val priority: Int = 0,
)

data class Occurrence(val alarm: Alarm, val begin: ZonedDateTime, val wake: ZonedDateTime) {
    val end: ZonedDateTime get() = wake.plusMinutes(alarm.maxRingMinutes)
}

fun easter(y: Int): LocalDate {
    val a = y % 19; val b = y / 100; val c = y % 100
    val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
    val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
    val n = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114
    return LocalDate.of(y, n / 31, n % 31 + 1)
}

/** Jours fériés de France métropolitaine (hors Alsace-Moselle). */
fun isHoliday(d: LocalDate): Boolean {
    val fixed = listOf(1 to 1, 5 to 1, 5 to 8, 7 to 14, 8 to 15, 11 to 1, 11 to 11, 12 to 25)
    val e = easter(d.year)
    return (d.monthValue to d.dayOfMonth) in fixed || d in listOf(e.plusDays(1), e.plusDays(39), e.plusDays(50))
}

fun Alarm.ringsOn(d: LocalDate, vacations: List<ClosedRange<LocalDate>>): Boolean =
    enabled &&
        (if (date != null) d == date else d.dayOfWeek in days) &&
        (from == null || d >= from) && (until == null || d <= until) &&
        (pausedUntil == null || d > pausedUntil) &&
        d !in cancelled &&
        // Une date précise est un choix explicite : vacances et fériés ne la suppriment pas.
        (date != null || (vacations.none { d in it } && !(skipHolidays && isHoliday(d))))

/** Occurrences dont le début est strictement après [now]. */
fun Alarm.occurrences(now: ZonedDateTime, vacations: List<ClosedRange<LocalDate>> = emptyList()): Sequence<Occurrence> =
    generateSequence(now.toLocalDate()) { it.plusDays(1) }
        .take(800)
        .filter { ringsOn(it, vacations) }
        .map {
            val wake = ZonedDateTime.of(it, time, now.zone)
            Occurrence(this, wake.minusMinutes(leadMinutes), wake)
        }
        .filter { it.begin.isAfter(now) }

/** Paires qui se chevauchent sur les prochains jours ; la première est celle à jouer. */
fun conflicts(alarms: List<Alarm>, now: ZonedDateTime, days: Long = 30,
              vacations: List<ClosedRange<LocalDate>> = emptyList()): List<Pair<Occurrence, Occurrence>> {
    val limit = now.plusDays(days)
    val all = alarms.flatMap { a -> a.occurrences(now, vacations).takeWhile { it.begin.isBefore(limit) }.toList() }
        .sortedBy { it.begin.toInstant() }
    return all.flatMapIndexed { i, x ->
        all.drop(i + 1).takeWhile { it.begin.isBefore(x.end) }.map { y ->
            if (y.alarm.priority > x.alarm.priority) y to x else x to y
        }
    }
}

sealed interface Ask {
    data class DayBefore(val at: LocalTime) : Ask
    data class SameDay(val at: LocalTime) : Ask
    data class HoursBefore(val hours: Long) : Ask
}

/** Heure de la question, ou null si elle tomberait après le début du réveil. */
fun askTime(o: Occurrence, ask: Ask): ZonedDateTime? {
    val day = o.wake.toLocalDate()
    val t = when (ask) {
        is Ask.DayBefore -> ZonedDateTime.of(day.minusDays(1), ask.at, o.wake.zone)
        is Ask.SameDay -> ZonedDateTime.of(day, ask.at, o.wake.zone)
        is Ask.HoursBefore -> o.wake.minusHours(ask.hours)
    }
    return t.takeIf { it.isBefore(o.begin) }
}

enum class Status { PENDING, CONFIRMED, CANCELLED, EXPIRED }

fun status(answer: Boolean?, now: ZonedDateTime, deadline: ZonedDateTime) = when {
    answer == true -> Status.CONFIRMED
    answer == false -> Status.CANCELLED
    now.isBefore(deadline) -> Status.PENDING
    else -> Status.EXPIRED
}

/** Sans réponse, le réveil est maintenu : seul un « non » explicite l'annule. */
fun shouldRing(s: Status) = s != Status.CANCELLED
