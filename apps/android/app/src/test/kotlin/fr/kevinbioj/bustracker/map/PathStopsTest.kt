package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.stops.StopPoint
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.LineColors
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Où les stations se posent sur le tracé de leurs lignes. */
class PathStopsTest {
	private val origin = Coordinate(49.44, 1.09)

	/** En mètres vers l'est et le nord. */
	private fun at(east: Int, north: Int) = origin.offset(north = north.toDouble(), east = east.toDouble())

	private fun lines(vararg paths: List<Coordinate>, colors: List<LineColors> = paths.map { LineColors("E63027", "FFFFFF") }): List<BundledLine> {
		val drawn = paths.mapIndexed { index, path -> DrawnLine(index + 1, isRail = false, colors[index], listOf(path)) }
		return drawn.zip(LineBundle.paths(drawn.map { it.segments }), ::BundledLine)
	}

	private fun platform(ref: String, coordinate: Coordinate, vararg lineIds: Int) =
		StopPoint(ref, latitude = coordinate.latitude, longitude = coordinate.longitude, lines = lineIds.map { StopPoint.LineRef(it, 1) })

	private fun place(lines: List<BundledLine>, vararg platforms: StopPoint): List<PathStop> {
		val station = StopMarker("station", "Mairie", origin.latitude, origin.longitude, stopPoints = platforms.toList())
		return placeLineStops(LineStopsInput(listOf(station), lines, selectedRef = null, worldSize = 512.0 * 16384))
	}

	private val street = listOf(at(-1000, 0), at(1000, 0))

	@Test
	fun `les deux quais d'un arrêt font un point sur le tracé`() {
		val stop = place(lines(street), platform("a", at(-20, 8), 1), platform("b", at(20, -8), 1)).single()
		assertTrue(stop.coordinate.metersTo(origin) < 0.5)
		assertEquals(0f, stop.span, 0f)
		assertEquals("station", stop.ref)
	}

	@Test
	fun `une ligne qui change de rue d'un sens à l'autre garde un point par rue`() {
		val loop = listOf(at(-1000, 0), at(1000, 0), at(1000, 200), at(-1000, 200))
		assertEquals(2, place(lines(loop), platform("a", at(0, 5), 1), platform("b", at(0, 195), 1)).size)
	}

	@Test
	fun `un tronc commun n'a qu'une pilule, en travers de toutes ses lignes`() {
		val stop = place(lines(street, street, street), platform("a", at(-20, 8), 1, 2, 3), platform("b", at(20, -8), 1, 2, 3)).single()
		assertEquals(2 * PathsLayer.LINE_WIDTH, stop.span, 0.2f)
		assertEquals(90f, abs(stop.angle), 0.5f)
		assertEquals(0f, stop.shiftX, 0.2f)
		assertEquals(0f, stop.shiftY, 0.2f)
		assertEquals(Hue.WHITE, stop.center)
		assertEquals(Hue.INK, stop.edge)
	}

	@Test
	fun `la pilule ne couvre que les lignes qui s'arrêtent`() {
		val stop = place(lines(street, street, street), platform("a", at(0, 5), 1, 2)).single()
		assertEquals(PathsLayer.LINE_WIDTH, stop.span, 0.2f)
		assertEquals(PathsLayer.LINE_WIDTH / 2, abs(stop.shiftX), 0.2f)
	}

	@Test
	fun `une seule ligne d'un faisceau garde ses couleurs et sa place`() {
		val stop = place(lines(street, street), platform("a", at(0, 5), 2)).single()
		assertEquals(0f, stop.span, 0f)
		// À droite d'un tracé qui va vers l'est : au sud, donc vers le bas de l'écran.
		assertEquals(PathsLayer.LINE_WIDTH / 2, stop.shiftY, 0.2f)
		assertEquals(stop.colors.background, stop.edge)
		assertTrue(stop.isNarrow)
	}

	@Test
	fun `des lignes qui se partagent la station sans la rue ont chacune leur point`() {
		val parallel = listOf(at(-1000, 80), at(1000, 80))
		assertEquals(2, place(lines(street, parallel), platform("a", at(0, 0), 1), platform("b", at(0, 80), 2)).size)
	}

	@Test
	fun `la pilule prend la couleur de texte commune, ou du blanc`() {
		val mixed = listOf(LineColors("F5C500", "1D1D1B"), LineColors("E63027", "FFFFFF"))
		assertEquals(Hue.WHITE, place(lines(street, street, colors = mixed), platform("a", at(0, 5), 1, 2)).single().center)
		val dark = place(lines(street, street, colors = List(2) { LineColors("F5C500", "1D1D1B") }), platform("a", at(0, 5), 1, 2)).single()
		assertEquals(0xFF1D1D1B.toInt(), dark.center)
		assertEquals(Hue.WHITE, dark.edge)
	}
}
