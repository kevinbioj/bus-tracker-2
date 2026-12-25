import UIKit

/// Animation menée image par image, quand ni UIKit ni MapKit ne savent la faire.
final class FrameClock: NSObject {
	private var link: CADisplayLink?
	private var startedAt = 0.0
	private var duration = 0.0
	private var step: (Double) -> Void = { _ in }

	var isRunning: Bool { link != nil }

	/// `step` reçoit la part accomplie, de 0 à 1, adoucie au départ et à l'arrivée.
	func run(for duration: Double, _ step: @escaping (Double) -> Void) {
		stop()
		self.duration = duration
		self.step = step
		startedAt = CACurrentMediaTime()
		let link = CADisplayLink(target: self, selector: #selector(tick))
		link.add(to: .main, forMode: .common)
		self.link = link
	}

	func stop() {
		link?.invalidate()
		link = nil
		step = { _ in }
	}

	@objc private func tick() {
		let share = min(1, (CACurrentMediaTime() - startedAt) / duration)
		step(share * share * (3 - 2 * share))
		if share == 1 { stop() }
	}
}
