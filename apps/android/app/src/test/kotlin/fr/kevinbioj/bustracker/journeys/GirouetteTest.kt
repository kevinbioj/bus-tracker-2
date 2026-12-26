package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.catalog.Line
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** Une police introuvable est remplacée sans bruit par une autre. */
class GirouetteTest {
	@Test
	fun `les polices sont celles du site`() {
		assertEquals(emptyList<String>(), girouetteFonts.keys.filterNot { File("../../client/src/fonts/girouette", "$it.ttf").exists() })
	}

	@Test
	fun `une girouette automatique n'emploie que des polices connues`() {
		val girouettes = (1..30).map { automaticGirouette(Line(id = 1, number = "1".repeat(it)), "a".repeat(it)) }
		val fonts = girouettes.flatMap { girouette ->
			girouette.pages.flatMap { (it as Girouette.Page.Lines).lines }.map { it.font } + girouette.routeNumber?.font
		}
		assertEquals(emptyList<String?>(), fonts.filterNot { it in girouetteFonts })
	}
}
