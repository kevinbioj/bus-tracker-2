package fr.kevinbioj.bustracker.support

import fr.kevinbioj.bustracker.R
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

enum class TimeFormat {
	AUTO,
	RELATIVE,
	ABSOLUTE,
	;

	fun isAbsolute(date: Instant, now: Instant): Boolean = when (this) {
		AUTO -> Duration.between(now, date).abs() >= Duration.ofHours(1)
		RELATIVE -> false
		ABSOLUTE -> true
	}
}

/** Date de l'API. [localTime] est l'heure de l'arrêt, telle qu'écrite : la convertir donnerait celle du visiteur. */
@Serializable(with = Timestamp.Serializer::class)
data class Timestamp(val instant: Instant, val localTime: String) {
	/** L'heure écrite avance d'autant ; ses secondes, qu'elle ne dit pas, sont celles de l'instant. */
	operator fun plus(duration: Duration): Timestamp {
		val moved = LocalTime.parse(localTime).withSecond((instant.epochSecond % 60).toInt()).plus(duration)
		return Timestamp(instant + duration, moved.toString().take(5))
	}

	fun label(format: TimeFormat, now: Instant, imminent: String = LESS_THAN_A_MINUTE): String {
		if (format.isAbsolute(instant, now)) return localTime
		return durationLabel(minutesBetween(now, instant), imminent)
	}

	object Serializer : KSerializer<Timestamp> {
		override val descriptor = PrimitiveSerialDescriptor("Timestamp", PrimitiveKind.STRING)
		override fun deserialize(decoder: Decoder): Timestamp = parse(decoder.decodeString())
		override fun serialize(encoder: Encoder, value: Timestamp) = throw UnsupportedOperationException()
	}

	companion object {
		/** L'API renvoie tantôt de l'ISO 8601, tantôt un `Temporal.ZonedDateTime` (`…+01:00[Europe/Paris]`). */
		fun parse(value: String): Timestamp =
			Timestamp(OffsetDateTime.parse(value.substringBefore('[')).toInstant(), value.substringAfter('T').take(5))
	}
}

const val MINUTES_UNIT = " min"
private const val LESS_THAN_A_MINUTE = "< 1$MINUTES_UNIT"

fun durationLabel(minutes: Long, imminent: String = LESS_THAN_A_MINUTE): String = when {
	minutes < 1 -> imminent
	minutes < 60 -> "$minutes$MINUTES_UNIT"
	else -> "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')}"
}

fun Timestamp?.time(zone: ZoneId): String = this?.instant?.time(zone) ?: "--:--"

fun Instant.time(zone: ZoneId = ZoneId.systemDefault()): String = format("HH:mm", zone)

fun minutesBetween(start: Instant, end: Instant): Long = Duration.between(start, end).seconds / 60

fun Instant.format(pattern: String, zone: ZoneId = ZoneId.systemDefault()): String = formatter(pattern).format(atZone(zone))

fun Instant.day(zone: ZoneId = ZoneId.systemDefault()): String = format(string(R.string.day_pattern), zone)

// Jours (`2026-12-23`) et mois (`2026-12`), que l'API échange comme des identifiants.

fun monthLabel(month: String): String = formatter("MMMM yyyy").format(YearMonth.parse(month)).capitalizedFirst()

fun weekday(day: String): String = formatter("EEE").format(LocalDate.parse(day))

fun dayNumber(day: String): String = formatter("d").format(LocalDate.parse(day))

private val formatters = ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

private fun formatter(pattern: String): DateTimeFormatter {
	val locale = interfaceLocale
	return formatters.getOrPut(pattern to locale) { DateTimeFormatter.ofPattern(pattern, locale) }
}
