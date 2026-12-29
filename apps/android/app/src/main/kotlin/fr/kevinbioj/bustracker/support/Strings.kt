package fr.kevinbioj.bustracker.support

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import fr.kevinbioj.bustracker.R
import java.util.Locale

object Strings {
	lateinit var text: (Int) -> String
	lateinit var quantityText: (Int, Int) -> String

	fun load(context: Context) {
		text = { context.resources.getString(it) }
		quantityText = { id, count -> context.resources.getQuantityString(id, count) }
	}
}

val interfaceLocale: Locale get() = Locale.forLanguageTag(string(R.string.language_tag))

fun string(@StringRes id: Int): String = Strings.text(id)

fun string(@StringRes id: Int, vararg values: Any): String = String.format(interfaceLocale, Strings.text(id), *values)

fun plural(@PluralsRes id: Int, count: Int, vararg values: Any = arrayOf(count)): String =
	String.format(interfaceLocale, Strings.quantityText(id, count), *values)
