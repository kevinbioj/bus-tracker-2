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
				if (!isLast) TextButton(model::finishOnboarding) { Text("Passer") }
				PrimaryButton(if (isLast) "C'est parti !" else "Suivant") {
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
	Text("Bienvenue sur Bus Tracker !", Modifier.semantics { heading() }, style = Type.headlineMedium, textAlign = TextAlign.Center)
	Text("Vos trains, bus, tramways, métros et bateaux, en direct sur la carte.", style = Type.bodyLarge, textAlign = TextAlign.Center)
	Text(
		"Touchez un véhicule pour voir sa destination et ses prochains arrêts. Zoomez, puis touchez un arrêt pour voir ses " +
			"prochains passages.",
		style = Type.bodyLarge, textAlign = TextAlign.Center,
	)
	Text(
		"Avant de vous lancer, voici quelques points à connaître.",
		color = scheme.onSurfaceVariant, style = Type.bodyLarge, textAlign = TextAlign.Center,
	)
}

@Composable
private fun Positions() {
	Header(Symbols.antenna, "Une position peut être approximative")
	Paragraph(
		"Quand un véhicule ne transmet pas sa position, elle est calculée. **C'est valable aussi pour les trains** : celui que vous " +
			"voyez sur la carte n'est pas forcément à cet endroit précis.",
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
	Paragraph("Pour savoir à quoi vous fier, touchez un véhicule : sa fiche porte l'une de ces pastilles.")
	Paragraph("Vous préférez vous passer des approximations ? Masquez-les dans **Réglages**, à la rubrique **Véhicules à afficher**.")
}

@Composable
private fun Sources() {
	Header(Symbols.source, "Les données viennent des opérateurs")
	Paragraph("Positions, horaires, destinations : Bus Tracker affiche ce que publient les opérateurs de transport.")
	Paragraph("Un véhicule absent ou mal placé, un horaire farfelu ? Bien souvent, l'erreur provient de la source et non de l'appli.")
	Paragraph(
		"**Mauvaises données à la source, mauvais résultat à l'écran** : l'application ne peut pas faire mieux que ce qu'elle reçoit.",
	)
}

@Composable
private fun Help() {
	val context = LocalContext.current
	Header(Symbols.discussion, "Besoin d'aide ?")
	Paragraph("Une question, un bug, une idée ? Rejoignez-nous sur Discord.")
	ActionButton("Rejoindre le Discord", Symbols.discussion) { context.browse(API.DISCORD) }
	Paragraph("Le lien et cette présentation restent accessibles dans **Réglages**, à la page **À propos**.")
	Text("Et hors de France ?", Modifier.padding(top = 16.dp).semantics { heading() }, style = Type.titleLarge)
	Paragraph(
		"Bus Tracker couvre aussi d'autres pays, masqués au départ. Activez ceux qui vous intéressent dans **Réglages**, à la ligne " +
			"**Pays à afficher**.",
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
		PositionKind.GPS -> "Transmise par le véhicule."
		PositionKind.ESTIMATED -> "Approximation calculée avec les horaires temps réel."
		PositionKind.SCHEDULED -> "Approximation calculée avec les horaires prévus, sans tenir compte des retards."
	}
