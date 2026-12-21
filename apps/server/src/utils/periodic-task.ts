export function schedulePeriodicTask(
	name: string,
	task: () => Promise<unknown>,
	{ intervalMs, firstDelayMs = intervalMs }: { intervalMs: number; firstDelayMs?: number },
) {
	const run = () => {
		task().catch((error) => {
			console.error(`✘ Failed to ${name}:`, error instanceof Error ? error.stack : error);
		});
	};
	setTimeout(() => {
		run();
		setInterval(run, intervalMs).unref();
	}, firstDelayMs).unref();
}
