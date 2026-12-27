package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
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
import fr.kevinbioj.bustracker.support.Hue

val Branding = Color(Hue.BRANDING)

/** Rôles de couleur de Material 3, calculés à partir de la teinte de la marque et non du fond d'écran de l'appareil. */
private val light = lightColorScheme(
	primary = Branding,
	onPrimary = Color.White,
	primaryContainer = Color(0xFFFFD9E2),
	onPrimaryContainer = Color(0xFF78053D),
	inversePrimary = Color(0xFFFFB1C7),
	secondary = Color(0xFF77555E),
	onSecondary = Color.White,
	secondaryContainer = Color(0xFFFFD9E2),
	onSecondaryContainer = Color(0xFF5D3E47),
	tertiary = Color(0xFF7E5631),
	onTertiary = Color.White,
	tertiaryContainer = Color(0xFFFFDCC1),
	onTertiaryContainer = Color(0xFF633F1C),
	background = Color(0xFFFFF8F8),
	onBackground = Color(0xFF1E1B1B),
	surface = Color(0xFFFFF8F8),
	onSurface = Color(0xFF1E1B1B),
	surfaceVariant = Color(0xFFEDDFE1),
	onSurfaceVariant = Color(0xFF4D4446),
	surfaceTint = Branding,
	inverseSurface = Color(0xFF332F30),
	inverseOnSurface = Color(0xFFF7EFEF),
	error = Color(0xFFBA1A1A),
	onError = Color.White,
	errorContainer = Color(0xFFFFDAD6),
	onErrorContainer = Color(0xFF930009),
	outline = Color(0xFF7F7476),
	outlineVariant = Color(0xFFD1C3C5),
	surfaceBright = Color(0xFFFFF8F8),
	surfaceDim = Color(0xFFE0D8D8),
	surfaceContainerLowest = Color.White,
	surfaceContainerLow = Color(0xFFFAF2F2),
	surfaceContainer = Color(0xFFF4ECEC),
	surfaceContainerHigh = Color(0xFFEEE6E7),
	surfaceContainerHighest = Color(0xFFE8E1E1),
)

private val dark = darkColorScheme(
	primary = Color(0xFFFFB1C7),
	onPrimary = Color(0xFF650032),
	primaryContainer = Color(0xFF871748),
	onPrimaryContainer = Color(0xFFFFD9E2),
	inversePrimary = Color(0xFFA73160),
	secondary = Color(0xFFE6BCC6),
	onSecondary = Color(0xFF442831),
	secondaryContainer = Color(0xFF5D3E47),
	onSecondaryContainer = Color(0xFFFFD9E2),
	tertiary = Color(0xFFF1BC8F),
	onTertiary = Color(0xFF492907),
	tertiaryContainer = Color(0xFF633F1C),
	onTertiaryContainer = Color(0xFFFFDCC1),
	background = Color(0xFF151313),
	onBackground = Color(0xFFE8E1E1),
	surface = Color(0xFF151313),
	onSurface = Color(0xFFE8E1E1),
	surfaceVariant = Color(0xFF4D4446),
	onSurfaceVariant = Color(0xFFD1C3C5),
	surfaceTint = Color(0xFFFFB1C7),
	inverseSurface = Color(0xFFE8E1E1),
	inverseOnSurface = Color(0xFF332F30),
	error = Color(0xFFFFB4AB),
	onError = Color(0xFF690004),
	errorContainer = Color(0xFF930009),
	onErrorContainer = Color(0xFFFFDAD6),
	outline = Color(0xFF998E90),
	outlineVariant = Color(0xFF4D4446),
	surfaceBright = Color(0xFF3C3839),
	surfaceDim = Color(0xFF151313),
	surfaceContainerLowest = Color(0xFF100D0E),
	surfaceContainerLow = Color(0xFF1E1B1B),
	surfaceContainer = Color(0xFF221F1F),
	surfaceContainerHigh = Color(0xFF2D292A),
	surfaceContainerHighest = Color(0xFF383434),
)

