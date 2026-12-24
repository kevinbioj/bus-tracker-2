import Foundation

@Observable
final class RealtimeClient {
	enum Status { case disconnected, open, incompatible }

	private static let protocolVersion = 1
	private static let maximumDelay = 30.0

	private(set) var status = Status.disconnected

	@ObservationIgnored var subscriptions = Subscriptions() {
		didSet { if status == .open { send(changesFrom: oldValue) } }
	}

	@ObservationIgnored var onUpdate: (ServerMessage.Update) -> Void = { _ in }

	@ObservationIgnored private var socket: URLSessionWebSocketTask?
	@ObservationIgnored private var loop: Task<Void, Never>?
	@ObservationIgnored private var sequence = 0
	/// Demande à partir de laquelle le serveur, qui a oublié ce qu'il avait envoyé, renvoie tout.
	@ObservationIgnored private var markersRestart: Int?
	@ObservationIgnored private var stopsRestart: Int?

	func start() {
		guard loop == nil, status != .incompatible else { return }
		loop = Task { [weak self] in
			var attempts = 0
			while !Task.isCancelled {
				guard let self else { return }
				let opened = await self.run()
				if Task.isCancelled || self.status == .incompatible { return }
				self.status = .disconnected
				attempts = opened ? 0 : attempts + 1
				let delay = min(Self.maximumDelay, pow(2, Double(attempts))) * Double.random(in: 0.5...1.5)
				try? await Task.sleep(for: .seconds(delay))
			}
		}
	}

	func stop() {
		loop?.cancel()
		loop = nil
		socket?.cancel(with: .normalClosure, reason: nil)
		socket = nil
		if status != .incompatible { status = .disconnected }
	}

	private func send(changesFrom old: Subscriptions) {
		if let markers = subscriptions.markers, markers != old.markers { send(.subscribeMarkers(markers, seq: nextSequence())) }
		if subscriptions.stops != old.stops {
			let seq = nextSequence()
			if subscriptions.stops == nil { stopsRestart = seq }
			send(.subscribeStops(subscriptions.stops, seq: seq))
		}
		if subscriptions.journeyId != old.journeyId { send(.watchJourney(subscriptions.journeyId)) }
		if subscriptions.stop != old.stop { send(.watchStop(subscriptions.stop)) }
		if subscriptions.nearby != old.nearby { send(.watchNearby(subscriptions.nearby)) }
	}

	private func nextSequence() -> Int {
		sequence += 1
		return sequence
	}

	private func send(_ message: ClientMessage) {
		guard let data = try? JSONEncoder().encode(message) else { return }
		socket?.send(.string(String(decoding: data, as: UTF8.self))) { _ in }
	}

	private func run() async -> Bool {
		let socket = URLSession.shared.webSocketTask(with: Site.realtime)
		// La France entière dépasse 3 Mo d'un seul message, contre 1 Mo admis par défaut.
		socket.maximumMessageSize = 32 * 1024 * 1024
		self.socket = socket
		socket.resume()

		var opened = false
		while !Task.isCancelled, let frame = try? await socket.receive() {
			guard let message = await Self.decode(frame), self.socket === socket else { continue }
			switch message {
			case .hello(Self.protocolVersion):
				opened = true
				status = .open
				markersRestart = sequence
				stopsRestart = sequence
				send(changesFrom: Subscriptions())
			case .hello:
				status = .incompatible
				socket.cancel(with: .normalClosure, reason: nil)
				return true
			case .update(var update):
				Self.restart(&update.markers, from: &markersRestart)
				Self.restart(&update.stops, from: &stopsRestart)
				onUpdate(update)
			}
		}
		socket.cancel(with: .normalClosure, reason: nil)
		return opened
	}

	/// Une réponse partie avant l'oubli n'a plus cours : le serveur ne retirerait jamais ce qu'elle ajoute.
	private static func restart<Item>(_ changes: inout Changes<Item>?, from first: inout Int?) {
		guard let seq = changes?.seq, let start = first else { return }
		guard seq > start else {
			changes = nil
			return
		}
		changes?.replacesEverything = true
		first = nil
	}

	@concurrent
	private nonisolated static func decode(_ frame: URLSessionWebSocketTask.Message) async -> ServerMessage? {
		let data: Data? =
			switch frame {
			case .string(let text): Data(text.utf8)
			case .data(let data): data
			@unknown default: nil
			}
		guard let data else { return nil }
		do {
			return try JSONDecoder().decode(ServerMessage.self, from: data)
		} catch {
			print("✘ Message temps réel illisible :", error)
			return nil
		}
	}
}
