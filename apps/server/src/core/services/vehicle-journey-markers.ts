import {
	getVehicleJourneyPositionType,
	type VehicleJourneyMarker,
	type VehicleJourneyPositionType,
} from "@bus-tracker/contracts";
import { inArray } from "drizzle-orm";

import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { linesTable } from "../database/schema.js";
import type { DisposeableVehicleJourney } from "../journey.js";
import { getJourney, isInView, type JourneyView, journeysInView } from "../store/journey-store.js";

export type MarkersFilter = JourneyView & {
	positionTypes?: VehicleJourneyPositionType[];
	excludeScheduled?: boolean;
	/** Absent ou vide : tous les pays. */
	countryCodes?: string[];
	/** Course montrée quel que soit le filtre : celle que le client a sélectionnée. */
	includeMarker?: string;
};

type MarkerLineStyle = { number: string; color: string | null; textColor: string | null };

const positionTypes = new WeakMap<DisposeableVehicleJourney, VehicleJourneyPositionType>();

function positionTypeOf(journey: DisposeableVehicleJourney) {
	let positionType = positionTypes.get(journey);
	if (positionType === undefined) {
		positionType = getVehicleJourneyPositionType(journey);
		positionTypes.set(journey, positionType);
	}
	return positionType;
}

function matchesFilters(journey: DisposeableVehicleJourney, filter: MarkersFilter) {
	const { countryCodes } = filter;
	if (countryCodes !== undefined && countryCodes.length > 0 && !countryCodes.includes(journey.countryCode))
		return false;
	if (filter.positionTypes !== undefined) return filter.positionTypes.includes(positionTypeOf(journey));
	return !filter.excludeScheduled || positionTypeOf(journey) !== "SCHEDULED";
}

export function isMarkerVisible(journey: DisposeableVehicleJourney, filter: MarkersFilter) {
	return journey.id === filter.includeMarker || (isInView(journey, filter) && matchesFilters(journey, filter));
}

export function visibleJourneys(filter: MarkersFilter) {
	const visible = journeysInView(filter)
		.filter((journey) => matchesFilters(journey, filter))
		.toArray();
	const included = filter.includeMarker !== undefined ? getJourney(filter.includeMarker) : undefined;
	if (included !== undefined && !visible.includes(included)) visible.push(included);
	return visible;
}

export function toMarker(journey: DisposeableVehicleJourney, line: MarkerLineStyle | undefined): VehicleJourneyMarker {
	const { latitude, longitude, bearing, type } = journey.position;
	return {
		id: journey.id,
		lineNumber: line?.number,
		vehicleNumber: journey.vehicle?.number,
		color: line?.textColor ? `#${line.textColor}` : undefined,
		fillColor: line?.color ? `#${line.color}` : undefined,
		position: { latitude, longitude, bearing, type },
	};
}

const lineStyles = useCache<MarkerLineStyle>(60_000);

export async function loadLineStyles(lineIds: Iterable<number>) {
	const styles = new Map<number, MarkerLineStyle>();
	const missingIds: number[] = [];

	for (const lineId of new Set(lineIds)) {
		const style = lineStyles.get(String(lineId));
		if (style !== undefined) styles.set(lineId, style);
		else missingIds.push(lineId);
	}

	if (missingIds.length > 0) {
		const lines = await database
			.select({
				id: linesTable.id,
				number: linesTable.number,
				color: linesTable.color,
				textColor: linesTable.textColor,
			})
			.from(linesTable)
			.where(inArray(linesTable.id, missingIds));

		for (const { id, ...style } of lines) {
			lineStyles.set(String(id), style);
			styles.set(id, style);
		}
	}

	return styles;
}

export async function findMarkers(filter: MarkersFilter) {
	const journeys = visibleJourneys(filter);
	const styles = await loadLineStyles(journeys.flatMap((journey) => journey.lineId ?? []));
	return journeys.map((journey) =>
		toMarker(journey, journey.lineId !== undefined ? styles.get(journey.lineId) : undefined),
	);
}
