package fr.kevinbioj.bustracker.catalog

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.tappable
import kotlinx.serialization.Serializable

@Serializable
data class DataSource(val license: License? = null) {
	@Serializable
	data class License(val name: String)
}

/** Réseaux dont les données sont publiées sous les mêmes licences ; [licenses] nulles si aucune n'est connue. */
data class Attribution(val networks: List<String>, val licenses: String?) {
	val text: String
		get() {
			val names = networks.joinToString(", ")
			return if (licenses == null) string(R.string.data_sources, names) else string(R.string.data_licenses, names, licenses)
		}
}

/**
 * Une course ne dit pas de quelle source elle vient : toutes les licences du réseau sont citées, et rien n'est supposé de
 * celles qui manquent.
 */
private val List<DataSource>.licenses: String?
	get() {
		val names = mapNotNull { it.license?.name }.distinct().sorted().ifEmpty { return null }
		val all = names.joinToString(", ")
		return if (any { it.license == null }) string(R.string.and_other_sources, all) else all
	}

/** Un réseau sans source connue n'y figure pas : la page des attributions ne le connaît pas non plus. */
fun attributionsOf(sourcesByNetwork: List<Pair<String, List<DataSource>>>): List<Attribution> =
	sourcesByNetwork.filter { (_, sources) -> sources.isNotEmpty() }
		.groupBy({ (_, sources) -> sources.licenses }, { (network, _) -> network })
		.map { (licenses, networks) -> Attribution(networks, licenses) }

/** Charge les sources de ces réseaux ; vide en les attendant. */
@Composable
fun rememberAttributions(networkIds: List<Int>): List<Attribution> {
	val catalog = LocalModel.current.catalog
	ActiveEffect(networkIds) { networkIds.forEach { catalog.loadDataSources(it) } }
	return attributionsOf(networkIds.mapNotNull { id -> catalog.network(id)?.let { it.name to catalog.dataSources(id) } })
}

/** Mention des licences, au bout d'une liste. */
fun LazyListScope.attributions(attributions: List<Attribution>) = items(attributions, { it.text }) { attribution ->
	val context = LocalContext.current
	Box(
		// Détachée de la liste, et au plus près du bas, où s'ajoute déjà la marge de l'écran.
		Modifier.padding(top = 28.dp).fillMaxWidth()
			.tappable(string(R.string.open_the_source_attributions_on_the_website)) { context.browse(attribution.page) }
			.padding(horizontal = 16.dp, vertical = 4.dp),
		Alignment.Center,
	) {
		Text(
			attribution.text, color = scheme.onSurfaceVariant, style = Type.bodySmall, textAlign = TextAlign.Center,
			textDecoration = TextDecoration.Underline,
		)
	}
}

/** La page ne sait chercher qu'un réseau à la fois. */
private val Attribution.page: String
	get() = API.page("attributions") + networks.singleOrNull()?.let { "?q=${Uri.encode(it)}" }.orEmpty()
