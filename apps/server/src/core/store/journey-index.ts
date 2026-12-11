import type { DisposeableVehicleJourney } from "../../types/disposeable-vehicle-journey.js";

const CELLS_PER_DEGREE = 10;
const LAT_OFFSET = 90 * CELLS_PER_DEGREE;
const LON_OFFSET = 180 * CELLS_PER_DEGREE;
const LON_SPAN = 2 * LON_OFFSET + 1;

type Entry = { cell: number; lineId: number | undefined; networkId: number };

export type JourneyIndexQuery = {
	swLat: number;
	swLon: number;
	neLat: number;
	neLon: number;
	lineIds?: number[];
	networkIds?: number[];
};

const entries = new Map<string, Entry>();
const byCell = new Map<number, Set<string>>();
const byLine = new Map<number, Set<string>>();
const byNetwork = new Map<number, Set<string>>();

function latIndexOf(latitude: number) {
	return Math.min(Math.max(Math.floor(latitude * CELLS_PER_DEGREE), -LAT_OFFSET), LAT_OFFSET);
}

function lonIndexOf(longitude: number) {
	return Math.min(Math.max(Math.floor(longitude * CELLS_PER_DEGREE), -LON_OFFSET), LON_OFFSET);
}

function cellOf(latIndex: number, lonIndex: number) {
	return (latIndex + LAT_OFFSET) * LON_SPAN + (lonIndex + LON_OFFSET);
}

function addTo<K>(index: Map<K, Set<string>>, key: K, journeyId: string) {
	let ids = index.get(key);
	if (ids === undefined) {
		ids = new Set();
		index.set(key, ids);
	}
	ids.add(journeyId);
}

function removeFrom<K>(index: Map<K, Set<string>>, key: K, journeyId: string) {
	const ids = index.get(key);
	if (ids === undefined) return;
	ids.delete(journeyId);
	if (ids.size === 0) index.delete(key);
}

export function indexJourney(journey: DisposeableVehicleJourney) {
	const cell = cellOf(latIndexOf(journey.position.latitude), lonIndexOf(journey.position.longitude));
	const known = entries.get(journey.id);
	if (known !== undefined) {
		if (known.cell === cell && known.lineId === journey.lineId && known.networkId === journey.networkId) return;
		unindexJourney(journey.id);
	}

	entries.set(journey.id, { cell, lineId: journey.lineId, networkId: journey.networkId });
	addTo(byCell, cell, journey.id);
	if (journey.lineId !== undefined) addTo(byLine, journey.lineId, journey.id);
	addTo(byNetwork, journey.networkId, journey.id);
}

export function unindexJourney(journeyId: string) {
	const entry = entries.get(journeyId);
	if (entry === undefined) return;
	entries.delete(journeyId);
	removeFrom(byCell, entry.cell, journeyId);
	if (entry.lineId !== undefined) removeFrom(byLine, entry.lineId, journeyId);
	removeFrom(byNetwork, entry.networkId, journeyId);
}

function* idsOf<K>(index: Map<K, Set<string>>, keys: K[]) {
	for (const key of keys) {
		const ids = index.get(key);
		if (ids !== undefined) yield* ids;
	}
}

function idsInBounds({ swLat, swLon, neLat, neLon }: JourneyIndexQuery): Iterable<string> {
	const minLat = latIndexOf(swLat);
	const maxLat = latIndexOf(neLat);
	const minLon = lonIndexOf(swLon);
	const maxLon = lonIndexOf(neLon);
	if (minLat > maxLat || minLon > maxLon) return [];
	if ((maxLat - minLat + 1) * (maxLon - minLon + 1) > byCell.size) return entries.keys();

	const ids: string[] = [];
	for (let lat = minLat; lat <= maxLat; lat++) {
		for (let lon = minLon; lon <= maxLon; lon++) {
			const cellIds = byCell.get(cellOf(lat, lon));
			if (cellIds !== undefined) for (const id of cellIds) ids.push(id);
		}
	}
	return ids;
}

export function findCandidateJourneyIds(query: JourneyIndexQuery): Iterable<string> {
	if (query.lineIds !== undefined) return idsOf(byLine, query.lineIds);
	if (query.networkIds !== undefined) return idsOf(byNetwork, query.networkIds);
	return idsInBounds(query);
}
