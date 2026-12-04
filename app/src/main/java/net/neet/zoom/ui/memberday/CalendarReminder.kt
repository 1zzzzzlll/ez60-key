package net.neet.zoom.ui.memberday

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.MemberDayItem
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.TimeZone

object CalendarReminder {
    fun eventTitle(item: MemberDayItem): String =
        item.period?.let { "会员日第 $it 期开抢" } ?: "${item.title}开抢"

    fun startMillis(item: MemberDayItem): Long? = parse(item.startTime)

    fun insert(context: Context, item: MemberDayItem): Outcome<Unit> {
        val start = startMillis(item) ?: return Outcome.Err("没有开抢时间")
        val calId = writableCalendarId(context) ?: return insertViaIntent(context, item, start)
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, eventTitle(item))
            put(CalendarContract.Events.DESCRIPTION, NOTE)
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, start + 60 * 60 * 1000)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.HAS_ALARM, 1)
        }
        val uri = runCatching {
            context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        }.getOrNull() ?: return insertViaIntent(context, item, start)
        val eventId = ContentUris.parseId(uri)
        runCatching {
            context.contentResolver.insert(
                CalendarContract.Reminders.CONTENT_URI,
                ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, eventId)
                    put(CalendarContract.Reminders.MINUTES, 10)
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                },
            )
        }
        return Outcome.Ok(Unit)
    }

    fun insertViaIntent(context: Context, item: MemberDayItem, startMs: Long? = null): Outcome<Unit> {
        val start = startMs ?: startMillis(item) ?: return Outcome.Err("没有开抢时间")
        val intent = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, eventTitle(item))
            .putExtra(CalendarContract.Events.DESCRIPTION, NOTE)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 60 * 60 * 1000)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            Outcome.Ok(Unit)
        }.getOrElse { Outcome.Err("打不开系统日历") }
    }

    private fun writableCalendarId(context: Context): Long? {
        val resolver = context.contentResolver
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val cur = resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            "${CalendarContract.Calendars.VISIBLE}=1",
            null,
            null,
        ) ?: return null
        cur.use {
            val idIdx = it.getColumnIndex(CalendarContract.Calendars._ID)
            val accIdx = it.getColumnIndex(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
            while (it.moveToNext()) {
                val access = if (accIdx >= 0) it.getInt(accIdx) else CalendarContract.Calendars.CAL_ACCESS_OWNER
                if (access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) {
                    return it.getLong(idIdx)
                }
            }
        }
        return null
    }

    internal fun parse(raw: String): Long? {
        val s = raw.trim()
        if (s.isBlank()) return null
        for (fmt in DATE_TIMES) {
            runCatching {
                val dt = LocalDateTime.parse(s, fmt)
                return dt.atZone(ZONE).toInstant().toEpochMilli()
            }
        }
        for (fmt in DATES) {
            runCatching {
                val d = LocalDate.parse(s, fmt)
                return d.atTime(10, 0).atZone(ZONE).toInstant().toEpochMilli()
            }
        }
        return null
    }

    private val ZONE: ZoneId = ZoneId.systemDefault()
    private val DATE_TIMES = listOf(
        DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
    )
    private val DATES = listOf(
        DateTimeFormatter.ofPattern("yyyy.MM.dd"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
    )
    private const val NOTE = "到点打开跃马星空开抢"
}
