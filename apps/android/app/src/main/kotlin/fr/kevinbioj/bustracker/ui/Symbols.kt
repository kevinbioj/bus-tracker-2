package fr.kevinbioj.bustracker.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Accessible
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.BackHand
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsSubway
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.PedalBike
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Signpost
import androidx.compose.material.icons.rounded.SouthEast
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Pictogrammes. Ceux d'Apple ne peuvent servir que sur ses plateformes : voici leurs plus proches équivalents chez
 * Material, et ceux qui manquaient.
 */
object Symbols {
	val map = Icons.Rounded.Map
	val mapOutline = Icons.Outlined.Map
	val data = Icons.AutoMirrored.Rounded.ListAlt
	val settings = Icons.Rounded.Settings
	val search = Icons.Rounded.Search
	val layers = Icons.Outlined.Layers
	val filter = Icons.Rounded.FilterList
	val signpost = Icons.Rounded.Signpost
	val location = Icons.Outlined.NearMe
	val locationFilled = Icons.Rounded.NearMe
	val heading = Icons.Rounded.Navigation
	val close = Icons.Rounded.Close
	val clear = Icons.Rounded.Cancel
	val back = Icons.Rounded.ArrowBackIosNew
	val next = Icons.Rounded.ChevronRight
	val previous = Icons.Rounded.ChevronLeft
	val expand = Icons.Rounded.KeyboardArrowDown
	val choose = Icons.Rounded.UnfoldMore
	val share = Icons.Rounded.IosShare
	val scope = Icons.Rounded.GpsNotFixed
	val following = Icons.Rounded.GpsFixed
	val viewfinder = Icons.Rounded.CenterFocusWeak
	val history = Icons.Rounded.History
	val antenna = Icons.Rounded.CellTower
	val realtime = Icons.Rounded.RssFeed
	val offline = Icons.Rounded.WifiOff
	val warning = Icons.Rounded.Warning
	val snowflake = Icons.Rounded.AcUnit
	val wheelchair = Icons.AutoMirrored.Rounded.Accessible
	val bike = Icons.Rounded.PedalBike
	val person = Icons.Rounded.Person
	val people = Icons.Rounded.Group
	val crowd = Icons.Rounded.Groups
	val forbidden = Icons.Rounded.Block
	val megaphone = Icons.Outlined.Campaign
	val info = Icons.Outlined.Info
	val archive = Icons.Outlined.Inventory2
	val star = Icons.Rounded.Star
	val starOutline = Icons.Rounded.StarBorder
	val number = Icons.Rounded.Tag
	val clock = Icons.Rounded.Schedule
	val eye = Icons.Rounded.Visibility
	val arrow = Icons.AutoMirrored.Rounded.ArrowForward
	val check = Icons.Rounded.Check
	val checked = Icons.Rounded.CheckCircle
	val unchecked = Icons.Outlined.Circle
	val phone = Icons.Rounded.Call
	val hand = Icons.Rounded.BackHand
	val pickupOnly = Icons.Rounded.NorthEast
	val dropOffOnly = Icons.Rounded.SouthEast
	val place = Icons.Rounded.Place
	val live = Icons.Rounded.RadioButtonChecked
	val bus = Icons.Rounded.DirectionsBus
	val tram = Icons.Rounded.Tram
	val subway = Icons.Rounded.DirectionsSubway
	val train = Icons.Rounded.Train
	val boat = Icons.Rounded.DirectionsBoat

	private fun strokes(name: String, width: Float, vararg paths: String) =
		ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
			for (path in paths) {
				addPath(
					addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = width,
					strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
				)
			}
		}.build()

	/** Loupe portant la flèche de localisation : le véhicule est suivi, le toucher le montre sur la carte. */
	val locate: ImageVector = ImageVector.Builder("locate", 24.dp, 24.dp, 24f, 24f).apply {
		addPath(
			addPathNodes("M3,10.5 a7.5,7.5 0 1,0 15,0 a7.5,7.5 0 1,0 -15,0 M16,16 L21.5,21.5"),
			stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round,
		)
		addPath(addPathNodes("M14.3,6.7 L11.2,14.4 L10,11 L6.6,9.8 Z"), fill = SolidColor(Color.Black))
	}.build()

	val asleep = strokes("asleep", 1.7f, "M3,4 H10 L3,12 H10", "M15,9 H20.5 L15,15 H20.5", "M8,16 H13 L8,21.5 H13")

	val cableCar = strokes(
		"cableCar", 2f, "M3,4.5 L21,2.5", "M12,3.5 V8",
		"M6.5,8 H17.5 A2,2 0 0,1 19.5,10 V18 A3,3 0 0,1 16.5,21 H7.5 A3,3 0 0,1 4.5,18 V10 A2,2 0 0,1 6.5,8 Z", "M4.5,15 H19.5", "M12,8 V15",
	)
}
