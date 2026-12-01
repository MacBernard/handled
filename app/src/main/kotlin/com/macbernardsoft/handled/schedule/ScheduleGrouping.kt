package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.ScheduledEntryEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ScheduleSection(
    val title: String,
    val entries: List<ScheduledEntryEntity>,
)

object ScheduleGrouping {
    fun groupConfirmedEntries(
        entries: List<ScheduledEntryEntity>,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<ScheduleSection> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val confirmed = entries
            .filter { it.status == ScheduledEntryEntity.STATUS_CONFIRMED }
            .sortedBy { it.scheduledFor }

        val todayMorning = mutableListOf<ScheduledEntryEntity>()
        val todayAfternoon = mutableListOf<ScheduledEntryEntity>()
        val todayEvening = mutableListOf<ScheduledEntryEntity>()
        val upcoming = mutableListOf<ScheduledEntryEntity>()

        confirmed.forEach { entry ->
            val zdt = Instant.ofEpochMilli(entry.scheduledFor).atZone(zoneId)
            val date = zdt.toLocalDate()
            when {
                date == today -> {
                    when (zdt.hour) {
                        in 0..11 -> todayMorning += entry
                        in 12..16 -> todayAfternoon += entry
                        else -> todayEvening += entry
                    }
                }
                date.isAfter(today) -> upcoming += entry
                else -> {
                    // Keep recent overdue items from earlier days visible under Today Morning if not done
                    if (entry.scheduledFor >= nowMillis - (24L * 60L * 60L * 1000L)) {
                        todayMorning += entry
                    }
                }
            }
        }

        return buildList {
            if (todayMorning.isNotEmpty()) add(ScheduleSection("Today · Morning", todayMorning))
            if (todayAfternoon.isNotEmpty()) add(ScheduleSection("Today · Afternoon", todayAfternoon))
            if (todayEvening.isNotEmpty()) add(ScheduleSection("Today · Evening", todayEvening))
            if (upcoming.isNotEmpty()) add(ScheduleSection("Upcoming", upcoming))
        }
    }
}
