package fr.kevinbioj.bustracker.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.PrimaryButton
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.scheme
import kotlinx.coroutines.launch

private enum class Page { WELCOME, POSITIONS, SOURCES, HELP }

/** Mini-tuto du premier lancement : l'app se découvre d'elle-même, il ne dit que ce qu'on risque de mal comprendre. */
@Composable
fun OnboardingView() {
	val model = LocalModel.current
	val scope = rememberCoroutineScope()
	val pager = rememberPagerState { Page.entries.size }
	val isLast = pager.currentPage == Page.entries.lastIndex
	Column(Modifier.fillMaxSize().navigationBarsPadding()) {
		HorizontalPager(pager, Modifier.weight(1f)) { index ->
			Column(
				Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
				Arrangement.spacedBy(16.dp),
			) {
				when (Page.entries[index]) {
					Page.WELCOME -> Welcome()
					Page.POSITIONS -> Positions()
					Page.SOURCES -> Sources()
					Page.HELP -> Help()
				}
			}
		}
		Row(Modifier.fillMaxWidth().padding(24.dp, 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				for (page in Page.entries) {
					val color = if (page.ordinal == pager.currentPage) scheme.primary else scheme.outlineVariant
					Box(Modifier.size(8.dp).background(color, CircleShape))
				}
			}
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				if (!isLast) TextButton(model::finishOnboarding) { Text(string(R.string.skip)) }
				PrimaryButton(if (isLast) string(R.string.lets_go) else string(R.string.next)) {
					if (isLast) model.finishOnboarding() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
				}
			}
		}
	}
}

@Composable
private fun Welcome() = Column(
	Modifier.fillMaxWidth().padding(top = 48.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
) {
	Image(painterResource(R.drawable.logo), null, Modifier.size(112.dp).clip(RoundedCornerShape(26.dp)))
	Text(string(R.string.welcome_to_bus_tracker), Modifier.semantics { heading() }, style = Type.headlineMedium, textAlign = TextAlign.Center)
	Text(string(R.string.onboarding_welcome), style = Type.bodyLarge, textAlign = TextAlign.Center)
	Text(
		string(R.string.onboarding_gestures),
		style = Type.bodyLarge, textAlign = TextAlign.Center,
	)
	Text(
		string(R.string.onboarding_before_starting),
		color = scheme.onSurfaceVariant, style = Type.bodyLarge, textAlign = TextAlign.Center,
	)
}

@Composable
private fun Positions() {
	Header(Symbols.antenna, string(R.string.a_position_may_be_approximate))
	Paragraph(
		string(R.string.onboarding_calculated_positions),
	)
	Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceBright) {
		Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp)) {
			for (kind in PositionKind.entries) {
				Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
					Chip(kind.title, Symbols.antenna, kind.tone)
					Text(kind.summary, style = Type.bodyMedium)
				}
			}
		}
	}
	Paragraph(string(R.string.onboarding_badges))
	Paragraph(string(R.string.onboarding_hide_positions))
}

@Composable
private fun Sources() {
	Header(Symbols.source, string(R.string.the_data_comes_from_the_operators))
	Paragraph(string(R.string.onboarding_published_data))
	Paragraph(string(R.string.onboarding_source_errors))
	Paragraph(
		string(R.string.onboarding_bad_data),
	)
}

@Composable
private fun Help() {
	val context = LocalContext.current
	Header(Symbols.discussion, string(R.string.need_help))
	Paragraph(string(R.string.onboarding_discord))
	ActionButton(string(R.string.join_the_discord), Symbols.discussion) { context.browse(API.DISCORD) }
	Paragraph(string(R.string.onboarding_still_available))
	Text(string(R.string.what_about_outside_france), Modifier.padding(top = 16.dp).semantics { heading() }, style = Type.titleLarge)
	Paragraph(
		string(R.string.onboarding_other_countries),
	)
}

@Composable
private fun Header(symbol: ImageVector, title: String) {
	Symbol(symbol, 48.dp, scheme.primary)
	Text(title, Modifier.semantics { heading() }, style = Type.headlineMedium)
}

/** Ce qu'encadrent deux paires d'astérisques est en gras. */
@Composable
private fun Paragraph(text: String) = Text(
	buildAnnotatedString {
		text.split("**").forEachIndexed { index, part ->
			if (index % 2 == 0) append(part) else withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
		}
	},
	style = Type.bodyLarge,
)

private val PositionKind.summary: String
	get() = when (this) {
		PositionKind.GPS -> string(R.string.position_gps_summary)
		PositionKind.ESTIMATED -> string(R.string.position_estimated_summary)
		PositionKind.SCHEDULED -> string(R.string.position_scheduled_summary)
	}
