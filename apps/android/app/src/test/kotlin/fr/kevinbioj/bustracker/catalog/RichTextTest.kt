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
			listOf(RichTextBlock(listOf(Words("Lignes "), LineEmbed(4), Words(" "), LineEmbed(226), Words(" du réseau "), NetworkEmbed(1)))),
			"<p>Lignes {{line:4}} {{ line : 226 }} du réseau {{network:1}}</p>".richText(),
		)
		assertEquals(listOf(RichTextBlock(listOf(Words("{{stop:4}}")))), "{{stop:4}}".richText())
	}

	@Test
	fun `styles, liens et paragraphes vides`() {
		assertEquals(
			listOf(
				RichTextBlock(listOf(Words("Au programme :", isBold = true), Words(" tout"))),
				RichTextBlock(listOf(Words("un"), Words("\n"), Words("deux", isItalic = true, isUnderlined = true))),
				RichTextBlock(listOf(Words("APK", link = "https://example.com/a?b=1&c=2"))),
			),
			(
				"<p><strong>Au programme :</strong> tout</p><p></p><p>un<br><em><u>deux</u></em><br></p>" +
					"<p><a target=\"_blank\" href=\"https://example.com/a?b=1&amp;c=2\">APK</a></p>"
				).richText(),
		)
	}

	@Test
	fun `listes à puces, numérotées et imbriquées`() {
		assertEquals(
			listOf(
				RichTextBlock(listOf(Words("un")), "•", 1),
				RichTextBlock(listOf(Words("suite")), null, 1),
				RichTextBlock(listOf(Words("a")), "3.", 2),
				RichTextBlock(listOf(Words("b")), "4.", 2),
				RichTextBlock(listOf(Words("deux")), "•", 1),
				RichTextBlock(listOf(Words("fin"))),
			),
			(
				"<ul><li><p>un</p><p>suite</p><ol start=\"3\"><li><p>a</p></li><li><p>b</p></li></ol></li>" +
					"<li><p>deux</p></li></ul><p>fin</p>"
				).richText(),
		)
	}
}
