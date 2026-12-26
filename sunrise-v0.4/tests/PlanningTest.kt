import app.sunrise.domain.*
import java.time.*

var failed = 0
var total = 0
fun test(name: String, ok: Boolean) { total++; if (!ok) { failed++; println("ÉCHEC : $name") } }

fun main() {
    val paris = ZoneId.of("Europe/Paris")
    fun at(s: String) = LocalDateTime.parse(s).atZone(paris)
    fun day(s: String) = LocalDate.parse(s)
    val week = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
    val work = Alarm(1, "Travail", LocalTime.of(6, 45), week)
    val now = at("2026-12-25T18:00")
    fun next(a: Alarm, n: ZonedDateTime = now, v: List<ClosedRange<LocalDate>> = emptyList()) =
        a.occurrences(n, v).firstOrNull()?.wake

    test("saute le week-end", next(work) == at("2026-12-28T06:45"))
    test("début 30 min avant", work.occurrences(now).first().begin == at("2026-12-28T06:15"))
    test("début déjà passé", next(work, at("2026-12-28T06:20")) == at("2026-12-29T06:45"))
    test("férié", next(work.copy(skipHolidays = true), at("2026-12-31T12:00")) == at("2027-01-04T06:45"))
    test("Pâques 2027", easter(2027) == day("2027-03-28"))
    test("Ascension 2027", isHoliday(day("2027-05-06")))
    test("vacances", next(work, v = listOf(day("2026-12-26")..day("2027-01-03"))) == at("2027-01-04T06:45"))
    test("annulation d'un jour", next(work.copy(cancelled = setOf(day("2026-12-28")))) == at("2026-12-29T06:45"))
    test("suspension", next(work.copy(pausedUntil = day("2026-12-29"))) == at("2026-12-30T06:45"))
    test("période terminée", next(work.copy(until = day("2026-12-26"))) == null)
    test("désactivé", next(work.copy(enabled = false)) == null)
    val once = Alarm(2, "Train", LocalTime.of(0, 10), date = day("2027-01-01"), skipHolidays = true)
    test("date précise un férié", next(once) == at("2027-01-01T00:10"))
    test("début la veille", once.occurrences(now).first().begin == at("2026-12-31T23:40"))
    val night = Alarm(3, "Nuit", LocalTime.of(2, 30), date = day("2027-03-28"))
    test("heure d'été", next(night)?.toLocalTime() == LocalTime.of(3, 30))

    val other = Alarm(4, "Sport", LocalTime.of(7, 0), week, priority = 1)
    val c = conflicts(listOf(work, other), now, days = 4)
    test("conflit détecté", c.size == 2)
    test("priorité", c.firstOrNull()?.first?.alarm?.id == 4L)
    test("pas de faux conflit", conflicts(listOf(work, other.copy(time = LocalTime.of(9, 0))), now).isEmpty())

    val o = work.occurrences(now).first()
    test("question la veille", askTime(o, Ask.DayBefore(LocalTime.of(20, 0))) == at("2026-12-27T20:00"))
    test("question 10 h avant", askTime(o, Ask.HoursBefore(10)) == at("2026-12-27T20:45"))
    test("question trop tard", askTime(o, Ask.SameDay(LocalTime.of(6, 30))) == null)
    val expired = status(null, at("2026-12-28T00:00"), at("2026-12-27T22:00"))
    test("sans réponse : expiré et maintenu", expired == Status.EXPIRED && shouldRing(expired))
    test("refus", !shouldRing(status(false, now, now)))

    println("${total - failed}/$total tests réussis")
}
