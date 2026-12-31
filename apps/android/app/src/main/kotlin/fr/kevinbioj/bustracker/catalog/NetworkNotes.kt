package fr.kevinbioj.bustracker.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.section

/** Notes de plusieurs réseaux ; ceux qui n'en ont pas n'y figurent pas. */
class NetworkNotes(internal val byNetwork: List<Pair<Int, List<NetworkNote>>>) {
	val isEmpty: Boolean get() = byNetwork.isEmpty()
}

/** Charge les notes de ces réseaux ; vide en les attendant. */
@Composable
fun rememberNotes(networkIds: List<Int>): NetworkNotes {
	val catalog = LocalModel.current.catalog
	ActiveEffect(networkIds) { networkIds.forEach { catalog.loadNotes(it) } }
	return NetworkNotes(networkIds.map { it to catalog.notes(it) }.filter { (_, notes) -> notes.isNotEmpty() })
}

/** Ouvre ces notes ; absent s'il n'y en a aucune. [label] : ce qu'on touche, une pastille par défaut. */
@Composable
fun NotesButton(
	notes: NetworkNotes,
	isFolded: Boolean = false,
	label: @Composable (open: () -> Unit) -> Unit = { open -> Chip(string(R.string.notes), Symbols.info, Tone.BRANDING, isFolded, string(R.string.network_notes), onClick = open) },
) {
	var isPresented by remember { mutableStateOf(false) }
	if (notes.isEmpty) return
	label { isPresented = true }
	ModalSheet(isPresented, { isPresented = false }) { NotesScreen(notes) }
}

@Composable
private fun NotesScreen(notes: NetworkNotes) {
	val catalog = LocalModel.current.catalog
	Screen(string(R.string.network_notes)) {
		for ((networkId, items) in notes.byNetwork) {
			// À un arrêt desservi par plusieurs réseaux, il faut dire duquel on parle.
			section(catalog.network(networkId)?.name?.takeIf { notes.byNetwork.size > 1 }, items = items, key = { it.id }) { note ->
				Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(2.dp)) {
					Text(note.title, style = Type.titleMedium)
					note.content?.let { content -> RichText(content, Type.bodyLarge) }
				}
			}
		}
	}
}
