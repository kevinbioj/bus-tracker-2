import UIKit

final class FrameClock: NSObject {
	private var link: CADisplayLink?
	private var startedAt = 0.0
	private var duration = 0.0
	private var step: (Double) -> Void = { _ in }

	var isRunning: Bool { link != nil }

	func run(for duration: Double, _ step: @escaping (Double) -> Void) {
		stop()
		self.duration = duration
		self.step = step
		startedAt = CACurrentMediaTime()
		let link = CADisplayLink(target: self, selector: #selector(tick))
		// Sans demande explicite, iOS plafonne un `CADisplayLink` à 60 images par seconde.
		link.preferredFrameRateRange = CAFrameRateRange(minimum: 80, maximum: 120, preferred: 120)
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
