package fr.kevinbioj.bustracker.data

import android.content.Context
import com.posthog.PersonProfiles
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import fr.kevinbioj.bustracker.BuildConfig

/** Mesure d'usage. Sans clé (compilation Debug, dépôt fraîchement cloné), rien n'est envoyé. */
object Analytics {
	/** Distingue les apps du site, qui partage le même projet PostHog et ne renseigne pas cette propriété. */
	private val platform = "app_platform" to "android"

	/** Le lancement est ensuite relevé par le SDK (`Application Opened`). */
	fun start(context: Context) {
		if (BuildConfig.POSTHOG_KEY.isEmpty()) return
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
