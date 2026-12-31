package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.InterfaceLanguage
import fr.kevinbioj.bustracker.support.string
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Ce que dit la mention des licences, selon ce que déclarent les sources. */
class DataAttributionTest {
	@get:Rule
	val language = InterfaceLanguage()

	private val odbl = DataSource(DataSource.License("ODbL"))
	private val open = DataSource(DataSource.License("Licence Ouverte 2.0"))
	private val undeclared = DataSource()

	private fun attributions(vararg networks: Pair<String, List<DataSource>>) = attributionsOf(networks.toList())

	private fun mention(licenses: String?, vararg networks: String) = Attribution(networks.toList(), licenses)

	@Test
	fun `une licence commune à plusieurs sources n'est citée qu'une fois`() =
		assertEquals(listOf(mention("ODbL", "Astuce")), attributions("Astuce" to listOf(odbl, odbl)))

	@Test
	fun `toutes les licences d'un réseau sont citées`() =
		assertEquals(listOf(mention("Licence Ouverte 2.0, ODbL", "Soléa")), attributions("Soléa" to listOf(odbl, open)))

	@Test
	fun `une licence non déclarée n'est pas supposée`() {
		assertEquals(listOf(mention(null, "TCL")), attributions("TCL" to listOf(undeclared)))
		assertEquals(listOf(mention(string(R.string.and_other_sources, "Licence Ouverte 2.0"), "Naolib")), attributions("Naolib" to listOf(open, undeclared)))
	}

	@Test
	fun `un réseau sans source connue n'est pas mentionné`() = assertEquals(emptyList<Attribution>(), attributions("RTM" to emptyList()))

	@Test
	fun `à un arrêt, les réseaux de même licence partagent une mention`() = assertEquals(
		listOf(mention("ODbL", "Astuce", "LiA"), mention("Licence Ouverte 2.0", "Nomad")),
		attributions("Astuce" to listOf(odbl), "Nomad" to listOf(open), "LiA" to listOf(odbl)),
	)
}
