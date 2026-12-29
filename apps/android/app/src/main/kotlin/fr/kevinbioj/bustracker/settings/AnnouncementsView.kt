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
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.RichText
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section

@Composable
fun AnnouncementsView() {
	val model = LocalModel.current
	val announcements = model.announcements.items
	LaunchedEffect(announcements) { model.settings.readAnnouncements += announcements.map { it.id } }
	Screen(
		string(R.string.news),
		isGrouped = true,
		onRefresh = model.announcements::load,
		overlay = if (announcements.isEmpty()) ({ Unavailable(string(R.string.no_news_for_now), Symbols.megaphone) }) else null,
	) {
		section(items = announcements, key = { it.id }) { announcement ->
			Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(6.dp)) {
				if (announcement.isOutage) Chip(string(R.string.outage), tone = Tone.RED) else Chip(string(R.string.information), tone = Tone.SKY)
				Text(announcement.title, style = Type.titleMedium)
				announcement.content?.let { content -> RichText(content, Type.bodyLarge) }
				Text(string(R.string.published_on, announcement.date.instant.format(string(R.string.long_day_pattern))), color = scheme.onSurfaceVariant, style = Type.bodySmall)
			}
		}
	}
}
