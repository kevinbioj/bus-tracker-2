final class SharedLoads<Key: Hashable, Value: Sendable> {
	private var tasks: [Key: Task<Value, Never>] = [:]

	func value(for key: Key, _ load: @escaping () async -> Value) async -> Value {
		if let task = tasks[key] { return await task.value }
		let task = Task { await load() }
		tasks[key] = task
		defer { tasks[key] = nil }
		return await task.value
	}
}
