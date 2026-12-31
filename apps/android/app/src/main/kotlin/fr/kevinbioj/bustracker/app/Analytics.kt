package fr.kevinbioj.bustracker.app

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import com.posthog.PersonProfiles
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import fr.kevinbioj.bustracker.BuildConfig
import fr.kevinbioj.bustracker.filter.MapFilter
import kotlinx.coroutines.flow.first

/** Mesure d'usage. Sans clé (compilation Debug, dépôt fraîchement cloné), rien n'est envoyé. */
object Analytics {
	/** Distingue les apps du site, qui partage le même projet PostHog et ne renseigne pas cette propriété. */
	private val platform = "app_platform" to "android"

	private var isStarted = false

	/** Le lancement est ensuite relevé par le SDK (`Application Opened`). */
	fun start(context: Context) {
		if (BuildConfig.POSTHOG_KEY.isEmpty() || isStarted) return
		isStarted = true
		val config = PostHogAndroidConfig(
			projectToken = BuildConfig.POSTHOG_KEY,
			host = "https://eu.i.posthog.com",
			// L'adresse d'un lien peut contenir une position.
			captureDeepLinks = false,
			// Une seule activité : son nom ne dit rien de l'écran affiché.
			captureScreenViews = false,
			capturePushNotificationSubscriptions = false,
			capturePushNotificationOpened = false,
		).apply {
			// Personne n'a de compte dans l'app : sans ce réglage, ses utilisateurs n'auraient pas de profil où lire la plateforme.
			personProfiles = PersonProfiles.ALWAYS
			surveys = false
			preloadFeatureFlags = false
			// Et non `register`, qui n'agit qu'après `setup` et manquerait l'événement d'installation.
			addBeforeSend { event -> event.apply { properties?.plusAssign(platform) } }
		}
		PostHogAndroid.setup(context, config)
		PostHog.setPersonProperties(userPropertiesToSet = mapOf(platform))
	}

	/** Une propriété nulle est inconnue : elle n'est pas envoyée. */
	fun capture(event: String, vararg properties: Pair<String, Any?>) {
		val known = buildMap { for ((name, value) in properties) if (value != null) put(name, value) }
		PostHog.capture(event, properties = known)
	}
}

suspend fun AppModel.trackFilter(filter: MapFilter) {
	// Les numéros des lignes arrivent avec leur réseau.
	catalog.loadNetwork(filter.networkId)
	Analytics.capture(
		"map_filtered",
		"filter_type" to if (filter.isByLine) "line" else "network",
		"network_id" to filter.networkId,
		"network_name" to catalog.network(filter.networkId)?.name,
		"line_ids" to filter.lineIds.takeIf { filter.isByLine },
		"line_numbers" to filter.lineIds.mapNotNull { catalog.line(it)?.number }.takeIf { filter.isByLine },
	)
}

/** Le nom de l'arrêt arrive avec son tableau, sauf si l'utilisateur est reparti avant. */
suspend fun AppModel.trackStop(ref: String) {
	val (board) = snapshotFlow { live.describedBy(ref) to (navigator.activeStopRef == ref) }
		.first { (board, isOpen) -> board != null || !isOpen }
	Analytics.capture(
		"stop_departures_opened",
		"stop_ref" to ref,
		"stop_name" to board?.name,
		"platform_code" to board?.stopPoint?.platformCode,
		"network_ids" to board?.stop?.networkIds,
	)
}

fun AppModel.trackFollow(journeyId: String) {
	val journey = live.journeys[journeyId]?.details?.value
	Analytics.capture(
		"vehicle_followed",
		"journey_id" to journeyId,
		"vehicle_id" to journey?.vehicle?.id,
		"vehicle_number" to journey?.vehicle?.number,
		"network_id" to journey?.networkId,
		"network_name" to catalog.network(journey?.networkId)?.name,
		"line_id" to journey?.lineId,
		"line_number" to catalog.line(journey?.lineId)?.number,
	)
}
