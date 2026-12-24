package fr.kevinbioj.bustracker.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.RichText
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section

@Composable
fun AnnouncementsView() {
	val model = LocalModel.current
	val announcements = model.announcements.items
	LaunchedEffect(announcements) { model.settings.readAnnouncements += announcements.map { it.id } }
	Screen(
		"Actualités",
		isGrouped = true,
		onRefresh = model.announcements::load,
		overlay = if (announcements.isEmpty()) ({ Unavailable("Aucune actualité pour le moment", Symbols.megaphone) }) else null,
	) {
		section(items = announcements, key = { it.id }) { announcement ->
			Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) {
				if (announcement.isOutage) Chip("Incident", tone = Tone.RED) else Chip("Information", tone = Tone.SKY)
				Text(announcement.title, style = Type.headline)
				announcement.content?.let { content -> RichText(content, Type.callout) }
				Text("Publiée le ${announcement.date.instant.format("d MMMM yyyy")}", color = palette.secondary, style = Type.caption)
			}
		}
	}
}
