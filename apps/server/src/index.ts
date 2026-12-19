import { Worker } from "node:worker_threads";
import { DATA_SOURCES_CHANNEL, STOP_AREAS_INVALIDATION_CHANNEL } from "@bus-tracker/contracts";
import { createRedisClient } from "@bus-tracker/redis";
import { serve } from "@hono/node-server";
import { WebSocketServer } from "ws";

import { migrateDatabase } from "./core/database/migrate.js";
import { redis } from "./core/redis.js";
import { parseDataSourceManifests, upsertDataSources } from "./core/services/data-source-service.js";
import {
	ensureJourneyActivityPartitions,
	startJourneyActivityPartitionService,
} from "./core/services/journey-activity-partition-service.js";
import {
	startLineDestinationCleanupService,
	sweepExpiredLineDestinations,
} from "./core/services/line-destination-service.js";
import { invalidateStopAreaCaches, onStopAreasInvalidated } from "./core/services/stop-board-service.js";
import { startStopDeparturesService } from "./core/services/stop-departures-service.js";
import { markStopSearchIndexStale } from "./core/services/stop-search-service.js";
import {
	startVehicleReportCleanupService,
	sweepExpiredVehicleReports,
} from "./core/services/vehicle-report-cleanup-service.js";
import { storeJourneys, withdrawJourneys } from "./core/store/journey-store.js";
import { port } from "./options.js";
import { hono } from "./server.js";
import type { DisposeableVehicleJourney } from "./types/disposeable-vehicle-journey.js";

import "./controllers/admin/index.js";
import "./controllers/announcements.js";
import "./controllers/data-sources.js";
import "./controllers/editors.js";
import "./controllers/girouettes.js";
import "./controllers/journey-activities.js";
import "./controllers/lines.js";
import "./controllers/network-notes.js";
import "./controllers/networks.js";
import "./controllers/page-head.js";
import "./controllers/ping.js";
import { closeRealtimeConnections } from "./controllers/realtime.js";
import "./controllers/regions.js";
import "./controllers/sitemap.js";
import "./controllers/stops.js";
import "./controllers/vehicle-journeys.js";
import "./controllers/vehicles.js";
import { shutdownMcpAnalytics } from "./mcp/analytics.js";
import "./mcp/index.js";

console.log(`,-----.                  ,--------.                   ,--.                           ,---.                                       
|  |) /_ ,--.,--. ,---.  '--.  .--',--.--.,--,--.,---.|  |,-. ,---. ,--.--. ,-----. '   .-' ,---. ,--.--.,--.  ,--.,---. ,--.--. 
|  .-.  \\|  ||  |(  .-'     |  |   |  .--' ,-.  | .--'|     /| .-. :|  .--' '-----' \`.  \`-.| .-. :|  .--' \\  \`'  /| .-. :|  .--' 
|  '--' /'  ''  '.-'  \`)    |  |   |  |  \\ '-'  \\ \`--.|  \\  \\   --.|   |            .-'    \\   --.|  |     \\    / \\   --.|  |    
\`------'  \`----' \`----'     \`--'   \`--'   \`--\`--'\`---'\`--'\`--'\`----'\`--'            \`-----' \`----'\`--'      \`--'   \`----'\`--'    \n`);

console.log("► Running database migrations.");
await migrateDatabase();
await sweepExpiredVehicleReports();
startVehicleReportCleanupService();
await sweepExpiredLineDestinations();
startLineDestinationCleanupService();
await ensureJourneyActivityPartitions();
startJourneyActivityPartitionService();

let worker: Worker;

function startVehicleWorker() {
	console.log("► Starting vehicle worker.");

	const workerPath = new URL("./vehicle-handling/vehicle-worker.js", import.meta.url);
	worker = new Worker(workerPath);
	worker.on(
		"message",
		({ journeys, withdrawnJourneyIds }: { journeys: DisposeableVehicleJourney[]; withdrawnJourneyIds: string[] }) => {
			storeJourneys(journeys);
			withdrawJourneys(withdrawnJourneyIds);
		},
	);

	worker.on("error", (error) => {
		console.error("✘ Worker has encountered an error:", error instanceof Error ? error.stack : error);
		console.warn("⚠ Worker crashed! Restarting in 5 seconds.");
		setTimeout(() => {
			worker.terminate();
			worker = startVehicleWorker();
		}, 5000);
	});

	return worker;
}

startVehicleWorker();

// La connexion à Redis est établie en arrière-plan : l'API reste disponible pendant une coupure.
console.log("► Connecting to Redis.");
redis.connect().catch((error) => {
	console.error("✘ Failed to connect to Redis:", error);
});

// Les providers annoncent périodiquement les flux qu'ils consomment : on les persiste pour la
// page d'attributions. Le volume est marginal, inutile de passer par le worker véhicules.
// Après une reconnexion, node-redis rétablit lui-même l'abonnement.
const dataSourcesSubscriber = createRedisClient({ name: "data sources subscriber" });
dataSourcesSubscriber
	.connect()
	.then(() =>
		dataSourcesSubscriber.subscribe(DATA_SOURCES_CHANNEL, (message) => {
			try {
				const manifests = parseDataSourceManifests(JSON.parse(message));
				if (manifests.length === 0) return;
				void upsertDataSources(manifests).catch((error) => {
					console.error("✘ Failed to persist data sources:", error);
				});
			} catch (error) {
				console.error("✘ Failed to handle a data sources message:", error);
			}
		}),
	)
	// Même connexion : un abonné Redis peut écouter plusieurs canaux.
	.then(() =>
		dataSourcesSubscriber.subscribe(STOP_AREAS_INVALIDATION_CHANNEL, (message) =>
			invalidateStopAreaCaches(parseStopAreasInvalidation(message)),
		),
	)
	.then(() => console.log("► Subscribed to the data sources and stop areas invalidation channels."))
	.catch((error) => {
		console.error("✘ Failed to subscribe to the data sources channel:", error);
	});

/** Source désignée par un message d'invalidation ; illisible, toutes les sources sont invalidées. */
function parseStopAreasInvalidation(message: string) {
	try {
		const { providerId, sourceId } = JSON.parse(message);
		if (typeof providerId === "string" && typeof sourceId === "string") return { providerId, sourceId };
	} catch {}
	return undefined;
}

onStopAreasInvalidated(markStopSearchIndexStale);

startStopDeparturesService().catch((error) => {
	console.error("✘ Failed to start the stop departures service:", error);
});

console.log("► Listening on port %d.\n", port);
serve({
	fetch: hono.fetch,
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
