package fr.kevinbioj.bustracker.widget

import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val WINDOW_SHARE = 0.75

private val MAXIMUM_TICK_LEAD: Duration = Duration.ofSeconds(30)

fun nextMinute(date: Instant): Instant = date.truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.MINUTES)

fun tickTrigger(now: Instant, target: Instant): Instant =
	now.plusMillis((Duration.between(now, target).toMillis() / (1 + WINDOW_SHARE)).toLong())

fun roundedTick(now: Instant): Instant = nextMinute(now).takeIf { Duration.between(now, it) <= MAXIMUM_TICK_LEAD } ?: now
