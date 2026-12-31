import { Worker } from "node:worker_threads";
import { serve } from "@hono/node-server";
import { WebSocketServer } from "ws";

import { createApp } from "./app.js";
import { closeRealtimeConnections } from "./controllers/realtime.js";
import { migrateDatabase } from "./core/database/migrate.js";
import { startDataSourceSync } from "./core/services/data-source-service.js";
import { startJourneyActivityPartitionMaintenance } from "./core/services/journey-activity-partition-service.js";
import { startLineDestinationCleanup } from "./core/services/line-destination-service.js";
import { startLiveActivityPushes } from "./core/services/live-activity-service.js";
import { startStopAreaInvalidation } from "./core/services/stop-area-service.js";
import { startVehicleReportCleanup } from "./core/services/vehicle-report-service.js";
import { storeJourneys, withdrawJourneys } from "./core/store/journey-store.js";
import { shutdownMcpAnalytics } from "./mcp/analytics.js";
import { port } from "./options.js";
import type { VehicleWorkerBatch } from "./vehicle-handling/vehicle-worker.js";

console.log(`,-----.                  ,--------.                   ,--.                           ,---.                                       
|  |) /_ ,--.,--. ,---.  '--.  .--',--.--.,--,--.,---.|  |,-. ,---. ,--.--. ,-----. '   .-' ,---. ,--.--.,--.  ,--.,---. ,--.--. 
|  .-.  \\|  ||  |(  .-'     |  |   |  .--' ,-.  | .--'|     /| .-. :|  .--' '-----' \`.  \`-.| .-. :|  .--' \\  \`'  /| .-. :|  .--' 
|  '--' /'  ''  '.-'  \`)    |  |   |  |  \\ '-'  \\ \`--.|  \\  \\   --.|   |            .-'    \\   --.|  |     \\    / \\   --.|  |    
\`------'  \`----' \`----'     \`--'   \`--'   \`--\`--'\`---'\`--'\`--'\`----'\`--'            \`-----' \`----'\`--'      \`--'   \`----'\`--'    \n`);

console.log("► Running database migrations.");
await migrateDatabase();
await startVehicleReportCleanup();
await startLineDestinationCleanup();
await startJourneyActivityPartitionMaintenance();
startLiveActivityPushes();

function startVehicleWorker() {
	console.log("► Starting vehicle worker.");

	// Le worker est un point d'entrée à part de l'exécutable compilé : son chemin part de celui-ci.
	const worker = new Worker(new URL("./vehicle-handling/vehicle-worker.js", import.meta.url));
	worker.on("message", ({ journeys, withdrawnJourneyIds }: VehicleWorkerBatch) => {
		storeJourneys(journeys);
		withdrawJourneys(withdrawnJourneyIds);
	});
	worker.on("error", (error) => {
		console.error("✘ Worker has encountered an error:", error instanceof Error ? error.stack : error);
		console.warn("⚠ Worker crashed! Restarting in 5 seconds.");
		setTimeout(() => {
			worker.terminate();
			startVehicleWorker();
		}, 5000);
	});
}

startVehicleWorker();

for (const [name, start] of [
	["data sources", startDataSourceSync],
	["stop areas invalidation", startStopAreaInvalidation],
] as const) {
	start()
		.then(() => console.log(`► Subscribed to the ${name} channel.`))
		.catch((error) => console.error(`✘ Failed to subscribe to the ${name} channel:`, error));
}

console.log("► Listening on port %d.\n", port);
serve({
	fetch: createApp().fetch,
	port,
	websocket: {
		server: new WebSocketServer({
			noServer: true,
			maxPayload: 16 * 1024,
			perMessageDeflate: { serverMaxWindowBits: 13, zlibDeflateOptions: { level: 3, memLevel: 7 } },
		}),
	},
});

process.once("SIGTERM", async () => {
	closeRealtimeConnections();
	await Promise.allSettled([shutdownMcpAnalytics(), new Promise((resolve) => setTimeout(resolve, 500))]);
	process.exit(0);
});
