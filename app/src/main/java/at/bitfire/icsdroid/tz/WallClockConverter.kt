/*
 * Copyright © All Contributors. See LICENSE and AUTHORS in the root directory for details.
 */

package at.bitfire.icsdroid.tz

import at.bitfire.ical4android.Event
import net.fortuna.ical4j.model.DateTime
import net.fortuna.ical4j.model.Period
import net.fortuna.ical4j.model.component.VEvent
import net.fortuna.ical4j.model.property.DateProperty
import net.fortuna.ical4j.model.property.DtEnd
import net.fortuna.ical4j.model.property.DtStart
import org.threeten.bp.Instant
import org.threeten.bp.LocalDateTime
import org.threeten.bp.ZoneId
import org.threeten.bp.ZoneOffset
import java.util.LinkedList
import java.util.TimeZone

/**
 * Implements the "Convert To TZ" option.
 *
 * Every timed event of a subscription is normalized to the chosen target zone:
 *
 * 1. Its start/end are resolved to correct absolute instants using IANA rules for the source zone.
 *    Windows zone names used by Outlook/Exchange (e.g. `Pacific Standard Time`) are mapped to
 *    IANA via the Unicode CLDR `windowsZones.xml` table, so outdated embedded VTIMEZONE rules
 *    (e.g. DST for `British Columbia Standard Time`) are not used.
 * 2. The event is stored with those instants and the target zone as its time zone. Calendar apps
 *    then show it at the right time in whatever zone they display (the device zone, or an
 *    app-specific zone such as Google Calendar's "Use device time zone: off" setting), and event
 *    details show the target zone.
 *
 * Recurring series are expanded into single instances for a bounded window
 * ([PAST_DAYS] … [FUTURE_DAYS]) so that every occurrence keeps its source wall-clock time across
 * DST changes and is resolved with IANA rules. All-day events (DATE values) are left unchanged.
 */
