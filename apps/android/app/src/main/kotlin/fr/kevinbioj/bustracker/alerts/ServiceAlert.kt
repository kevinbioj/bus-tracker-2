package fr.kevinbioj.bustracker.alerts

import fr.kevinbioj.bustracker.support.Lossy
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.interfaceLocale
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class ServiceAlert(
	val id: String,
	val effect: String? = null,
	val relevance: Int = 0,
	private val activePeriods: List<Period> = emptyList(),
	private val communicationPeriods: List<Period> = emptyList(),
	private val impactPeriods: List<Period> = emptyList(),
	val header: List<Translation>,
	val description: List<Translation> = emptyList(),
	val url: List<Translation> = emptyList(),
	private val image: List<Image> = emptyList(),
	val imageAlternativeText: List<Translation> = emptyList(),
) {
	@Serializable
	data class Period(
		@Serializable(with = ProducerDate::class) val start: Timestamp? = null,
		@Serializable(with = ProducerDate::class) val end: Timestamp? = null,
	) {
		fun contains(date: Instant) = (start == null || start.instant <= date) && (end == null || end.instant > date)
	}

	sealed interface Localizable {
		val language: String?
	}

	@Serializable
	data class Translation(val text: String, override val language: String? = null) : Localizable

	@Serializable
	data class Image(val url: String, override val language: String? = null) : Localizable

	fun period(now: Instant): Period? {
		val periods = listOf(impactPeriods, communicationPeriods, activePeriods).firstOrNull { it.isNotEmpty() }.orEmpty()
		return periods.firstOrNull { it.contains(now) } ?: periods.firstOrNull()
	}

	/** Android refuse le HTTP simple : comme un navigateur sur le site, on tente la même adresse en HTTPS. */
	val imageHref: String?
		get() = image.preferred?.url?.replace(insecureScheme, "https:")?.takeIf { it.startsWith("https://") }
}

@Serializable
data class ServiceAlerts(val items: List<ServiceAlert>)

/** Réunit les alertes de plusieurs lignes, que le serveur ne trie que ligne par ligne. */
fun mergeAlerts(lists: List<List<ServiceAlert>>): List<ServiceAlert> =
	// Triées d'abord : une alerte commune à plusieurs lignes garde sa meilleure place.
	lists.flatten().sortedByDescending { it.relevance }.distinctBy { it.id }

/** Le contrat laisse passer les dates sans fuseau d'un producteur, dont on ne sait pas de quel instant elles parlent. */
private object ProducerDate : Lossy<Timestamp>(Timestamp.serializer())

private val insecureScheme = Regex("^http:", RegexOption.IGNORE_CASE)

private val <T : ServiceAlert.Localizable> List<T>.preferred: T?
	get() {
		val language = interfaceLocale.language
		return firstOrNull { it.language?.lowercase()?.split('-', '_')?.first() == language } ?: firstOrNull { it.language == null } ?: firstOrNull()
	}

val List<ServiceAlert.Translation>.localized: String? get() = preferred?.text
