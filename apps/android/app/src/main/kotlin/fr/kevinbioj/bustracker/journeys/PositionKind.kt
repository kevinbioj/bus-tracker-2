package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.section

/** D'où vient une position, du plus fiable au moins fiable. */
enum class PositionKind(val label: String, val title: String, val tone: Tone, val explanation: String) {
	GPS(
		"GPS", "Position GPS", Tone.GREEN,
		"L'opérateur de transport transmet directement la position du véhicule captée à l'aide d'une balise GPS ou d'un odomètre.",
	),
	ESTIMATED(
		"Estimée", "Position estimée", Tone.ORANGE,
		"La position est déterminée grâce à la réunion des horaires temps réel et du tracé de la course. La pertinence de la position " +
			"dépend fortement de la qualité des horaires temps réel ainsi que de la véracité du tracé fourni.",
	),
	SCHEDULED(
		"Théorique", "Position théorique", Tone.RED,
		"Identique à la position estimée mais en l'absence d'horaires temps réel : la position est purement théorique et ne tient pas " +
			"compte d'une éventuelle avance ou retard de la course.",
	),
}

/** Natures à demander au serveur ; rien si toutes sont voulues. */
fun Set<PositionKind>.restriction(): List<PositionKind>? = sorted().takeUnless { isEmpty() || size == PositionKind.entries.size }

/** La même restriction, pour les routes de l'API. */
fun Set<PositionKind>.query(): List<Pair<String, String>> = listOfNotNull(restriction()?.let { "positionTypes" to it.joinToString(",") })

@Composable
fun PositionHelpView() {
	Screen("Détermination de la position") {
		section(items = PositionKind.entries, key = { it.name }) { kind ->
			Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
				Chip(kind.title, Symbols.antenna, kind.tone)
				Text(kind.explanation, style = Type.callout)
			}
		}
	}
}
