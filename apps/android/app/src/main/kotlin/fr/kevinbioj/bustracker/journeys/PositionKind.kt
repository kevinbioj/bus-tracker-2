package fr.kevinbioj.bustracker.journeys

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section

/** D'où vient une position, du plus fiable au moins fiable. */
enum class PositionKind(
	@StringRes private val labelId: Int, @StringRes private val titleId: Int, val tone: Tone, @StringRes private val summaryId: Int,
	@StringRes private val explanationId: Int,
) {
	GPS(
		R.string.position_gps, R.string.position_gps_title, Tone.GREEN,
		R.string.position_gps_summary, R.string.position_gps_explanation,
	),
	ESTIMATED(
		R.string.position_estimated, R.string.position_estimated_title, Tone.ORANGE,
		R.string.position_estimated_summary, R.string.position_estimated_explanation,
	),
	SCHEDULED(
		R.string.position_scheduled, R.string.position_scheduled_title, Tone.RED,
		R.string.position_scheduled_summary, R.string.position_scheduled_explanation,
	),
	;

	val label: String get() = string(labelId)
	val title: String get() = string(titleId)
	val summary: String get() = string(summaryId)
	val explanation: String get() = string(explanationId)
}

val PositionKind.tint: Color
	@Composable get() = when (this) {
		PositionKind.GPS -> palette.onTime
		PositionKind.ESTIMATED -> palette.doubtful
		PositionKind.SCHEDULED -> palette.cancelled
	}

fun Set<PositionKind>.restriction(): List<PositionKind>? = sorted().takeUnless { isEmpty() || size == PositionKind.entries.size }

fun Set<PositionKind>.query(): List<Pair<String, String>> = listOfNotNull(restriction()?.let { "positionTypes" to it.joinToString(",") })

@Composable
fun PositionHelpView() {
	Screen(string(R.string.how_the_position_is_determined)) {
		section(items = PositionKind.entries, key = { it.name }) { kind ->
			Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
				Chip(kind.title, Symbols.antenna, kind.tone)
				Text(kind.explanation, style = Type.bodyLarge)
			}
		}
	}
}
