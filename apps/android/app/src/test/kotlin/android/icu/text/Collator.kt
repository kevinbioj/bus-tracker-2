package android.icu.text

import java.util.Locale

/** Celui d'Android, que les tests n'ont pas : assez pour ranger « 2 » avant « 10 », sans casse ni accents. */
abstract class Collator {
	abstract fun compare(a: String, b: String): Int

	companion object {
		@JvmStatic
		fun getInstance(locale: Locale): Collator = RuleBasedCollator(locale)
	}
}

class RuleBasedCollator(locale: Locale) : Collator() {
	private val texts = java.text.Collator.getInstance(locale)
	private val chunks = Regex("\\d+|\\D+")
	var numericCollation = false

	override fun compare(a: String, b: String): Int {
		if (!numericCollation) return texts.compare(a, b)
		val pairs = chunks.findAll(a).map { it.value }.zip(chunks.findAll(b).map { it.value })
		return pairs.map { (x, y) -> if (x[0].isDigit() && y[0].isDigit()) x.toBigInteger().compareTo(y.toBigInteger()) else texts.compare(x, y) }
			.firstOrNull { it != 0 } ?: texts.compare(a, b)
	}
}
