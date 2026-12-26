package fr.kevinbioj.bustracker.catalog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.fleet.FleetEndpoints
import fr.kevinbioj.bustracker.fleet.NetworkNote
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.SharedLoads
import fr.kevinbioj.bustracker.support.naturalOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Référentiel : réseaux, régions et lignes, gardés en mémoire et partagés par tous les écrans. */
class Catalog(scope: CoroutineScope) {
	private companion object {
		const val FRESHNESS = 300_000L
		const val RETRY_DELAY = 10_000L
	}

	var networks by mutableStateOf(emptyList<Network>())
		private set
	var regions by mutableStateOf(emptyList<Region>())
		private set
	var failed by mutableStateOf(false)
		private set

	private val detailedNetworks = mutableStateMapOf<Int, Network>()
	private val lines = mutableStateMapOf<Int, Line>()
	private val notes = mutableStateMapOf<Int, List<NetworkNote>>()
	private val loadedAt = HashMap<Int, Long>()
	private val networkLoads = SharedLoads<Int, Unit>(scope)
	private val lineLoads = SharedLoads<Int, Unit>(scope)

	/** Au lancement : insiste jusqu'à tout obtenir, sans quoi un démarrage hors ligne laisserait les écrans vides. */
	suspend fun ensureLoaded() {
		while (true) {
			load()
			if (networks.isNotEmpty() && regions.isNotEmpty()) return
			delay(RETRY_DELAY)
		}
	}

	suspend fun load() = coroutineScope {
		val loadedNetworks = async { API.fetch(CatalogEndpoints.networks) }
		val loadedRegions = async { API.fetch(CatalogEndpoints.regions) }
		loadedNetworks.await()?.let { loaded -> networks = loaded.sortedWith(compareBy(naturalOrder) { it.name }) }
		loadedRegions.await()?.let { loaded -> regions = loaded.sortedBy { it.sortOrder } }
		failed = networks.isEmpty()
	}

	fun network(id: Int?): Network? = id?.let { detailedNetworks[it] ?: networks.firstOrNull { network -> network.id == it } }

	fun region(id: Int?): Region? = regions.firstOrNull { it.id == id }

	/** Réseaux de chaque région, dans l'ordre des régions ; sous une clé nulle, ceux dont la région est inconnue. */
	fun byRegion(networks: List<Network>): Map<Region?, List<Network>> {
		val byRegion = networks.groupBy { region(it.regionId) }
		return (regions + null).filter { it in byRegion }.associateWith(byRegion::getValue)
	}

	fun line(id: Int?): Line? = id?.let { lines[it] }

	/** Lignes comprises. Sans [force], une réponse de moins de cinq minutes est réutilisée. */
	suspend fun loadNetwork(id: Int, force: Boolean = false) {
		val date = loadedAt[id]
		if (!force && date != null && System.currentTimeMillis() - date < FRESHNESS) return
		networkLoads.get(id) {
			val loaded = API.fetch(CatalogEndpoints.network(id)) ?: return@get
			val network = loaded.copy(lines = loaded.lines.orEmpty().map { it.copy(networkId = id) })
			loadedAt[id] = System.currentTimeMillis()
			detailedNetworks[id] = network
			lines.putAll(network.lines.orEmpty().associateBy { it.id })
		}
	}

	/** Notes explicatives du réseau ; aucune tant que [loadNotes] ne les a pas obtenues. */
	fun notes(networkId: Int?): List<NetworkNote> = networkId?.let { notes[it] }.orEmpty()

	suspend fun loadNotes(networkId: Int) {
		API.fetch(FleetEndpoints.notes(networkId))?.let { notes[networkId] = it }
	}

	/** Charge les réseaux jamais obtenus, en insistant tant qu'il en manque. */
	suspend fun ensureNetworks(ids: Set<Int>) {
		while (true) {
			val missing = ids.filter { it !in loadedAt }
			if (missing.isEmpty()) return
			coroutineScope { missing.map { async { loadNetwork(it) } }.awaitAll() }
			if (missing.any { it !in loadedAt }) delay(RETRY_DELAY)
		}
	}

	suspend fun loadLine(id: Int): Line? {
		if (id !in lines) lineLoads.get(id) { API.fetch(CatalogEndpoints.line(id))?.let(::register) }
		return lines[id]
	}

	suspend fun ensureLines(ids: Collection<Int>) = coroutineScope { ids.distinct().map { async { loadLine(it) } }.awaitAll() }

	/** La version livrée avec son réseau, plus complète, l'emporte. */
	fun register(line: Line) {
		if (line.id !in lines) lines[line.id] = line
	}
}
