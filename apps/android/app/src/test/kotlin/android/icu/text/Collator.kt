package android.icu.text

import java.util.Locale

/** Celui d'Android, que les tests n'ont pas. */
abstract class Collator {
	abstract fun compare(a: String, b: String): Int

	companion object {
		@JvmStatic
		fun getInstance(locale: Locale): Collator = RuleBasedCollator(locale)
	}
}

class RuleBasedCollator(locale: Locale) : Collator() {
	private val texts = java.text.Collator.getInstance(locale)
	var numericCollation = false

	override fun compare(a: String, b: String): Int = texts.compare(a, b)
}
