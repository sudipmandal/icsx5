/*
 * Copyright © All Contributors. See LICENSE and AUTHORS in the root directory for details.
 */

package at.bitfire.icsdroid.tz

import at.bitfire.ical4android.Event
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import org.threeten.bp.Instant
import org.threeten.bp.ZoneId
import org.threeten.bp.zone.TzdbZoneRulesProvider
import org.threeten.bp.zone.ZoneRulesInitializer
import org.threeten.bp.zone.ZoneRulesProvider
import java.io.File
import java.io.StringReader
import java.util.TimeZone

class WallClockConverterTest {

    companion object {
        private val windows = mapOf(
            "Pacific Standard Time" to "America/Los_Angeles",
            "Eastern Standard Time" to "America/New_York",
            "British Columbia Standard Time" to "America/Vancouver"
        )

        @BeforeClass @JvmStatic
        fun initTzdb() {
            val dat = File("build/generated/tzdb/assets/tzdb/TZDB.dat")
            ZoneRulesInitializer.setInitializer(object : ZoneRulesInitializer() {
                override fun initializeProviders() {
                    dat.inputStream().use { ZoneRulesProvider.registerProvider(TzdbZoneRulesProvider(it)) }
                }
            })
        }

        private val VTZ_BC = """
BEGIN:VTIMEZONE
TZID:British Columbia Standard Time
BEGIN:STANDARD
DTSTART:16010101T000000
TZOFFSETFROM:-0700
TZOFFSETTO:-0800
RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=1SU;BYMONTH=11
END:STANDARD
BEGIN:DAYLIGHT
DTSTART:16010101T020000
TZOFFSETFROM:-0800
TZOFFSETTO:-0700
RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=2SU;BYMONTH=3
END:DAYLIGHT
END:VTIMEZONE
BEGIN:VTIMEZONE
TZID:Eastern Standard Time
BEGIN:STANDARD
DTSTART:16010101T020000
TZOFFSETFROM:-0400
TZOFFSETTO:-0500
RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=1SU;BYMONTH=11
END:STANDARD
BEGIN:DAYLIGHT
DTSTART:16010101T020000
TZOFFSETFROM:-0500
TZOFFSETTO:-0400
RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=2SU;BYMONTH=3
END:DAYLIGHT
END:VTIMEZONE"""

        private fun parse(body: String) = Event.eventsFromReader(StringReader(
            WallClockConverter("UTC", windows).normalizeTzids(
                "BEGIN:VCALENDAR\nVERSION:2.0\nPRODID:test\n$VTZ_BC\n$body\nEND:VCALENDAR\n")))
    }

    private val denver = TimeZone.getTimeZone("America/Denver")

    /** wall-clock (HH:mm) of a stored instant as shown by a calendar app set to Vancouver (IANA: UTC-7) */
    private fun displayed(ms: Long): String {
        val c = java.util.Calendar.getInstance(TimeZone.getTimeZone("GMT-07:00")).apply { timeInMillis = ms }
        return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }

    @Test
    fun vancouverIsPermanentUtcMinus7() {
        val z = ZoneId.of("America/Vancouver")
        assertEquals(-7 * 3600, z.rules.getOffset(Instant.parse("2026-12-15T12:00:00Z")).totalSeconds)
    }

    @Test
    fun easternEventShownInVancouverWallClock() {
        // 2026-12-10 12:00 New York (EST, UTC-5) = 17:00Z = 10:00 Vancouver (UTC-7)
        val events = parse("BEGIN:VEVENT\nUID:a\nDTSTART;TZID=Eastern Standard Time:20261210T120000\nDTEND;TZID=Eastern Standard Time:20261210T130000\nSUMMARY:x\nEND:VEVENT")
        val conv = WallClockConverter("America/Vancouver", windows, Instant.parse("2026-12-07T00:00:00Z"))
        val out = conv.convert(events).single()
        assertEquals("10:00", displayed(out.dtStart!!.date.time))
        assertEquals("11:00", displayed(out.dtEnd!!.date.time))
    }

    @Test
    fun outdatedBcVtimezoneIsReplacedByIana() {
        // Embedded VTIMEZONE says PST (UTC-8) in December; IANA 2026f says UTC-7 → 09:00 stays 09:00 Vancouver
        val events = parse("BEGIN:VEVENT\nUID:b\nDTSTART;TZID=British Columbia Standard Time:20261210T090000\nDTEND;TZID=British Columbia Standard Time:20261210T093000\nSUMMARY:x\nEND:VEVENT")
        val conv = WallClockConverter("America/Vancouver", windows, Instant.parse("2026-12-07T00:00:00Z"))
        val out = conv.convert(events).single()
        assertEquals("09:00", displayed(out.dtStart!!.date.time))
        assertEquals("09:30", displayed(out.dtEnd!!.date.time))
    }

