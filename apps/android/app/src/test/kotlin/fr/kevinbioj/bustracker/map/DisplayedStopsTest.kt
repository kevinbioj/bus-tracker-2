package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.stops.StopBoard
import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.stops.StopPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quels arrêts la carte montre, et lequel elle met en avant. */
class DisplayedStopsTest {
	private val points = listOf(
		StopPoint("quai1", latitude = 1.0, longitude = 1.0, platformCode = "A"),
		StopPoint("quai2", name = "Mairie nord", latitude = 1.1, longitude = 1.0),
	)
	private val station = StopMarker("station", "Mairie", 1.05, 1.0, VehicleType.BUS, points)
	private val line = Line(id = 4, number = "4")

	private inner class Content(
		override val stops: Collection<StopMarker> = listOf(station),
		override val selectedStop: SelectedStop? = null,
		override val isLineFiltered: Boolean = false,
		override val tracedLineIds: Set<Int> = emptySet(),
		override val servedStopIds: Set<String> = emptySet(),
	) : StopsContent {
		override fun lines(point: StopPoint) = listOf(line)
	}

	private fun board(pointRef: String?) =
		StopBoard(StopBoard.Stop("station", "Mairie", 1.05, 1.0, VehicleType.BUS, listOf(1), arrivals = false, stopPoints = points), pointRef, emptyList())

	private fun refs(content: StopsContent, zoom: Double?) = displayedStops(content, zoom).map { it.ref }

	private fun selected(content: StopsContent, zoom: Double) = displayedStops(content, zoom).filter { it.isSelected }.map { it.ref }

	@Test
	fun `la station se détaille en quais à mesure qu'on s'approche`() {
		assertTrue(refs(Content(), null).isEmpty())
		assertTrue(refs(Content(), 13.9).isEmpty())
		assertEquals(listOf("station"), refs(Content(), 14.0))
		assertEquals(listOf("station"), refs(Content(), 15.4))
		assertEquals(listOf("quai1", "quai2"), refs(Content(), 15.5))
	}

	@Test
	fun `un quai porte son code, son propre nom et ses lignes`() {
		val stops = displayedStops(Content(), 17.0)
		assertEquals(listOf("Mairie (A)", "Mairie nord"), stops.map { it.name })
		assertEquals(listOf(line), stops.first().lines)
	}

	@Test
	fun `une ligne filtrée montre ses quais de plus loin, sans rappeler les lignes`() {
		val stops = displayedStops(Content(isLineFiltered = true), 14.0)
		assertEquals(listOf("quai1", "quai2"), stops.map { it.ref })
		assertTrue(stops.all { it.lines.isEmpty() })
	}

	@Test
	fun `choisir une station met en avant tous ses quais, choisir un quai lui seul`() {
		assertEquals(listOf("quai1", "quai2"), selected(Content(selectedStop = SelectedStop("station", board(null))), 17.0))
		assertEquals(listOf("quai2"), selected(Content(selectedStop = SelectedStop("quai2", board("quai2"))), 17.0))
	}

	@Test
	fun `un quai choisi désigne sa station quand on s'éloigne`() {
		assertEquals(listOf("station"), selected(Content(selectedStop = SelectedStop("quai2", board("quai2"))), 15.0))
	}

	@Test
	fun `l'arrêt consulté reste repérable même quand les arrêts sont masqués`() {
		val content = Content(stops = emptyList(), selectedStop = SelectedStop("quai2", board("quai2")))
		val stop = displayedStops(content, 9.0).single()
		assertEquals("Mairie nord", stop.name)
		assertEquals(1.1, stop.coordinate.latitude, 0.0)
		assertTrue(stop.isSelected)
	}

	@Test
	fun `les quais se chargent avant de se montrer, ou dès qu'une ligne est choisie`() {
		assertEquals(StopDetail.NONE, StopDetail.loaded(13.9, isLineFiltered = true))
		assertEquals(StopDetail.POINTS, StopDetail.loaded(14.0, isLineFiltered = true))
		assertEquals(StopDetail.STATIONS, StopDetail.loaded(14.9, isLineFiltered = false))
		assertEquals(StopDetail.POINTS, StopDetail.loaded(15.0, isLineFiltered = false))
		assertEquals(StopDetail.STATIONS, StopDetail.shown(15.4, isLineFiltered = false))
	}

	@Test
	fun `le quai que montre le tracé d'une course n'a pas de plaque, celui d'en face la garde`() {
		assertEquals(listOf("quai1"), refs(Content(servedStopIds = setOf("quai2")), 17.0))
		assertTrue(refs(Content(servedStopIds = setOf("quai2")), 15.0).isEmpty())
		// Consulté, il se distingue sur le tracé lui-même.
		val content = Content(servedStopIds = setOf("quai2"), selectedStop = SelectedStop("quai2", board("quai2")))
		assertTrue(selected(content, 17.0).isEmpty())
	}

	@Test
	fun `une station posée sur le tracé d'une ligne n'a pas de plaque`() {
		val traced = station.copy(stopPoints = points.map { it.copy(lines = listOf(StopPoint.LineRef(4, 1))) })
		val content = Content(stops = listOf(traced), isLineFiltered = true, tracedLineIds = setOf(4), selectedStop = SelectedStop("station", board(null)))
		assertTrue(refs(content, 17.0).isEmpty())
		assertTrue(refs(content, 11.0).isEmpty())
	}

	@Test
	fun `les stations d'une ligne tracée se chargent de loin`() {
		assertEquals(StopDetail.POINTS, StopDetail.loaded(9.0, isLineFiltered = true, tracesLines = true))
		assertEquals(StopDetail.NONE, StopDetail.loaded(8.9, isLineFiltered = true, tracesLines = true))
		assertEquals(StopDetail.POINTS, StopDetail.loaded(14.0, isLineFiltered = false, tracesJourney = true))
		assertEquals(StopDetail.NONE, StopDetail.loaded(13.0, isLineFiltered = false, tracesJourney = true))
	}
}