class WallClockConverter(
    targetZoneId: String,
    private val windowsZones: Map<String, String> = emptyMap(),
    private val now: Instant = Instant.now()
) {

    companion object {
        const val PAST_DAYS = 90L
        const val FUTURE_DAYS = 400L
        const val MAX_INSTANCES = 1000
        const val UID_SEPARATOR = "#tz-"
        private val TZID_REGEX = Regex("""(TZID[=:])("[^"\r\n]*"|[^;:\r\n]+)""")
    }

    /** validates the selected zone (throws for unknown IDs) */
    val target: ZoneId = ZoneId.of(targetZoneId)

    /**
     * Replaces Windows time zone names (as used by Outlook/Exchange, e.g. `Pacific Standard Time`)
     * in TZID parameters/properties of a raw iCalendar by their IANA equivalents (CLDR mapping).
     * Must run *before* parsing, because ical4j's Outlook compatibility otherwise maps them to
     * zones with possibly different current rules (e.g. `Pacific Standard Time` → `America/Vancouver`).
     */
    fun normalizeTzids(ics: String): String {
        if (windowsZones.isEmpty()) return ics
        return TZID_REGEX.replace(ics) { m ->
            val name = m.groupValues[2]
            val iana = windowsZones[name.trim('"')] ?: return@replace m.value
            m.groupValues[1] + iana
        }
    }

    /** Resolves a TZID (IANA or Windows name) to an IANA zone, or null if unknown. */
    fun ianaZone(tzId: String?): ZoneId? {
        if (tzId == null) return null
        val id = windowsZones[tzId] ?: tzId
        return try { ZoneId.of(id) } catch (_: Exception) { null }
    }

    /**
     * Re-interprets an ical4j instant ([millis], calculated with the ical4j time zone [tz])
     * using IANA rules: takes the wall-clock time in the source zone and resolves it with the
     * matching IANA zone. Returns [millis] unchanged for UTC/unknown zones.
     */
    fun ianaInstant(millis: Long, tz: TimeZone?): Long {
        if (tz == null) return millis
        val zone = ianaZone(tz.id) ?: return millis
        val local = LocalDateTime.ofEpochSecond(
            Math.floorDiv(millis, 1000L), (Math.floorMod(millis, 1000L) * 1_000_000).toInt(),
            ZoneOffset.ofTotalSeconds(tz.getOffset(millis) / 1000)
        )
        return local.atZone(zone).toInstant().toEpochMilli()
    }

    /**
     * Returns the instant to store. Events are stored as true UTC instants, so every calendar app
     * renders them correctly in whatever zone *it* uses (device zone, or an app-specific zone such
     * as Google Calendar's "Use device time zone: off"). The target zone is used to validate the
     * selection; times are not shifted relative to the device zone, which would only be correct if
     * the viewing app used the device zone.
     */
    @Suppress("UNUSED_PARAMETER")
    fun shift(epochMillis: Long): Long = epochMillis

    private val targetIcalTz = at.bitfire.ical4android.util.DateUtils.ical4jTimeZone(target.id)

    /** DATE-TIME at the given instant, in the target zone (falls back to UTC) */
    private fun targetDateTime(millis: Long): DateTime =
        targetIcalTz?.let { tz -> DateTime(millis).apply { timeZone = tz } } ?: utcDateTime(millis)

    private fun utcDateTime(millis: Long) = DateTime(millis).apply { isUtc = true }

    private fun isDateTime(prop: DateProperty?) = prop?.date is DateTime

    private fun instantOf(prop: DateProperty): Long =
        // note: ical4j may report isUtc=true for a DATE-TIME with TZID, so the TZID takes precedence
        prop.timeZone?.let { ianaInstant(prop.date.time, it) } ?: prop.date.time

    /** Converts the given events. Returns a new list (recurring events may become many events). */
    fun convert(events: List<Event>): List<Event> {
        val result = mutableListOf<Event>()
        for (event in events) {
            val recurring = event.rRules.isNotEmpty() || event.rDates.isNotEmpty()
            when {
                !isDateTime(event.dtStart) -> result += event      // all-day: keep as is
                recurring -> result += expand(event)
                event.exceptions.isNotEmpty() -> {
                    // UID with only RECURRENCE-ID entries (no master): ical4android uses the first
                    // exception as a fake main event – emit every exception as its own event
                    val baseUid = event.uid ?: "event"
                    event.exceptions.forEach { ex ->
                        if (ex.status?.value == "CANCELLED") return@forEach
                        val key = ex.recurrenceId?.let { r -> wall(r.date.time, r.timeZone).format(wallFormat) }
                            ?: ex.dtStart?.value ?: return@forEach
                        convertException(ex, "$baseUid$UID_SEPARATOR$key")?.let { result += it }
                    }
                }
                else -> result += shiftSingle(event)
            }
        }
        return result
    }

    /** Returns (start, end) as IANA-correct absolute instants. */
    private fun times(event: Event): Pair<Long, Long> {
        val start = instantOf(event.dtStart!!)
        val end = event.dtEnd?.takeIf { isDateTime(it) }?.let { instantOf(it) }
            ?: event.duration?.duration?.let { dur ->
                java.time.Instant.ofEpochMilli(start).atZone(java.time.ZoneOffset.UTC).plus(dur).toInstant().toEpochMilli()
            }
            ?: start
        return start to maxOf(end, start)
    }

    private fun shiftSingle(event: Event): Event {
        val (start, end) = times(event)
        return event.copyWithTimes(event.uid, shift(start), shift(end))
    }

    private fun Event.copyWithTimes(newUid: String?, startMs: Long, endMs: Long): Event {
        val copy = this.copy(
            rRules = LinkedList(),
            exRules = LinkedList(),
            rDates = LinkedList(),
            exDates = LinkedList(),
            exceptions = LinkedList()
        )
        copy.uid = newUid
        copy.recurrenceId = null
        copy.duration = null
        copy.dtStart = DtStart(targetDateTime(startMs))
        copy.dtEnd = DtEnd(targetDateTime(maxOf(endMs, startMs)))
        return copy
    }

    /** Wall-clock time of an ical4j instant in its (embedded) time zone; UTC if no zone. */
    private fun wall(millis: Long, tz: TimeZone?): LocalDateTime =
        LocalDateTime.ofEpochSecond(
            Math.floorDiv(millis, 1000L), 0,
            ZoneOffset.ofTotalSeconds((tz?.getOffset(millis) ?: 0) / 1000)
        )

    private val wallFormat = org.threeten.bp.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /** Creates an ical4j DATE-TIME with the given wall-clock time in [tz]. */
    private fun ical4jDateTime(local: LocalDateTime, tz: net.fortuna.ical4j.model.TimeZone): DateTime =
        DateTime(local.format(wallFormat), tz)

    /**
     * Expands a recurring event (with its exceptions) into single, shifted instances.
     *
     * The recurrence is calculated on the *wall-clock* time of the source zone (as RFC 5545
     * requires, so DST transitions keep the local time), using an ical4j time zone that matches
     * the IANA zone. Each instance's wall-clock time is then resolved with IANA rules.
     */
    private fun expand(event: Event): List<Event> {
        val out = mutableListOf<Event>()
        val windowStart = now.toEpochMilli() - PAST_DAYS * 86_400_000L
        val windowEnd = now.toEpochMilli() + FUTURE_DAYS * 86_400_000L

        val dtStart = event.dtStart!!
        val srcTz: TimeZone? = dtStart.timeZone
        val srcZone: ZoneId = ianaZone(srcTz?.id) ?: ZoneOffset.UTC
        val icalTz = at.bitfire.ical4android.util.DateUtils.ical4jTimeZone(srcZone.id)
            ?: at.bitfire.ical4android.util.DateUtils.ical4jTimeZone("UTC")!!
        val (start, end) = times(event)
        val duration = end - start

        fun toWall(prop: DateProperty): LocalDateTime =
            if (prop.timeZone != null) wall(prop.date.time, prop.timeZone)
            else Instant.ofEpochMilli(prop.date.time).atZone(srcZone).toLocalDateTime()

        // exceptions (RECURRENCE-ID) indexed by their original wall-clock time in the source zone
        val exceptionsByWall = event.exceptions
            .filter { isDateTime(it.recurrenceId) }
            .associateBy { toWall(it.recurrenceId!!) }

        // VEvent with only the recurrence information, re-based on the IANA-matching ical4j zone
        val vEvent = VEvent().apply {
            properties += DtStart(ical4jDateTime(toWall(dtStart), icalTz))
            event.rRules.forEach { properties += it }
            event.exRules.forEach { properties += it }
            for (list in event.exDates + event.rDates) {
                val dates = list.dates ?: continue
                if (dates.type != net.fortuna.ical4j.model.parameter.Value.DATE_TIME) { properties += list; continue }
                val rebased = net.fortuna.ical4j.model.DateList(net.fortuna.ical4j.model.parameter.Value.DATE_TIME, icalTz)
                for (d in dates) {
                    val w = if (dates.isUtc || list.timeZone == null)
                        Instant.ofEpochMilli(d.time).atZone(srcZone).toLocalDateTime()
                    else wall(d.time, list.timeZone)
                    rebased.add(ical4jDateTime(w, icalTz))
                }
                properties += if (list is net.fortuna.ical4j.model.property.ExDate)
                    net.fortuna.ical4j.model.property.ExDate(rebased)
                else
                    net.fortuna.ical4j.model.property.RDate(rebased)
            }
        }
        val period = Period(utcDateTime(windowStart - 2 * 86_400_000L - maxOf(duration, 0)), utcDateTime(windowEnd + 2 * 86_400_000L))
        val periods = vEvent.calculateRecurrenceSet(period)

        val baseUid = event.uid ?: "event"
        val produced = HashSet<LocalDateTime>()
        for (p in periods) {
            if (produced.size >= MAX_INSTANCES) break
            val w = wall(p.start.time, icalTz)
            val uid = "$baseUid$UID_SEPARATOR${w.format(wallFormat)}"
            val ex = exceptionsByWall[w]
            if (ex != null) {
                produced += w
                if (ex.status?.value == "CANCELLED") continue
                out += convertException(ex, uid) ?: continue
            } else {
                val instStart = w.atZone(srcZone).toInstant().toEpochMilli()
                if (instStart + duration < windowStart || instStart > windowEnd) continue
                produced += w
                out += event.copyWithTimes(uid, shift(instStart), shift(instStart + duration))
            }
        }
        // exceptions whose original instance is outside the calculated set
        for ((w, ex) in exceptionsByWall) {
            if (w in produced || ex.status?.value == "CANCELLED" || !isDateTime(ex.dtStart)) continue
            val (exStart, _) = times(ex)
            if (exStart !in windowStart..windowEnd) continue
            out += convertException(ex, "$baseUid$UID_SEPARATOR${w.format(wallFormat)}") ?: continue
        }
        return out
    }

    private fun convertException(ex: Event, uid: String): Event? =
        if (isDateTime(ex.dtStart)) {
            val (s, e) = times(ex)
            ex.copyWithTimes(uid, shift(s), shift(e))
        } else if (ex.dtStart != null)
            ex.copy(exceptions = LinkedList()).also { it.uid = uid; it.recurrenceId = null }
        else
            null

}