    @Test
    fun recurringSeriesKeepsSourceWallClockAcrossDst() {
        // daily 07:00 Los Angeles from September: after Nov 1 (PST) it is 15:00Z = 08:00 Vancouver
        val events = parse("BEGIN:VEVENT\nUID:f\nDTSTART;TZID=Pacific Standard Time:20260907T070000\nDTEND;TZID=Pacific Standard Time:20260907T090000\nRRULE:FREQ=DAILY;UNTIL=20270607T140000Z;INTERVAL=1\nSUMMARY:focus\nEND:VEVENT")
        val conv = WallClockConverter("America/Vancouver", windows, Instant.parse("2026-12-07T00:00:00Z"))
        val out = conv.convert(events).associateBy { java.text.SimpleDateFormat("yyyy-MM-dd").apply { timeZone = TimeZone.getTimeZone("GMT-07:00") }.format(java.util.Date(it.dtStart!!.date.time)) }
        assertEquals("07:00", displayed(out.getValue("2026-10-15").dtStart!!.date.time))
        assertEquals("08:00", displayed(out.getValue("2026-12-10").dtStart!!.date.time))
        assertEquals("07:00", displayed(out.getValue("2027-04-10").dtStart!!.date.time))
    }

    @Test
    fun sprintDemoPacificIsElevenFiveInVancouver() {
        // 2026-12-07 10:05 Los Angeles (PST, UTC-8) = 18:05Z = 11:05 Vancouver (permanent UTC-7)
        val events = parse("BEGIN:VEVENT\nUID:s\nDTSTART;TZID=Pacific Standard Time:20261207T100500\nDTEND;TZID=Pacific Standard Time:20261207T110000\nSUMMARY:demo\nEND:VEVENT")
        val out = WallClockConverter("America/Vancouver", windows, Instant.parse("2026-12-07T00:00:00Z")).convert(events).single()
        assertEquals(Instant.parse("2026-12-07T18:05:00Z").toEpochMilli(), out.dtStart!!.date.time)
        assertEquals("11:05", displayed(out.dtStart!!.date.time))
        assertEquals("America/Vancouver", out.dtStart!!.timeZone.id)
    }

    @Test
    fun orphanExceptionsAreAllKept() {
        val events = parse("BEGIN:VEVENT\nUID:o\nRECURRENCE-ID;TZID=Eastern Standard Time:20261210T160000\nDTSTART;TZID=Eastern Standard Time:20261210T150000\nDTEND;TZID=Eastern Standard Time:20261210T160000\nSUMMARY:o1\nEND:VEVENT\n" +
            "BEGIN:VEVENT\nUID:o\nRECURRENCE-ID;TZID=Eastern Standard Time:20261217T160000\nDTSTART;TZID=Eastern Standard Time:20261216T130000\nDTEND;TZID=Eastern Standard Time:20261216T140000\nSUMMARY:o2\nEND:VEVENT")
        val conv = WallClockConverter("America/Vancouver", windows, Instant.parse("2026-12-07T00:00:00Z"))
        val out = conv.convert(events).sortedBy { it.dtStart!!.date.time }
        assertEquals(listOf("13:00", "11:00"), out.map { displayed(it.dtStart!!.date.time) })
        assertEquals(2, out.map { it.uid }.toSet().size)
    }

    @Test
    fun recurringEventIsExpandedWithException() {
        val events = parse("""BEGIN:VEVENT
UID:r
DTSTART;TZID=Eastern Standard Time:20261207T120000
DTEND;TZID=Eastern Standard Time:20261207T123000
RRULE:FREQ=DAILY;COUNT=3
SUMMARY:daily
END:VEVENT
BEGIN:VEVENT
UID:r
RECURRENCE-ID;TZID=Eastern Standard Time:20261208T120000
DTSTART;TZID=Eastern Standard Time:20261208T150000
DTEND;TZID=Eastern Standard Time:20261208T153000
SUMMARY:moved
END:VEVENT""")
        val conv = WallClockConverter("America/Vancouver", windows, Instant.parse("2026-12-07T00:00:00Z"))
        val out = conv.convert(events).sortedBy { it.dtStart!!.date.time }
        assertEquals(3, out.size)
        assertEquals(listOf("10:00", "13:00", "10:00"), out.map { displayed(it.dtStart!!.date.time) })
        assertEquals("moved", out[1].summary)
        assertEquals(3, out.map { it.uid }.toSet().size)
    }
}
