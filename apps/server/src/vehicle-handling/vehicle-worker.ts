import { parentPort } from "node:worker_threads";
import {
	VEHICLE_JOURNEYS_CHANNEL,
	type VehicleJourney,
	vehicleJourneySchema,
	WITHDRAWN_JOURNEYS_CHANNEL,
	withdrawnJourneysSchema,
} from "@bus-tracker/contracts";
import { ArkErrors } from "arktype";

import type { DisposeableVehicleJourney } from "../core/journey.js";
import { subscribe } from "../core/redis.js";
import { handleVehicleBatch, keepLatestJourneys } from "./handle-vehicle-batch.js";

export type VehicleWorkerBatch = { journeys: DisposeableVehicleJourney[]; withdrawnJourneyIds: string[] };

const MAX_QUEUED_BYTES = 64 * 1024 * 1024;
const DROP_WARNING_INTERVAL_MS = 60_000;

async function start() {
	console.log("► [Worker] Subscribing to journeys channel.");
	let processingPromise: Promise<void> | null = null;
	const messageQueue: { channel: string; message: string }[] = [];
	let queuedBytes = 0;
	let droppedMessages = 0;
	let lastDropWarningAt = 0;

	const processQueue = async () => {
		while (messageQueue.length > 0) {
			const messages = messageQueue.splice(0);
			queuedBytes = 0;
			let didWarn = false;
			const entries: (VehicleJourney | string)[] = [];
			const now = Temporal.Now.instant();
			const nowIso = now.toString();

			for (const { channel, message } of messages) {
				try {
					const payload = JSON.parse(message);
					if (channel === WITHDRAWN_JOURNEYS_CHANNEL) {
						const withdrawnJourneyIds = withdrawnJourneysSchema(payload);
						if (withdrawnJourneyIds instanceof ArkErrors) {
							console.warn(
								"⚠ [Worker] Rejected a malformed withdrawn journeys message:",
								withdrawnJourneyIds.toString(),
							);
							continue;
						}
						entries.push(...withdrawnJourneyIds);
						continue;
					}
					if (!Array.isArray(payload)) continue;
					for (const entry of payload) {
						const result = vehicleJourneySchema(entry);
						if (result instanceof ArkErrors) {
							if (!didWarn) {
								console.warn(`⚠ [Worker] Rejected object(s) from journeys channel, sample:`, entry);
								console.error(result.toString());
								didWarn = true;
							}
							continue;
						}
						if (Temporal.Instant.compare(result.position.recordedAt, now) > 0) result.position.recordedAt = nowIso;
						if (Temporal.Instant.compare(result.updatedAt, now) > 0) result.updatedAt = nowIso;
						entries.push(result);
					}
				} catch (error) {
					console.error("✘ [Worker] An error occurred while parsing batch:", error);
				}
			}

			const { journeys, withdrawnJourneyIds } = keepLatestJourneys(entries);
			if (journeys.length > 0 || withdrawnJourneyIds.length > 0) {
				const processedJourneys = journeys.length > 0 ? await handleVehicleBatch(journeys) : [];
				parentPort?.postMessage({ journeys: processedJourneys, withdrawnJourneyIds } satisfies VehicleWorkerBatch);
			}
		}
	};

	const enqueue = (channel: string, message: string) => {
		messageQueue.push({ channel, message });
		queuedBytes += message.length;

		while (queuedBytes > MAX_QUEUED_BYTES && messageQueue.length > 1) {
			queuedBytes -= messageQueue.shift()!.message.length;
			droppedMessages += 1;
		}

		if (droppedMessages > 0 && Date.now() - lastDropWarningAt > DROP_WARNING_INTERVAL_MS) {
			console.warn(`⚠ [Worker] Journeys queue is full, dropped ${droppedMessages} oldest message(s).`);
			droppedMessages = 0;
			lastDropWarningAt = Date.now();
		}

		if (processingPromise !== null) return;

		processingPromise = processQueue()
			.catch((error) => {
				console.error("✘ [Worker] A worker-related error occurred while processing batch:", error);
			})
			.finally(() => {
				processingPromise = null;
			});
	};

	for (const channel of [VEHICLE_JOURNEYS_CHANNEL, WITHDRAWN_JOURNEYS_CHANNEL]) {
		await subscribe(channel, (message) => enqueue(channel, message));
	}
}

start().catch((error) => {
	console.error("✘ An error occurred while starting thread:", error);
	throw error;
});
