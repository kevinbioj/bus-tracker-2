package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import fr.kevinbioj.bustracker.R

/** Teintes de la version iOS, dont les couleurs système. */
@Immutable
data class Palette(
	val isDark: Boolean,
	val accent: Color,
	val background: Color,
	val grouped: Color,
	val card: Color,
	val label: Color,
	val secondary: Color,
	val tertiary: Color,
	val separator: Color,
	val fill: Color,
	val softFill: Color,
	val segment: Color,
	val glass: Color,
	/** Le même verre, là où rien ne transparaît. */
	val solidGlass: Color,
	val glassEdge: Color,
	val menu: Color,
	val switchOn: Color,
	val onTime: Color,
	val cancelled: Color,
	val extraCall: Color,
	val doubtful: Color,
	val blue: Color,
)

val Branding = Color(0xFF8B1A4B)

/** Noir d'une girouette éteinte. */
val GirouettePane = Color(0xFF1D1D1B)

private val light = Palette(
	isDark = false,
	accent = Branding,
	background = Color.White,
	grouped = Color(0xFFF2F2F7),
	card = Color.White,
	label = Color.Black,
	secondary = Color(0x993C3C43),
	tertiary = Color(0x4D3C3C43),
	separator = Color(0x333C3C43),
	fill = Color(0x29787880),
	softFill = Color(0x1F767680),
	segment = Color.White,
	glass = Color(0xA8FFFFFF),
	solidGlass = Color(0xF2FFFFFF),
	glassEdge = Color(0x24000000),
	menu = Color(0xFFFCFCFD),
	switchOn = Color(0xFF34C759),
	onTime = Color(0xFF15803D),
	cancelled = Color(0xFFB91C1C),
	extraCall = Color(0xFFA16207),
	doubtful = Color(0xFFC2410C),
	blue = Color(0xFF007AFF),
)

private val dark = Palette(
	isDark = true,
	accent = Color(0xFFE86A9F),
	background = Color.Black,
	grouped = Color.Black,
	card = Color(0xFF1C1C1E),
	label = Color.White,
	secondary = Color(0x99EBEBF5),
	tertiary = Color(0x4DEBEBF5),
	separator = Color(0x99545458),
	fill = Color(0x52787880),
	softFill = Color(0x3D767680),
	segment = Color(0xFF636366),
	glass = Color(0x992C2C30),
	solidGlass = Color(0xF23A3A3C),
	glassEdge = Color(0x33FFFFFF),
	menu = Color(0xFF2C2C2E),
	switchOn = Color(0xFF30D158),
	onTime = Color(0xFF22C55E),
	cancelled = Color(0xFFEF4444),
	extraCall = Color(0xFFEAB308),
	doubtful = Color(0xFFF97316),
	blue = Color(0xFF0A84FF),
)

/** Une feuille sombre s'éclaircit d'un cran pour se détacher de l'écran qu'elle recouvre. */
private val elevatedDark = dark.copy(
	background = Color(0xFF1C1C1E),
	grouped = Color(0xFF1C1C1E),
	card = Color(0xFF2C2C2E),
)

private val LocalPalette = staticCompositionLocalOf { light }

val palette: Palette
	@Composable @ReadOnlyComposable
	get() = LocalPalette.current

/** Police de la version web. Elle n'a que deux graisses : ce qui est semi-gras s'affiche en gras. */
private val Achemine = FontFamily(
	Font(R.font.achemine_regular, FontWeight.Normal),
	Font(R.font.achemine_bold, FontWeight.Bold),
)

/** Échelle typographique d'iOS. */
object Type {
	private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
		fontSize = size.sp,
		lineHeight = line.sp,
		fontWeight = weight,
		fontFamily = Achemine,
		platformStyle = PlatformTextStyle(includeFontPadding = false),
	)

	val largeTitle = style(34, 41, FontWeight.Bold)
	val title2 = style(22, 28, FontWeight.Bold)
	val title3 = style(20, 25)
	val headline = style(17, 22, FontWeight.SemiBold)
	val body = style(17, 22)
	val callout = style(16, 21)
	val subheadline = style(15, 20)
	val footnote = style(13, 18)
	val caption = style(12, 16)
	val caption2 = style(11, 13)
}

val TextStyle.semibold: TextStyle get() = copy(fontWeight = FontWeight.SemiBold)
val TextStyle.bold: TextStyle get() = copy(fontWeight = FontWeight.Bold)

/** Chiffres de même chasse : un compte à rebours ne fait pas trembler ses voisins. */
val TextStyle.digits: TextStyle get() = copy(fontFeatureSettings = "tnum")

@Composable
fun BusTrackerTheme(content: @Composable () -> Unit) {
	val isDark = isSystemInDarkTheme()
	val palette = if (isDark) dark else light
	val scheme = if (isDark) darkColorScheme(primary = palette.accent) else lightColorScheme(primary = palette.accent)
	MaterialTheme(colorScheme = scheme) { WithPalette(palette, content) }
}

@Composable
fun ElevatedTheme(content: @Composable () -> Unit) = WithPalette(if (palette.isDark) elevatedDark else palette, content)

/** Toujours sombre, comme la barre de la fiche d'un véhicule. */
@Composable
fun DarkTheme(content: @Composable () -> Unit) = WithPalette(elevatedDark, content)

@Composable
private fun WithPalette(palette: Palette, content: @Composable () -> Unit) {
	CompositionLocalProvider(LocalPalette provides palette, LocalContentColor provides palette.label, content = content)
}
