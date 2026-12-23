package fr.kevinbioj.bustracker.data

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.support.json
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Messages de `libraries/contracts/src/realtime.ts`. */
@Serializable
data class ServerMessage(
	val type: String,
	val version: Int? = null,
	val markers: Markers? = null,
	val journey: JourneyUpdate? = null,
	val journeyAlerts: JourneyAlerts? = null,
	val journeyPaths: JourneyPaths? = null,
	val lines: List<LineUpdate>? = null,
	val linePaths: List<LinePath>? = null,
	val lineAlerts: List<LineAlerts>? = null,
	val stops: Stops? = null,
	val stopDepartures: StopDepartures? = null,
	val stopAlerts: StopAlerts? = null,
	val nearbyDepartures: Nearby? = null,
) {
	@Serializable
	data class Markers(val seq: Int, val upsert: List<VehicleMarker>, val remove: List<String>)

	@Serializable
	data class JourneyUpdate(val id: String, val details: Journey? = null)

	@Serializable
	data class JourneyAlerts(val journeyId: String, val items: List<ServiceAlert>)

	@Serializable
	data class JourneyPaths(val journeyId: String, val paths: EncodedJourneyPaths? = null)

	@Serializable
	data class LineUpdate(val line: Line? = null)

	@Serializable
	data class LinePath(val lineId: Int, val path: EncodedLinePath? = null)

	@Serializable
	data class LineAlerts(val lineId: Int, val items: List<ServiceAlert>)

	@Serializable
	data class Stops(val seq: Int, val upsert: List<StopMarker>, val remove: List<String>)

	@Serializable
	data class StopDepartures(val ref: String, val direction: String, val departures: StopBoard? = null)

	@Serializable
	data class StopAlerts(val ref: String, val items: List<ServiceAlert>)

	@Serializable
	data class Nearby(val latitude: Double, val longitude: Double, val departures: NearbyDepartures? = null)
}

/**
 * Ce que l'app demande à recevoir. [message] lit l'état de l'app : il est renvoyé chaque fois que son contenu
 * change, et à chaque connexion, car le serveur y repart de zéro. Nul, il n'y a encore rien à demander.
 */
class Subscription(
	val message: () -> JsonObject?,
	/** Reçoit le numéro sous lequel le message part. */
	val onSent: (seq: Int, message: JsonObject) -> Unit = { _, _ -> },
)

/** Les abonnements par différences (`subscribe-…`) portent un numéro, que le serveur rappelle dans ses réponses. */
internal fun numbered(message: JsonObject, seq: Int): JsonObject {
	val isNumbered = message["type"]?.jsonPrimitive?.content?.startsWith("subscribe-") == true
	return if (isNumbered) JsonObject(message + ("seq" to JsonPrimitive(seq))) else message
}

class RealtimeClient(
	private val scope: CoroutineScope,
	private val subscriptions: List<Subscription>,
	private val onOpen: () -> Unit,
	private val onMessage: (ServerMessage) -> Unit,
) {
	enum class Status { CLOSED, CONNECTING, OPEN, INCOMPATIBLE }

	private companion object {
		const val PROTOCOL_VERSION = 1
		const val MAXIMUM_DELAY = 30.0
		const val NORMAL_CLOSURE = 1000
	}

	var status by mutableStateOf(Status.CLOSED)
		private set

	private var loop: Job? = null
	private var sequence = 0

	// Une connexion muette n'est pas une panne : seuls les pings disent si elle tient encore.
	private val client = API.client.newBuilder()
		.readTimeout(0, TimeUnit.SECONDS)
		.pingInterval(20, TimeUnit.SECONDS)
		.build()

	fun start() {
		if (loop?.isActive == true || status == Status.INCOMPATIBLE) return
		loop = scope.launch {
			var attempts = 0
			while (isActive) {
				status = Status.CONNECTING
				status = connect()
				if (status == Status.INCOMPATIBLE) return@launch
				attempts = if (status == Status.OPEN) 0 else attempts + 1
				status = Status.CLOSED
				val seconds = min(MAXIMUM_DELAY, 2.0.pow(attempts)) * Random.nextDouble(0.5, 1.5)
				delay((seconds * 1000).toLong())
			}
		}
	}

	fun stop() {
		loop?.cancel()
		if (status != Status.INCOMPATIBLE) status = Status.CLOSED
	}

	/** Tient une connexion jusqu'à sa fermeture ; renvoie l'état auquel elle était parvenue. */
	private suspend fun connect(): Status = coroutineScope {
		val frames = Channel<String>(Channel.UNLIMITED)
		val socket = client.newWebSocket(Request.Builder().url(API.REALTIME).build(), FrameListener(frames))
		var reached = Status.CLOSED
		try {
			for (frame in frames) {
				val message = decode(frame) ?: continue
				if (message.type != "hello") {
					onMessage(message)
				} else if (message.version != PROTOCOL_VERSION) {
					return@coroutineScope Status.INCOMPATIBLE
				} else {
					reached = Status.OPEN
					status = reached
					onOpen()
					for (subscription in subscriptions) launch { subscription.sendTo(socket) }
				}
			}
			reached
		} finally {
			coroutineContext.job.cancelChildren()
			socket.close(NORMAL_CLOSURE, null)
		}
	}

	private suspend fun Subscription.sendTo(socket: WebSocket) {
		snapshotFlow(message).filterNotNull().collect { message ->
			val seq = ++sequence
			onSent(seq, message)
			socket.send(numbered(message, seq).toString())
		}
	}

	private suspend fun decode(frame: String): ServerMessage? = withContext(Dispatchers.Default) {
		runCatching { json.decodeFromString(ServerMessage.serializer(), frame) }
			.onFailure { Log.w("Realtime", "Message temps réel illisible", it) }
			.getOrNull()
	}

	/** Remet les messages dans l'ordre au fil principal ; la file se ferme avec la connexion. */
	private class FrameListener(private val frames: Channel<String>) : WebSocketListener() {
		override fun onMessage(webSocket: WebSocket, text: String) {
			frames.trySend(text)
		}

		override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
			webSocket.close(NORMAL_CLOSURE, null)
			frames.close()
		}

		override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
			frames.close()
		}
	}
}
