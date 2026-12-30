package fr.kevinbioj.bustracker.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Accessible
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Dataset
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SouthEast
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Dataset
import androidx.compose.material.icons.outlined.DepartureBoard
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Signpost
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.Drawing
import fr.kevinbioj.bustracker.support.busDrawing
import fr.kevinbioj.bustracker.support.cableCarDrawing
import fr.kevinbioj.bustracker.support.tramDrawing

/**
 * Pictogrammes de Material. S'y ajoutent ceux des véhicules, qui viennent d'Ionicons ou ont été dessinés pour l'app et
 * que la carte utilise aussi : voir `support/Drawing.kt`. Licences dans `assets/licenses/pictograms.txt`.
 */
object Symbols {
	// MARK: Onglets et barres

	val map get() = Icons.Filled.Map
	val mapOutline get() = Icons.Outlined.Map
	val data get() = Icons.Filled.Dataset
	val dataOutline get() = Icons.Outlined.Dataset
	val settings get() = Icons.Filled.Settings
	val settingsOutline get() = Icons.Outlined.Settings
	val search get() = Icons.Filled.Search
	val filter get() = Icons.Filled.FilterList
	val layers get() = Icons.Outlined.Layers
	val nearby get() = Icons.Outlined.DepartureBoard
	val location get() = Icons.Filled.LocationSearching
	val locationFilled get() = Icons.Filled.MyLocation
	val heading get() = Icons.Filled.Explore
	val close get() = Icons.Filled.Close
	val back get() = Icons.AutoMirrored.Filled.ArrowBack
	val previous get() = Icons.Filled.ChevronLeft
	val next get() = Icons.Filled.ChevronRight
	val expand get() = Icons.Filled.ExpandMore
	val collapse get() = Icons.Filled.ExpandLess
	val choose get() = Icons.Filled.ArrowDropDown
	val arrow get() = Icons.AutoMirrored.Filled.ArrowForward
	val check get() = Icons.Filled.Check

	// MARK: Suivi et temps réel

	val follow get() = Icons.Filled.CenterFocusWeak
	val following get() = Icons.Filled.CenterFocusStrong
	val line get() = Icons.Filled.Route
	val history get() = Icons.Filled.History
	val antenna get() = Icons.Filled.Sensors
	val disconnected get() = Icons.Filled.SensorsOff
	val realtime get() = Icons.Filled.RssFeed
	val offline get() = Icons.Filled.CloudOff
	val locate get() = Icons.Filled.NearMe
	val eye get() = Icons.Filled.Visibility

	// MARK: Voyageurs

	val warning get() = Icons.Filled.Warning
	val snowflake get() = Icons.Filled.AcUnit
	val snowflakeSlash by symbol { slashed { drawSnowflake() } }
	val wheelchair get() = Icons.AutoMirrored.Filled.Accessible
	val bike get() = Icons.Filled.PedalBike
	val person get() = Icons.Filled.Person
	val people get() = Icons.Filled.Group
	val crowd get() = Icons.Filled.Groups
	val forbidden get() = Icons.Filled.Block
	val phone get() = Icons.Filled.Phone
	val hand get() = Icons.Filled.WavingHand
	val pickupOnly get() = Icons.Filled.NorthEast
	val dropOffOnly get() = Icons.Filled.SouthEast
	val place get() = Icons.Filled.Place
	val euro get() = Icons.Filled.Euro
	val bothWays get() = Icons.Filled.Height
	val ticket get() = Icons.Filled.ConfirmationNumber
	val transitCard get() = Icons.Filled.Badge
	val bankCard get() = Icons.Filled.CreditCard
	val smartphone get() = Icons.Filled.Smartphone
	val wallet get() = Icons.Filled.AccountBalanceWallet

	// MARK: Listes

	val megaphone get() = Icons.Outlined.Campaign
	val info get() = Icons.Outlined.Info
	val source get() = Icons.Filled.Storage
	val discussion get() = Icons.Filled.Forum
	val archive get() = Icons.Outlined.Archive
	val signpost get() = Icons.Outlined.Signpost
	val star get() = Icons.Filled.Star
	val starOutline get() = Icons.Filled.StarBorder
	val number get() = Icons.Filled.Tag
	val clock get() = Icons.Filled.Schedule
	val asleep get() = Icons.Filled.Bedtime

