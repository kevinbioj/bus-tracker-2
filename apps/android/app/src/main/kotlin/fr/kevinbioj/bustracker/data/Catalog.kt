package fr.kevinbioj.bustracker.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.support.naturalOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Référentiel : réseaux, régions et lignes, gardés en mémoire et partagés par tous les écrans. */
class Catalog(private val scope: CoroutineScope) {
	private companion object {
		const val FRESHNESS = 300_000L
		const val RETRY_DELAY = 10_000L
	}

	var networks by mutableStateOf(emptyList<Network>())
		private set
	var regions by mutableStateOf(emptyList<Region>())
		private set
	var announcements by mutableStateOf(emptyList<Announcement>())
		private set
	var failed by mutableStateOf(false)
		private set

	private val detailedNetworks = mutableStateMapOf<Int, Network>()
	private val lines = mutableStateMapOf<Int, Line>()
	private val loadedAt = HashMap<Int, Long>()

	/** Requêtes en cours, partagées par tous ceux qui attendent la même réponse. */
	private val requests = HashMap<String, Deferred<Unit>>()

	private suspend fun sharing(key: String, load: suspend () -> Unit) {
		requests.getOrPut(key) {
			scope.async {
				try {
					load()
				} finally {
					requests.remove(key)
				}
			}
		}.await()
	}

	suspend fun load() {
		try {
			coroutineScope {
				val loadedNetworks = async { API.get<List<Network>>("networks") }
				val loadedRegions = async { API.get<List<Region>>("regions") }
				networks = loadedNetworks.await().sortedWith(compareBy(naturalOrder) { it.name })
				regions = loadedRegions.await().sortedBy { it.sortOrder }
			}
			failed = false
		} catch (error: CancellationException) {
			throw error
		} catch (_: Exception) {
			failed = networks.isEmpty()
		}
		loadAnnouncements()
	}

	suspend fun loadAnnouncements() {
		API.tryGet<List<Announcement>>("announcements")?.let { announcements = it }
	}

	fun network(id: Int?): Network? = id?.let { detailedNetworks[it] ?: networks.firstOrNull { network -> network.id == it } }

	fun line(id: Int?): Line? = id?.let { lines[it] }

	/** Lignes comprises. Sans [force], une réponse de moins de cinq minutes est réutilisée. */
	suspend fun loadNetwork(id: Int, force: Boolean = false) {
		val date = loadedAt[id]
		if (!force && date != null && System.currentTimeMillis() - date < FRESHNESS) return
		sharing("network-$id") {
			val loaded = API.tryGet<Network>("networks", id.toString(), query = listOf("withDetails" to "true")) ?: return@sharing
			val network = loaded.copy(lines = loaded.lines?.map { it.copy(networkId = id) })
			loadedAt[id] = System.currentTimeMillis()
			detailedNetworks[id] = network
			lines.putAll(network.lines.orEmpty().associateBy { it.id })
		}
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

	/** Ligne connue, ou chargée au besoin ; nulle si elle est introuvable. */
	suspend fun loadLine(id: Int): Line? {
		if (id !in lines) sharing("line-$id") { API.tryGet<Line>("lines", id.toString())?.let(::register) }
		return lines[id]
	}

	suspend fun ensureLines(ids: Collection<Int>) = coroutineScope { ids.distinct().map { async { loadLine(it) } }.awaitAll() }

	fun register(line: Line) {
		if (line.id !in lines) lines[line.id] = line
	}
}
