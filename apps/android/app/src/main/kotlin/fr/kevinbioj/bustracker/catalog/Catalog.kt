package fr.kevinbioj.bustracker.catalog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.SharedLoads
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.support.retry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Référentiel : réseaux, régions et lignes, gardés en mémoire et partagés par tous les écrans. */
class Catalog(scope: CoroutineScope) {
	private companion object {
		const val FRESHNESS = 300_000L
		const val RETRY_SECONDS = 10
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
	private val dataSources = mutableStateMapOf<Int, List<DataSource>>()
	private val loadedAt = HashMap<Int, Long>()
	private val networkLoads = SharedLoads<Int, Unit>(scope)
	private val lineLoads = SharedLoads<Int, Unit>(scope)

	suspend fun ensureLoaded() {
		retry(RETRY_SECONDS) {
			load()
			Unit.takeIf { networks.isNotEmpty() && regions.isNotEmpty() }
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

	/** Régions de ces réseaux, dans leur ordre ; à part, les réseaux dont la région est inconnue. */
	fun byRegion(networks: List<Network>): Pair<List<RegionNetworks>, List<Network>> {
		val byRegion = networks.groupBy { region(it.regionId) }
		return regions.mapNotNull { region -> byRegion[region]?.let { RegionNetworks(region, it) } } to byRegion[null].orEmpty()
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

	fun notes(networkId: Int): List<NetworkNote> = notes[networkId].orEmpty()

	suspend fun loadNotes(networkId: Int) {
		API.fetch(CatalogEndpoints.notes(networkId))?.let { notes[networkId] = it }
	}

	fun dataSources(networkId: Int): List<DataSource> = dataSources[networkId].orEmpty()

	/** Les licences ne changent presque jamais : une réponse suffit. */
	suspend fun loadDataSources(networkId: Int) {
		if (networkId !in dataSources) API.fetch(CatalogEndpoints.dataSources(networkId))?.let { dataSources[networkId] = it }
	}

	suspend fun ensureNetworks(ids: Set<Int>) {
		retry(RETRY_SECONDS) {
			coroutineScope { ids.filter { it !in loadedAt }.map { async { loadNetwork(it) } }.awaitAll() }
			Unit.takeIf { ids.all { it in loadedAt } }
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
