package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.catalog.RichTextPart.LineEmbed
import fr.kevinbioj.bustracker.catalog.RichTextPart.NetworkEmbed
import fr.kevinbioj.bustracker.catalog.RichTextPart.Words
import org.junit.Assert.assertEquals
import org.junit.Test

class RichTextTest {
	@Test
	fun `réseaux et lignes cités dans un texte`() {
		assertEquals(
			listOf(Words("Lignes "), LineEmbed(4), Words(" "), LineEmbed(226), Words(" du réseau "), NetworkEmbed(1)),
			"<p>Lignes {{line:4}} {{ line : 226 }} du réseau {{network:1}}</p>".richText(),
		)
		assertEquals(listOf(Words("{{stop:4}}")), "{{stop:4}}".richText())
	}
}