	// MARK: Véhicules

	val bus by symbol { draw(busDrawing) }
	val busOutline by symbol {
		line("M112,116 C112,84 128,68 156,64 C216,56 296,56 356,64 C384,68 400,84 400,116 V400 H112 Z")
		fill(
			"M172,112 C224,106 288,106 340,112 A16,16 0 0,1 356,128 V256 A16,16 0 0,1 342,272 C288,280 224,280 170,272 " +
			"A16,16 0 0,1 156,256 V128 A16,16 0 0,1 172,112 Z",
		)
		fill(
			"M150,336 a22,22 0 1,0 44,0 a22,22 0 1,0 -44,0 Z M318,336 a22,22 0 1,0 44,0 a22,22 0 1,0 -44,0 Z M226,322 H286 " +
			"a14,14 0 0,1 0,28 H226 a14,14 0 0,1 0,-28 Z",
		)
		fill("M104,400 H168 V448 A24,24 0 0,1 144,472 H128 A24,24 0 0,1 104,448 Z")
		fill("M344,400 H408 V448 A24,24 0 0,1 384,472 H368 A24,24 0 0,1 344,448 Z")
		fill("M100,128 H72 A24,24 0 0,0 48,152 V208 A24,24 0 0,0 72,232 H100 Z")
		fill("M412,128 H440 A24,24 0 0,1 464,152 V208 A24,24 0 0,1 440,232 H412 Z")
	}
	val doubleDecker by symbol {
		fill(
			"M96,112 C96,76 116,52 152,48 C216,40 296,40 360,48 C396,52 416,76 416,112 V416 H96 Z M168,88 C224,82 288,82 344,88 " +
			"A24,24 0 0,1 368,112 V184 H144 V112 A24,24 0 0,1 168,88 Z M144,216 H368 V272 A24,24 0 0,1 346,296 C284,304 228,304 166,296 " +
			"A24,24 0 0,1 144,272 Z M128,352 a24,24 0 1,0 48,0 a24,24 0 1,0 -48,0 Z M336,352 a24,24 0 1,0 48,0 a24,24 0 1,0 -48,0 Z " +
			"M224,336 H288 a16,16 0 0,1 0,32 H224 a16,16 0 0,1 0,-32 Z",
		)
		fill("M104,400 H168 V448 A24,24 0 0,1 144,472 H128 A24,24 0 0,1 104,448 Z")
		fill("M344,400 H408 V448 A24,24 0 0,1 384,472 H368 A24,24 0 0,1 344,448 Z")
		fill("M100,160 H72 A24,24 0 0,0 48,184 V240 A24,24 0 0,0 72,264 H100 Z")
		fill("M412,160 H440 A24,24 0 0,1 464,184 V240 A24,24 0 0,1 440,264 H412 Z")
	}
	val tram by symbol { draw(tramDrawing) }
	val subway by symbol {
		line("M64,472 V232 A192,192 0 0,1 448,232 V472", 34f)
		scaled(0.7f, 76.8f, 138f) { draw(tramDrawing) }
	}
	val train by symbol {
		fill(
			"M72,128 H272 C316,128 348,146 376,174 L460,258 C516,316 484,384 416,384 H72 A40,40 0 0,1 32,344 V168 A40,40 0 0,1 72,128 Z " +
			"M244,184 H284 C304,184 320,190 336,206 L382,248 C396,262 388,280 370,280 H244 A24,24 0 0,1 220,256 V208 A24,24 0 0,1 244,184 " +
			"Z",
		)
	}
	val boat by symbol {
		fill(
			"M416 473.14a6.83 6.83 0 0 0-3.57-6c-27.07-14.55-51.76-36.82-62.62-48a10.05 10.05 0 0 0-12.72-1.51" +
			"c-50.33 32.42-111.61 32.44-161.95.05a10.09 10.09 0 0 0-12.82 1.56c-10.77 11.28-35.19 33.3-62.43 47.75" +
			"a7.11 7.11 0 0 0-3.89 5.73 6.73 6.73 0 0 0 7.92 7.15c20.85-4.18 41-13.68 60.2-23.83" +
			"a8.71 8.71 0 0 1 8-.06 185.14 185.14 0 0 0 167.81 0 8.82 8.82 0 0 1 8.09.06c19.1 10 39.22 19.59 60 23.8" +
			"a6.73 6.73 0 0 0 8-6.71zm60.71-226.23c-3.49-8.39-10.9-14.89-20.9-18.35L432 219.08V136a64 64 0 0 0-64-64h-32v-8" +
			"a40 40 0 0 0-40-40h-80a40 40 0 0 0-40 40v8h-32a64 64 0 0 0-64 64v83.15l-23.58 9.39" +
			"c-9.94 3.3-17.63 10-21.15 18.44-2.45 5.89-5.25 15-1.3 26.46l.1.3 46.66 119.44A23.33 23.33 0 0 0 102.58 408" +
			"c.5 0 1 0 1.53-.05 31.32-2 56-17.27 72.6-31.61C200.42 396.81 228.31 408 256 408s55.43-11.2 79.14-31.7" +
			"c16.59 14.36 41.3 29.67 72.61 31.65a23.36 23.36 0 0 0 23.37-14.74l46.65-119c3.28-8.09 2.9-17.76-1.06-27.3M269 154.21l-1.14-.4" +
			"a39.53 39.53 0 0 0-23.73 0l-.58.18-126.07 50.23a4 4 0 0 1-5.48-3.72V136a32 32 0 0 1 32-32h224a32 32 0 0 1 32 32v64.44" +
			"a4 4 0 0 1-5.48 3.72z",
		)
	}
	val funicular by symbol {
		line("M112,400 V152 A32,32 0 0,1 144,120 H368 A32,32 0 0,1 400,152 V400")
		fill(
			"M152,288 V200 A26,26 0 0,1 204,200 V288 Z M224,288 V196 A32,32 0 0,1 288,196 V288 Z M308,288 V200 A26,26 0 0,1 360,200 V288 " +
			"Z M230,340 a26,26 0 1,0 52,0 a26,26 0 1,0 -52,0 Z",
		)
		line("M176,56 H336")
		line("M200,56 V104 M312,56 V104", 28f)
		line("M80,400 H432", 36f)
		line("M200,408 L160,472 M312,408 L352,472")
	}
	val gondola by symbol { draw(cableCarDrawing) }
}

