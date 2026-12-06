import { setTimeout } from "node:timers/promises";
import { toLineRef, toVehicleRef, toVehicleTrackingId, type VehicleJourney } from "@bus-tracker/contracts";
import { initMonitoring } from "@bus-tracker/monitoring";
import { createRedisClient } from "@bus-tracker/redis";
import { match, P } from "ts-pattern";

import { LINES_REFRESH_INTERVAL, POLL_INTERVAL } from "./config.js";
import { getLastUpdate, getLines, getVehicles, type Line } from "./data.js";

initMonitoring("processor-rtm");

console.log("► Connecting to Redis.");
const redis = createRedisClient();
const channel = process.env.REDIS_CHANNEL ?? "journeys";
await redis.connect();
console.log(`► Connected! Journeys will be published into '${channel}'.`);
console.log();

let lines: Line[] = [];
let linesUpdatedAt: number | undefined;
let lastUpdate: number | undefined;

while (true) {
	const then = Date.now();
	await tick();
	await setTimeout(Math.max(0, POLL_INTERVAL - (Date.now() - then)));
}

async function tick() {
	if (linesUpdatedAt === undefined || Date.now() - linesUpdatedAt > LINES_REFRESH_INTERVAL) {
		console.log("► Updating lines list.");

		try {
			lines = await getLines();
			linesUpdatedAt = Date.now();
			console.log(`✓ Updated list with ${lines.length} lines!`);
		} catch (e) {
			console.error("✘ Failed to update lines list!", e);
			if (lines.length === 0) return;
		}
	}

	if (!redis.isReady) {
		console.warn("✘ Redis is unavailable, skipping cycle!");
		return;
	}

	let currentUpdate: number;
	try {
		currentUpdate = await getLastUpdate();
	} catch (e) {
		console.error("✘ Failed to fetch last update!", e);
		return;
	}

	if (currentUpdate === lastUpdate) return;

	const then = Date.now();
	const recordedAt = Temporal.Instant.fromEpochMilliseconds(currentUpdate)
		.toZonedDateTimeISO("UTC")
		.toPlainDateTime()
		.toZonedDateTime("Europe/Paris");
	console.log(
		`► New data recorded at ${recordedAt.toPlainTime().toString({ smallestUnit: "second" })}, fetching vehicles list.`,
	);

	try {
		const vehicles = await getVehicles(lines.map(({ LineId }) => LineId));

		const vehicleJourneys: VehicleJourney[] = vehicles.map((vehicle) => {
			const lineRef = vehicle.Line.split(":")[2];
			const [operatorRef, , vehicleRef] = vehicle.Id.split(":");

			const line = lines.find((l) => l.LineId === vehicle.Line);

			// Culot complet
			const destination = line?.LineName.split(" - ")[vehicle.Direction === "1" ? 1 : 0];

			return {
				id: toVehicleTrackingId("RTM", operatorRef, String(vehicleRef)),
				line: {
					ref: toLineRef("RTM", String(lineRef)),
					number: line?.LineNumber ?? "?",
					type: match(line?.Color)
						.with("Metro", () => "SUBWAY" as const)
						.with("Tramway", () => "TRAMWAY" as const)
						.with(P.union("Bus", "DayEveningBus", "SchoolBus", "NightBus"), () => "BUS" as const)
						.with("Ferry", () => "FERRY" as const)
						.otherwise(() => "UNKNOWN" as const),
					color: line?.Color.slice(1),
					textColor: "FFFFFF",
				},
				direction: vehicle.Direction === "1" ? "OUTBOUND" : "INBOUND",
				destination,
				position: {
					latitude: vehicle.Latitude,
					longitude: vehicle.Longitude,
					atStop: false,
					type: "GPS",
					recordedAt: recordedAt.toString({ timeZoneName: "never" }),
				},
				networkRef: "RTM",
				operatorRef,
				vehicleRef: toVehicleRef("RTM", operatorRef, String(+vehicleRef!.slice(3))),
				updatedAt: recordedAt.toInstant().toString(),
			};
		});

		await redis.publish(channel, JSON.stringify(vehicleJourneys));
		lastUpdate = currentUpdate;

		console.log(`✓ Published ${vehicleJourneys.length} vehicles in ${Date.now() - then}ms!`);
	} catch (e) {
		console.error("✘ Failed to fetch vehicles!", e);
	}
}
