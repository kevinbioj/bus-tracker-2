package fr.kevinbioj.bustracker.filter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.fleet.NotesButton
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable

/** Le filtre actif, posé sur la barre d'onglets comme le lecteur d'une app de musique. */
@Composable
fun FilterAccessory() {
	val model = LocalModel.current
	val network = model.catalog.network(model.filter?.networkId)
	val lines = model.filteredLines
	LaunchedEffect(network?.id) { network?.let { model.catalog.loadNotes(it.id) } }
	Row(
		Modifier.fillMaxSize().padding(horizontal = 14.dp),
		Arrangement.spacedBy(10.dp),
		Alignment.CenterVertically,
	) {
		Row(
			Modifier.weight(1f).tappable {
				model.showOnMap(Route.LiveLines)
			},
			Arrangement.spacedBy(10.dp),
			Alignment.CenterVertically,
		) {
			if (lines.isEmpty()) NetworkLogo(network, Modifier.size(40.dp, 26.dp))
			else for (line in lines.take(3)) key(line.id) { LineBadge(line, 26.dp, 64.dp) }
			Column {
				Text(
					if (lines.size > 1) "${lines.size} lignes" else network?.name.orEmpty(),
					style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
				model.filterCount?.let { count ->
					Text(
						counted(count, "véhicule affiché", "véhicules affichés"),
						color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
					)
				}
			}
		}
		NotesButton(listOfNotNull(network?.id)) { open ->
			Box(Modifier.size(36.dp, 40.dp).tappable(onClick = open), Alignment.Center) {
				Symbol(Symbols.info, 24.dp, palette.accent, description = "Notes du réseau")
			}
		}
		Symbol(Symbols.clear, 24.dp, palette.secondary, Modifier.tappable { model.clearFilter() }, "Retirer le filtre")
	}
}