private fun symbol(draw: SymbolBuilder.() -> Unit): Lazy<ImageVector> = lazy {
	val builder = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = Drawing.GRID, viewportHeight = Drawing.GRID)
	SymbolBuilder(builder).draw()
	builder.build()
}

private class SymbolBuilder(private val builder: ImageVector.Builder) {
	private val ink = SolidColor(Color.Black)

	fun fill(path: String) {
		builder.addPath(addPathNodes(path), PathFillType.EvenOdd, fill = ink)
	}

	fun line(path: String, width: Float = 32f) {
		builder.addPath(
			addPathNodes(path), stroke = ink, strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
		)
	}

	fun draw(drawing: Drawing) {
		drawing.fills.forEach(::fill)
		line(drawing.lines, Drawing.LINE_WIDTH)
	}

	fun scaled(scale: Float, x: Float, y: Float, draw: () -> Unit) {
		builder.group(scaleX = scale, scaleY = scale, translationX = x, translationY = y) { draw() }
	}

	/** Barre le dessin, évidé de part et d'autre du trait. */
	fun slashed(draw: () -> Unit) {
		builder.group(clipPathData = addPathNodes("M58,0 H512 V454 Z M0,58 V512 H454 Z")) { draw() }
		line("M64,64 L448,448", 34f)
	}
}

private fun SymbolBuilder.drawSnowflake() {
	line(
		"M256,256 L256,56 M198,84 L256,132 L314,84 M256,256 L429,156 M376,120 L363,194 L434,220 M256,256 L429,356 M434,292 L363,318 " +
		"L376,392 M256,256 L256,456 M314,428 L256,380 L198,428 M256,256 L83,356 M136,392 L149,318 L78,292 M256,256 L83,156 M78,220 " +
		"L149,194 L136,120", 30f,
	)
}
