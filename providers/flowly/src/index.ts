import { setTimeout } from "node:timers/promises";
import { toLineRef, toRefPart, toVehicleRef, toVehicleTrackingId, type VehicleJourney } from "@bus-tracker/contracts";
import { captureException, initMonitoring } from "@bus-tracker/monitoring";
import { createRedisClient } from "@bus-tracker/redis";

if (process.argv.length < 3) {
	console.error("Usage: flowly <flowly id> <network ref>");
	process.exit(1);
}

console.log("► Connecting to Redis.");
const redis = createRedisClient();
const channel = process.env.REDIS_CHANNEL ?? "journeys";
await redis.connect();
console.log(`► Connected! Journeys will be published into '${channel}'.`);
console.log();

const [, , flowlyId, rawNetworkRef] = process.argv;
const networkRef = rawNetworkRef && toRefPart(rawNetworkRef);

initMonitoring(`processor-flowly:${flowlyId}`);

while (true) {
	if (!redis.isReady) {
		console.warn("✘ Redis is unavailable, skipping cycle.");
		await setTimeout(30_000);
		continue;
	}

	console.log("► Fetching vehicles from Flowly...");

	const response = await fetch(`https://${flowlyId}.flowly.re/Portal/MapDevices.aspx`);
	if (!response.ok) {
		await setTimeout(5000);
		continue;
	}

	const now = Temporal.Now.instant();

	const text = await response.text();
	const textLines = text.split(/\r?\n/g);

	const vehicleMarkers = textLines.flatMap((line) => {
		const sanitizedLine = line.trim();
		return sanitizedLine.startsWith("vehicles.set") ? sanitizedLine : [];
	});

	const vehiclePopups = textLines.flatMap((line) => {
		const sanitizedLine = line.trim();
		return sanitizedLine.startsWith("vehicles.get") ? sanitizedLine : [];
	});

	const extractPosition = (line: string) => {
		const coupleStart = line.slice(line.indexOf("marker([") + 8);
		const latitude = +coupleStart.slice(0, coupleStart.indexOf(","));
		const longitude = +coupleStart.slice(coupleStart.indexOf(",") + 1, coupleStart.indexOf("]"));
		if (Number.isNaN(latitude) || Number.isNaN(longitude)) return;
		return { latitude, longitude };
	};

	const vehicleJourneys = vehiclePopups.flatMap((vehicleInstruction) => {
		const vehicleId = /\( (\w\d+) \)/.exec(vehicleInstruction)?.at(1);
		if (typeof vehicleId === "undefined") return [];

		const positionLine = vehicleMarkers.find((marker) => marker.startsWith(`vehicles.set('${vehicleId}',`));
		const position = extractPosition(positionLine ?? "");
		if (typeof position === "undefined") return [];

		const lineName = /title="Ligne (\w+)"/.exec(vehicleInstruction)?.at(1);
		const lineColors = /style="background-color:#(\w{6});color:#(\w{6})"/.exec(vehicleInstruction)?.slice(1) ?? [];
		const directionId = vehicleInstruction.includes("Aller") ? "OUTBOUND" : "INBOUND";
		const destination = /<i class="far fa-arrow-alt-circle-right mr-1"><\/i>(.+)</g
			.exec(vehicleInstruction)
			?.at(1)
			?.replaceAll("\\", "")
			.replace(/<br.*/, "");

		return {
			id: toVehicleTrackingId(networkRef!, undefined, vehicleId),
			line: {
				ref: toLineRef(networkRef!, lineName ?? "?"),
				number: lineName ?? "?",
				type: "BUS",
				color: lineColors[0]?.toUpperCase() ?? "FFFFFF",
				textColor: lineColors[1]?.toUpperCase() ?? "000000",
			},
			direction: directionId,
			destination,
			position: {
				latitude: position.latitude,
				longitude: position.longitude,
				atStop: false,
				type: "GPS",
				recordedAt: now.toZonedDateTimeISO("Europe/Paris").toString({ timeZoneName: "never" }),
			},
			networkRef: networkRef!,
			vehicleRef: toVehicleRef(networkRef!, undefined, vehicleId),
			updatedAt: now.toString(),
		} satisfies VehicleJourney;
	});

	try {
		await redis.publish(channel, JSON.stringify(vehicleJourneys));
		console.log(`✓ Published ${vehicleJourneys.length} vehicle journeys`);
	} catch (e) {
		console.error("✘ Failed to publish vehicle journeys:", e);
		captureException(e);
	}
	await setTimeout(30_000);
}
