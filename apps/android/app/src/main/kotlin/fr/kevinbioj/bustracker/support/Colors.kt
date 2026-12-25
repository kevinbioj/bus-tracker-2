package fr.kevinbioj.bustracker.support

/** Teintes que partagent l'interface et la carte, qui se dessine hors de Compose. */
object Hue {
	const val BRANDING = 0xFF8B1A4B.toInt()

	/** Noir des lignes sans couleur. */
	const val INK = 0xFF18181B.toInt()
	const val WHITE = 0xFFFFFFFF.toInt()
	const val GREEN = 0xFF15803D.toInt()
	const val ORANGE = 0xFFC2410C.toInt()
	const val RED = 0xFFB91C1C.toInt()
	const val BRIGHT_RED = 0xFFEF4444.toInt()
	const val GRAY = 0xFF6B7280.toInt()

	// Couleurs du système, sur iOS.
	const val SYSTEM_BLUE = 0xFF0A84FF.toInt()
	const val SYSTEM_GREEN = 0xFF34C759.toInt()
	const val SYSTEM_RED = 0xFFFF3B30.toInt()
}

/** Couleurs d'une ligne, telles que l'API les donne : hexadécimales, avec ou sans croisillon. */
data class LineColors(private val fill: String? = null, private val text: String? = null) {
	val background: Int get() = parseHex(fill) ?: Hue.INK
	val foreground: Int get() = parseHex(text) ?: Hue.WHITE
}

fun parseHex(hex: String?): Int? {
	var digits = hex?.removePrefix("#") ?: return null
	if (digits.length == 3) digits = digits.map { "$it$it" }.joinToString("")
	if (digits.length != 6) return null
	return digits.toIntOrNull(16)?.or(0xFF000000.toInt())
}
