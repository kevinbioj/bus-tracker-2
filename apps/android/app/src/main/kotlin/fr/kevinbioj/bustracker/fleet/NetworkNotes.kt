package fr.kevinbioj.bustracker.fleet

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
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.RichText
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.section

/** Ouvre les notes de ces réseaux, que l'écran charge lui-même ; absent s'ils n'en ont aucune. [label] : ce qu'on touche, une pastille par défaut. */
@Composable
fun NotesButton(
	networkIds: List<Int>,
	label: @Composable (open: () -> Unit) -> Unit = { open -> Chip("Notes", Symbols.info, Tone.BRANDING, open) },
) {
	val catalog = LocalModel.current.catalog
	var isPresented by remember { mutableStateOf(false) }
	if (networkIds.all { catalog.notes(it).isEmpty() }) return
	label { isPresented = true }
	if (isPresented) ModalSheet({ isPresented = false }) { NotesView(networkIds) }
}

@Composable
fun NotesView(networkIds: List<Int>) {
	val catalog = LocalModel.current.catalog
	val annotated = networkIds.filter { catalog.notes(it).isNotEmpty() }
	Screen("Notes du réseau") {
		for (id in annotated) {
			// À un arrêt desservi par plusieurs réseaux, il faut dire duquel on parle.
			section(catalog.network(id)?.name?.takeIf { annotated.size > 1 }, items = catalog.notes(id), key = { it.id }) { note ->
				Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) {
					Text(note.title, style = Type.headline)
					note.content?.let { content -> RichText(content, Type.callout) }
				}
			}
		}
	}
}