/** Ce que Material ne prévoit pas : l'état d'un horaire, aux couleurs de la version web. */
@Immutable
data class Palette(
	val isDark: Boolean,
	val onTime: Color,
	val cancelled: Color,
	val extraCall: Color,
	val doubtful: Color,
	val blue: Color,
)

private val lightPalette = Palette(
	isDark = false,
	onTime = Color(Hue.GREEN),
	cancelled = Color(Hue.RED),
	extraCall = Color(0xFFA16207),
	doubtful = Color(Hue.ORANGE),
	blue = Color(0xFF0369A1),
)

private val darkPalette = Palette(
	isDark = true,
	onTime = Color(0xFF22C55E),
	cancelled = Color(Hue.BRIGHT_RED),
	extraCall = Color(0xFFEAB308),
	doubtful = Color(0xFFF97316),
	blue = Color(0xFF38BDF8),
)

private val LocalPalette = staticCompositionLocalOf { lightPalette }

val palette: Palette
	@Composable @ReadOnlyComposable
	get() = LocalPalette.current

val scheme: ColorScheme
	@Composable @ReadOnlyComposable
	get() = MaterialTheme.colorScheme

/** Police de la version web. Elle n'a que deux graisses : ce qui est semi-gras s'affiche en gras. */
private val Achemine = FontFamily(
	Font(R.font.achemine_regular, FontWeight.Normal),
	Font(R.font.achemine_bold, FontWeight.Bold),
)

/** Échelle typographique de Material 3, en Achemine. */
object Type {
	private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
		fontSize = size.sp,
		lineHeight = line.sp,
		fontWeight = weight,
		fontFamily = Achemine,
		platformStyle = PlatformTextStyle(includeFontPadding = false),
	)

	val headlineMedium = style(28, 36, FontWeight.Bold)
	val titleLarge = style(22, 28, FontWeight.Bold)
	val titleMedium = style(16, 24, FontWeight.Bold)
	val titleSmall = style(14, 20, FontWeight.Bold)
	val bodyLarge = style(16, 24)
	val bodyMedium = style(14, 20)
	val bodySmall = style(12, 16)
	val labelLarge = style(14, 20, FontWeight.Bold)
	val labelMedium = style(12, 16, FontWeight.Bold)
	val labelSmall = style(11, 16)
}

/** Pour les textes que les composants de Material écrivent eux-mêmes. */
private val typography = Typography().run {
	copy(
		displayLarge = displayLarge.copy(fontFamily = Achemine),
		displayMedium = displayMedium.copy(fontFamily = Achemine),
		displaySmall = displaySmall.copy(fontFamily = Achemine),
		headlineLarge = headlineLarge.copy(fontFamily = Achemine),
		headlineMedium = Type.headlineMedium,
		headlineSmall = headlineSmall.copy(fontFamily = Achemine),
		titleLarge = Type.titleLarge,
		titleMedium = Type.titleMedium,
		titleSmall = Type.titleSmall,
		bodyLarge = Type.bodyLarge,
		bodyMedium = Type.bodyMedium,
		bodySmall = Type.bodySmall,
		labelLarge = Type.labelLarge,
		labelMedium = Type.labelMedium,
		labelSmall = Type.labelSmall,
	)
}

val TextStyle.semibold: TextStyle get() = copy(fontWeight = FontWeight.SemiBold)
val TextStyle.bold: TextStyle get() = copy(fontWeight = FontWeight.Bold)

/** Chiffres de même chasse : un compte à rebours ne fait pas trembler ses voisins. */
val TextStyle.digits: TextStyle get() = copy(fontFeatureSettings = "tnum")

@Composable
fun BusTrackerTheme(content: @Composable () -> Unit) = Theme(isSystemInDarkTheme(), content)

/** Toujours sombre, comme la barre de la fiche d'un véhicule. */
@Composable
fun DarkTheme(content: @Composable () -> Unit) = Theme(isDark = true, content)

@Composable
private fun Theme(isDark: Boolean, content: @Composable () -> Unit) {
	MaterialExpressiveTheme(colorScheme = if (isDark) dark else light, typography = typography) {
		CompositionLocalProvider(
			LocalPalette provides if (isDark) darkPalette else lightPalette, LocalContentColor provides scheme.onSurface, content = content,
		)
	}
}
