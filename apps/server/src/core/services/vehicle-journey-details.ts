import type { VehicleJourneyCall } from "@bus-tracker/contracts";
import { eq } from "drizzle-orm";
import { database } from "../database/database.js";
import { vehiclesTable } from "../database/schema.js";
import { type DisposeableVehicleJourney, directionIdOf } from "../journey.js";
import { findGirouette } from "./girouette-service.js";
import { findStopCodes } from "./stop-area-service.js";

/** Les providers ne joignent pas le code des arrêts aux dessertes. Sans Redis, la fiche s'en passe. */
async function withStopCodes({ calls, passedCalls }: DisposeableVehicleJourney) {
	const stopRefs = [...(passedCalls ?? []), ...(calls ?? [])].map((call) => call.stopRef);
	const codes = await findStopCodes(stopRefs).catch(() => new Map<string, string>());
	const withCode = (call: VehicleJourneyCall) => ({ ...call, stopCode: codes.get(call.stopRef) });
	return { calls: calls?.map(withCode), passedCalls: passedCalls?.map(withCode) };
}

export async function buildJourneyDetails(journey: DisposeableVehicleJourney) {
	const vehicle = journey.vehicle?.id
		? (
				await database
					.select({
						type: vehiclesTable.type,
						designation: vehiclesTable.designation,
						airConditioning: vehiclesTable.airConditioning,
						usbPorts: vehiclesTable.usbPorts,
					})
					.from(vehiclesTable)
					.where(eq(vehiclesTable.id, journey.vehicle.id))
			).at(0)
		: undefined;

	const girouette = await findGirouette({
		networkId: journey.networkId,
		lineId: journey.lineId,
		directionId: directionIdOf(journey.direction),
		destination: journey.destination ?? journey.calls?.findLast((call) => call.callStatus !== "SKIPPED")?.stopName,
	});

	// La référence du tracé abandonné reste interne : les deux tracés de la course sont servis
	// ensemble par `/vehicle-journeys/:id/paths`, le client n'a pas à la connaître.
	const { cancelledPathRef, ...exposedJourney } = journey;

	return {
		...exposedJourney,
		...(await withStopCodes(journey)),
		vehicle: journey.vehicle
			? {
					...journey.vehicle,
					type: vehicle?.type ?? undefined,
					designation: vehicle?.designation ?? undefined,
					airConditioning: vehicle?.airConditioning ?? undefined,
					usbPorts: vehicle?.usbPorts ?? undefined,
				}
			: undefined,
		girouette: girouette?.data,
	};
}

export type JourneyDetails = Awaited<ReturnType<typeof buildJourneyDetails>>;
