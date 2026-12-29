package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.support.InterfaceLanguage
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

	private fun texts(vararg networks: Pair<String, List<DataSource>>) = attributionsOf(networks.toList()).map { it.text }

	@Test
	fun `une licence commune à plusieurs sources n'est citée qu'une fois`() =
		assertEquals(listOf("Données Astuce · ODbL"), texts("Astuce" to listOf(odbl, odbl)))

	@Test
	fun `toutes les licences d'un réseau sont citées`() =
		assertEquals(listOf("Données Soléa · Licence Ouverte 2.0, ODbL"), texts("Soléa" to listOf(odbl, open)))

	@Test
	fun `une licence non déclarée n'est pas supposée`() {
		assertEquals(listOf("Sources des données TCL"), texts("TCL" to listOf(undeclared)))
		assertEquals(listOf("Données Naolib · Licence Ouverte 2.0 et autres sources"), texts("Naolib" to listOf(open, undeclared)))
	}

	@Test
	fun `un réseau sans source connue n'est pas mentionné`() = assertEquals(emptyList<String>(), texts("RTM" to emptyList()))

	@Test
	fun `à un arrêt, les réseaux de même licence partagent une mention`() = assertEquals(
		listOf("Données Astuce, LiA · ODbL", "Données Nomad · Licence Ouverte 2.0"),
		texts("Astuce" to listOf(odbl), "Nomad" to listOf(open), "LiA" to listOf(odbl)),
	)
}
