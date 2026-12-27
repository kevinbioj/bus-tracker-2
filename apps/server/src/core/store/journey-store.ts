import { createStringPool } from "../../utils/string-pool.js";
import { useCache } from "../../utils/use-cache.js";
import { type DisposeableVehicleJourney, effectiveTime } from "../journey.js";
import { passedCallsOf } from "./passed-calls.js";

const journeys = new Map<string, DisposeableVehicleJourney>();

const CELLS_PER_DEGREE = 10;
const LAT_OFFSET = 90 * CELLS_PER_DEGREE;
const LON_OFFSET = 180 * CELLS_PER_DEGREE;
const LON_SPAN = 2 * LON_OFFSET + 1;

type IndexEntry = { cell: number; lineId: number | undefined; networkId: number; vehicleId: number | undefined };

const entries = new Map<string, IndexEntry>();
const byCell = new Map<number, Set<string>>();
const byLine = new Map<number, Set<string>>();
const byNetwork = new Map<number, Set<string>>();
const byVehicle = new Map<number, Set<string>>();

const latIndexOf = (latitude: number) =>
	Math.min(Math.max(Math.floor(latitude * CELLS_PER_DEGREE), -LAT_OFFSET), LAT_OFFSET);

const lonIndexOf = (longitude: number) =>
	Math.min(Math.max(Math.floor(longitude * CELLS_PER_DEGREE), -LON_OFFSET), LON_OFFSET);

const cellOf = (latIndex: number, lonIndex: number) => (latIndex + LAT_OFFSET) * LON_SPAN + (lonIndex + LON_OFFSET);

function addTo<K>(index: Map<K, Set<string>>, key: K | undefined, journeyId: string) {
	if (key === undefined) return;
	let ids = index.get(key);
	if (ids === undefined) {
		ids = new Set();
		index.set(key, ids);
	}
	ids.add(journeyId);
}

function removeFrom<K>(index: Map<K, Set<string>>, key: K | undefined, journeyId: string) {
	if (key === undefined) return;
	const ids = index.get(key);
	if (ids === undefined) return;
	ids.delete(journeyId);
	if (ids.size === 0) index.delete(key);
}

function unindex(journeyId: string) {
	const entry = entries.get(journeyId);
	if (entry === undefined) return;
	entries.delete(journeyId);
	removeFrom(byCell, entry.cell, journeyId);
	removeFrom(byLine, entry.lineId, journeyId);
	removeFrom(byNetwork, entry.networkId, journeyId);
	removeFrom(byVehicle, entry.vehicleId, journeyId);
}

function index(journey: DisposeableVehicleJourney) {
	const entry: IndexEntry = {
		cell: cellOf(latIndexOf(journey.position.latitude), lonIndexOf(journey.position.longitude)),
		lineId: journey.lineId,
		networkId: journey.networkId,
		vehicleId: journey.vehicle?.id,
	};
	const known = entries.get(journey.id);
	if (
		known !== undefined &&
		known.cell === entry.cell &&
		known.lineId === entry.lineId &&
		known.networkId === entry.networkId &&
		known.vehicleId === entry.vehicleId
	) {
		return;
	}

	unindex(journey.id);
	entries.set(journey.id, entry);
	addTo(byCell, entry.cell, journey.id);
	addTo(byLine, entry.lineId, journey.id);
	addTo(byNetwork, entry.networkId, journey.id);
	addTo(byVehicle, entry.vehicleId, journey.id);
}

function remove(journeyId: string) {
	journeys.delete(journeyId);
	unindex(journeyId);
}

function* journeysOf<K>(index: Map<K, Set<string>>, keys: K[]) {
	for (const key of keys) {
		for (const journeyId of index.get(key) ?? []) yield journeys.get(journeyId)!;
	}
}

type JourneysChangedListener = (journeyIds: string[]) => void;

const journeysChangedListeners = new Set<JourneysChangedListener>();

export function onJourneysChanged(listener: JourneysChangedListener) {
	journeysChangedListeners.add(listener);
	return () => journeysChangedListeners.delete(listener);
}

function notifyJourneysChanged(journeyIds: string[]) {
	if (journeyIds.length === 0) return;
	for (const listener of journeysChangedListeners) listener(journeyIds);
}

const strings = createStringPool();

/**
 * Range les courses reçues du worker. Le clone structuré qui les transporte recrée chacune de leurs
 * chaînes : celles qui se répètent d'une course à l'autre (arrêts, destinations, statuts) sont
 * ramenées à une instance partagée avant d'être conservées.
 */
export function storeJourneys(received: DisposeableVehicleJourney[]) {
	for (const journey of received) {
		journey.countryCode = strings.intern(journey.countryCode);
		journey.direction = strings.intern(journey.direction);
		journey.destination = strings.intern(journey.destination);
		journey.serviceDate = strings.intern(journey.serviceDate);
		journey.missionCode = strings.intern(journey.missionCode);
		journey.voitureNumber = strings.intern(journey.voitureNumber);
		journey.position.type = strings.intern(journey.position.type);
		for (const call of journey.calls ?? []) {
			call.stopRef = strings.intern(call.stopRef);
			call.stopName = strings.intern(call.stopName);
			call.platformName = strings.intern(call.platformName);
			call.callStatus = strings.intern(call.callStatus);
		}
		journey.passedCalls = passedCallsOf(journeys.get(journey.id), journey);
		journeys.set(journey.id, journey);
		index(journey);
		recordLineSighting(journey);
	}
	notifyJourneysChanged(received.map((journey) => journey.id));
}

