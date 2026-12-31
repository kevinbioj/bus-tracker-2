package fr.kevinbioj.bustracker.widget

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.format
import java.time.Duration
import java.time.Instant

private val metro = Line(1, number = "Métro", girouetteNumber = "M", color = "123E8B", textColor = "FFFFFF")
private val t1 = Line(2, number = "T1", color = "E63027", textColor = "FFFFFF")
private val t2 = Line(3, number = "T2", color = "008F5B", textColor = "FFFFFF")
private val t3 = Line(4, number = "T3", color = "6D1C74", textColor = "FFFFFF")
private val f5 = Line(5, number = "F5", color = "AFCA0B", textColor = "1D1D1B")

private class SamplePassage(val line: Line, val destination: String, val minutes: Long, val isRealtime: Boolean = false)

private val samplePassages = listOf(
	SamplePassage(metro, "Boulingrin", 2, isRealtime = true),
	SamplePassage(t1, "Mont aux Malades", 4, isRealtime = true),
	SamplePassage(f5, "Mairie", 7),
	SamplePassage(t3, "Monet", 9, isRealtime = true),
	SamplePassage(metro, "Technopôle", 11, isRealtime = true),
	SamplePassage(t2, "Tamarelle", 14, isRealtime = true),
	SamplePassage(t1, "CHU Charles Nicolle", 16),
	SamplePassage(metro, "Georges Braque", 19),
	SamplePassage(f5, "Mairie", 22),
	SamplePassage(t3, "Durécu-Lavoisier", 24),
	SamplePassage(metro, "Boulingrin", 26),
	SamplePassage(t1, "Mont aux Malades", 29),
	SamplePassage(t2, "Tamarelle", 32),
	SamplePassage(metro, "Technopôle", 34),
)

fun sampleBoard(kind: WidgetKind, now: Instant): Board {
	val shown = samplePassages.filter { kind == WidgetKind.STOP || it.line == metro }
	val passages = shown.map { passage ->
		val instant = now + Duration.ofMinutes(passage.minutes).plusSeconds(30)
		val time = Timestamp(instant, instant.format("HH:mm"))
		val platform = if (passage.destination in setOf("Technopôle", "Georges Braque")) "2" else "1"
		Passage(
			Departure(
				stopRef = platform, stopName = "", destination = passage.destination, aimedTime = time,
				expectedTime = time.takeIf { passage.isRealtime }, tracked = false,
			),
			PicturedLine(passage.line),
		)
	}
	return Board("Théâtre des Arts", passages, now, now + Duration.ofHours(1), PicturedLine(metro).takeIf { kind == WidgetKind.LINE })
}
