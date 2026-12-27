package fr.kevinbioj.bustracker.support

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
	@Test
	fun `recherche par mots, sans casse ni accents`() {
		assertTrue("Réseau Astuce Rouen".matches("ROUEN reseau"))
		assertFalse("Réseau Astuce Rouen".matches("rouen lyon"))
		assertTrue("Réseau Astuce Rouen".matches(""))
		assertTrue("Métropole Nice Côte d'Azur".matches("cote d’azur"))
		assertTrue("OZ’CAR".matches("oz'car"))
	}

	@Test
	fun `texte des contenus HTML`() {
		assertEquals("• un\n• deux", "<ul><li>un</li><li>deux</li></ul>".plainText())
		assertEquals("Bus & l’été", "Bus &amp; l&rsquo;&#233;t&eacute;".plainText())
		// Un texte échappé deux fois ne redevient pas une balise.
		assertEquals("&lt;", "&amp;lt;".plainText())
	}
}