export function withdrawJourneys(journeyIds: string[]) {
	const withdrawnJourneyIds: string[] = [];
	for (const journeyId of journeyIds) {
		const journey = journeys.get(journeyId);
		if (journey === undefined || journey.position.type === "GPS") continue;
		remove(journeyId);
		withdrawnJourneyIds.push(journeyId);
	}
	notifyJourneysChanged(withdrawnJourneyIds);
}

function isOutdated(journey: DisposeableVehicleJourney, now: Temporal.Instant) {
	if (journey.position.type !== "GPS") return now.since(journey.updatedAt).total("minutes") >= 2;
	const lastCall = journey.calls?.at(-1);
	return (
		(lastCall === undefined || now.since(effectiveTime(lastCall)).total("minutes") >= 5) &&
		now.since(journey.position.recordedAt).total("minutes") >= 10
	);
}

setInterval(() => {
	const now = Temporal.Now.instant();
	const sweptJourneyIds: string[] = [];
	for (const journey of journeys.values()) {
		if (!isOutdated(journey, now)) continue;
		remove(journey.id);
		sweptJourneyIds.push(journey.id);
	}
	notifyJourneysChanged(sweptJourneyIds);
	console.log("► Swept %d outdated vehicle journeys.", sweptJourneyIds.length);
}, 60_000).unref();

export const getJourney = (journeyId: string) => journeys.get(journeyId);

export const allJourneys = () => journeys.values();

export const journeysOfLine = (lineId: number) => [...journeysOf(byLine, [lineId])];

export const journeysOfNetwork = (networkId: number) => [...journeysOf(byNetwork, [networkId])];

/**
 * Course du véhicule. Un véhicule publié sous deux clés à la fois (le temps qu'une source bascule de
 * l'une à l'autre) est rattaché à sa position la plus récente.
 */
export function journeyOfVehicle(vehicleId: number) {
	let latest: DisposeableVehicleJourney | undefined;
	for (const journey of journeysOf(byVehicle, [vehicleId])) {
		if (latest === undefined || Date.parse(journey.position.recordedAt) > Date.parse(latest.position.recordedAt)) {
			latest = journey;
		}
	}
	return latest;
}

export type JourneyView = {
	swLat: number;
	swLon: number;
	neLat: number;
	neLon: number;
	lineIds?: number[];
	networkIds?: number[];
};

export function isInView(journey: DisposeableVehicleJourney, view: JourneyView) {
	if (view.lineIds !== undefined) return journey.lineId !== undefined && view.lineIds.includes(journey.lineId);
	if (view.networkIds !== undefined) return view.networkIds.includes(journey.networkId);
	const { latitude, longitude } = journey.position;
	return view.swLat <= latitude && latitude <= view.neLat && view.swLon <= longitude && longitude <= view.neLon;
}

function* candidatesOf(view: JourneyView): Generator<DisposeableVehicleJourney> {
	if (view.lineIds !== undefined) return yield* journeysOf(byLine, view.lineIds);
	if (view.networkIds !== undefined) return yield* journeysOf(byNetwork, view.networkIds);

	const minLat = latIndexOf(view.swLat);
	const maxLat = latIndexOf(view.neLat);
	const minLon = lonIndexOf(view.swLon);
	const maxLon = lonIndexOf(view.neLon);
	if (minLat > maxLat || minLon > maxLon) return;
	if ((maxLat - minLat + 1) * (maxLon - minLon + 1) > byCell.size) return yield* journeys.values();

	for (let lat = minLat; lat <= maxLat; lat++) {
		for (let lon = minLon; lon <= maxLon; lon++) {
			for (const journeyId of byCell.get(cellOf(lat, lon)) ?? []) yield journeys.get(journeyId)!;
		}
	}
}

export function journeysInView(view: JourneyView) {
	return candidatesOf(view).filter((journey) => isInView(journey, view));
}

/**
 * Délai pendant lequel un véhicule reste en ligne sur la dernière ligne où il a été vu, y compris s'il
 * circule depuis sans ligne (haut-le-pied, ligne inconnue) ou n'est plus publié.
 */
export const ONLINE_SIGHTING_MAX_AGE_MS = 10 * 60_000;

const lineSightings = useCache<{ lineId: number; recordedAtMs: number }>(ONLINE_SIGHTING_MAX_AGE_MS);

function recordLineSighting(journey: DisposeableVehicleJourney) {
	const vehicleId = journey.vehicle?.id;
	if (vehicleId === undefined || journey.lineId === undefined) return;

	const recordedAtMs = Date.parse(journey.position.recordedAt);
	const known = lineSightings.get(String(vehicleId));
	if (known === undefined || recordedAtMs >= known.recordedAtMs) {
		lineSightings.set(String(vehicleId), { lineId: journey.lineId, recordedAtMs });
	}
}

export function findOnlineLineId(vehicleId: number) {
	const sighting = lineSightings.get(String(vehicleId));
	if (sighting === undefined || Date.now() - sighting.recordedAtMs >= ONLINE_SIGHTING_MAX_AGE_MS) return undefined;
	return sighting.lineId;
}
