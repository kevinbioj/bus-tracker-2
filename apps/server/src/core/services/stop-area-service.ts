import {
	isRefOf,
	localIdOf,
	STOP_AREAS_GEO_KEY,
	STOP_AREAS_INVALIDATION_CHANNEL,
	type StopAreaManifest,
	type StopAreaMode,
	type StopPoint,
	stopAreaKey,
	stopPointAreaKey,
} from "@bus-tracker/contracts";

import { type Bounds, measureBounds } from "../../utils/geo.js";
import { useCache } from "../../utils/use-cache.js";
import { assertRedisConnected, redis, subscribe } from "../redis.js";
import { resolveNetworkIds } from "./ref-service.js";

/**
 * Station telle que servie par l'API : sa fiche Redis, rattachée aux réseaux connus de la base —
 * `networkId` pour le principal, `networkIds` pour tous ceux qui la desservent.
 */
export type StopArea = StopAreaManifest & { mode: StopAreaMode; networkId: number; networkIds: number[] };

export type StopAreaSource = { providerId: string; sourceId: string };

const networkRefsOf = (manifest: StopAreaManifest) => manifest.networkRefs ?? [manifest.networkRef];

/**
 * Réseaux des fiches. Seuls comptent ceux qui existent en base — un réseau naît de sa première course
 * publiée — et une station dont aucun réseau n'y figure encore est écartée.
 */
async function attachNetworks(manifests: StopAreaManifest[]): Promise<StopArea[]> {
	const knownNetworkIds = await resolveNetworkIds(manifests.flatMap(networkRefsOf));
	return manifests.flatMap((manifest) => {
		const networkIds = networkRefsOf(manifest).flatMap((ref) => knownNetworkIds.get(ref) ?? []);
		if (networkIds.length === 0) return [];

		const networkId = knownNetworkIds.get(manifest.networkRef) ?? networkIds[0]!;
		// Fiche publiée avant l'apparition du mode : un bus, le temps qu'elle soit republiée.
		return [{ ...manifest, mode: manifest.mode ?? "BUS", networkId, networkIds }];
	});
}

/**
 * Fiches déjà lues et décodées. Chaque déplacement de la carte relit des centaines de fiches, pour la
 * plupart les mêmes : elles ne changent qu'avec la ressource GTFS de leur source, dont la republication
 * les invalide.
 */
const manifestsCache = useCache<StopAreaManifest>(300_000);

/**
 * Lit les fiches de stations, dans l'ordre des références. Une station présente dans l'index mais dont
 * la fiche a expiré — son provider a cessé de la publier — en est retirée au passage.
 */
async function readStopAreas(refs: string[]) {
	if (refs.length === 0) return [];

	const manifests = refs.map((ref) => manifestsCache.get(ref));
	const missingIndexes = manifests.flatMap((manifest, index) => (manifest === undefined ? [index] : []));

	const expiredRefs: string[] = [];
	if (missingIndexes.length > 0) {
		const rawManifests = await redis.mget(...missingIndexes.map((index) => stopAreaKey(refs[index]!)));
		rawManifests.forEach((rawManifest, position) => {
			const index = missingIndexes[position]!;
			if (rawManifest === null || rawManifest === undefined) {
				expiredRefs.push(refs[index]!);
				return;
			}
			const manifest: StopAreaManifest = JSON.parse(rawManifest);
			manifestsCache.set(refs[index]!, manifest);
			manifests[index] = manifest;
		});
	}

	if (expiredRefs.length > 0) {
		void redis.send("ZREM", [STOP_AREAS_GEO_KEY, ...expiredRefs]).catch(() => void 0);
	}

	return manifests.filter((manifest) => manifest !== undefined);
}

const READ_ALL_BATCH_SIZE = 1_000;

export async function readAllStopAreas() {
	const refs = await redis.zrange(STOP_AREAS_GEO_KEY, 0, -1);
	const manifests: StopAreaManifest[] = [];
	for (let offset = 0; offset < refs.length; offset += READ_ALL_BATCH_SIZE) {
		const batch = refs.slice(offset, offset + READ_ALL_BATCH_SIZE);
		for (const rawManifest of await redis.mget(...batch.map(stopAreaKey))) {
			if (typeof rawManifest === "string") manifests.push(JSON.parse(rawManifest));
		}
	}
	return attachNetworks(manifests);
}

/**
 * Stations de l'emprise, les plus proches de son centre d'abord : si la limite tronque le résultat,
 * ce sont celles du bord de l'écran qui manquent.
 */
export async function findStopAreasWithin(
	bounds: Bounds,
	{ limit, networkIds, lineRefs }: { limit: number; networkIds?: number[]; lineRefs?: string[] },
): Promise<StopArea[]> {
	assertRedisConnected("Stops");

	const { center, widthMeters, heightMeters } = measureBounds(bounds);
	// Filtrée par réseau ou par ligne après coup : la marge évite qu'un réseau voisin, plus dense,
	// n'évince tout.
	const count = networkIds !== undefined || lineRefs !== undefined ? limit * 4 : limit;
	const refs = (await redis.send("GEOSEARCH", [
		STOP_AREAS_GEO_KEY,
		"FROMLONLAT",
		center.longitude,
		center.latitude,
		"BYBOX",
		widthMeters,
		heightMeters,
		"m",
		"ASC",
		"COUNT",
		count,
	])) as string[];

	const stopAreas = await attachNetworks(await readStopAreas(refs));
	return stopAreas
		.filter(
			(stopArea) =>
				(networkIds === undefined || stopArea.networkIds.some((networkId) => networkIds.includes(networkId))) &&
				(lineRefs === undefined || stopArea.lineRefs.some((lineRef) => lineRefs.includes(lineRef))),
		)
		.slice(0, limit);
}

/** Stations désignées, dans l'ordre des références. Celles qui n'existent plus manquent à l'appel. */
export async function findStopAreas(refs: string[]): Promise<StopArea[]> {
	assertRedisConnected("Stops");
	return attachNetworks(await readStopAreas(refs));
}

async function findStopArea(ref: string): Promise<StopArea | undefined> {
	const [stopArea] = await findStopAreas([ref]);
	return stopArea;
}

/** Station d'un quai, retrouvée par la correspondance que publie le provider. */
export async function findStopAreaOfStopPoint(stopPointRef: string): Promise<StopArea | undefined> {
	assertRedisConnected("Stops");
	const stopAreaRef = await redis.get(stopPointAreaKey(stopPointRef));
	return stopAreaRef !== null ? findStopArea(stopAreaRef) : undefined;
}

/**
 * Codes destinés aux voyageurs des quais désignés, par référence. Un quai n'est décrit que sous le réseau principal
 * de sa station : il est retrouvé par son identifiant. Ceux qui n'ont pas de code manquent à l'appel.
 */
export async function findStopCodes(stopRefs: string[]): Promise<Map<string, string>> {
	const codes = new Map<string, string>();
	const refs = [...new Set(stopRefs)];
	if (refs.length === 0) return codes;
	assertRedisConnected("Stops");

	const stopAreaRefs = await redis.mget(...refs.map(stopPointAreaKey));
	const manifests = await readStopAreas([...new Set(stopAreaRefs.filter((ref) => typeof ref === "string"))]);
	const manifestsByRef = new Map(manifests.map((manifest) => [manifest.ref, manifest]));

	refs.forEach((ref, index) => {
		const code = findStopPoint(manifestsByRef.get(stopAreaRefs[index] ?? ""), ref)?.code;
		if (code !== undefined) codes.set(ref, code);
	});
	return codes;
}

function findStopPoint(manifest: StopAreaManifest | undefined, stopPointRef: string): StopPoint | undefined {
	const stopId = localIdOf(stopPointRef, "StopPoint");
	if (stopId === undefined) return undefined;
	return manifest?.stopPoints?.find((stopPoint) => localIdOf(stopPoint.ref, "StopPoint") === stopId);
}

/**
 * Références des quais désignés. Un quai n'est publié que sous le réseau principal de sa station, alors
 * que chaque course désigne ses dessertes sous le sien : il est retrouvé sous tous les réseaux de la
 * station.
 */
function stopRefsOf(stopArea: StopArea, stopPointRef?: string) {
	if (stopPointRef === undefined) return new Set(stopArea.stopRefs);
	const stopId = localIdOf(stopPointRef, "StopPoint");
	return new Set([stopPointRef, ...stopArea.stopRefs.filter((stopRef) => localIdOf(stopRef, "StopPoint") === stopId)]);
}

/** La station elle-même ne change qu'avec la ressource GTFS. */
const resolvedStopAreasCache = useCache<StopArea | null>(300_000, 4_096);

/**
 * Station désignée par `ref`, et le quai sur lequel se restreindre si `ref` en désigne un : le client
 * n'a ainsi qu'une référence à porter, quelle que soit la sélection. `stopRefs` sont les références des
 * quais concernés, sous tous les réseaux de la station. `stopPointRef` est celle sous laquelle la station publie le
 * quai, qui peut différer de `ref`.
 */
export async function resolveStop(ref: string) {
	const isStopPoint = isRefOf(ref, "StopPoint");
	if (!isStopPoint && !isRefOf(ref, "StopArea")) return undefined;

	const stopArea = await resolvedStopAreasCache.getOrLoad(
		ref,
		async () => (await (isStopPoint ? findStopAreaOfStopPoint(ref) : findStopArea(ref))) ?? null,
	);
	if (stopArea === null) return undefined;

	const stopPoint = isStopPoint ? findStopPoint(stopArea, ref) : undefined;
	return {
		stopArea,
		stopPoint,
		stopPointRef: isStopPoint ? (stopPoint?.ref ?? ref) : undefined,
		stopRefs: stopRefsOf(stopArea, isStopPoint ? ref : undefined),
	};
}

const isFromSource = (stopArea: StopAreaSource, source: StopAreaSource) =>
	stopArea.providerId === source.providerId && stopArea.sourceId === source.sourceId;

type InvalidationListener = (source: StopAreaSource | undefined) => void;

const invalidationListeners = new Set<InvalidationListener>();

/**
 * Prévient `listener` dès qu'un provider republie l'inventaire d'une source, pour ne pas servir
 * quelques minutes encore une station que sa ressource a supprimée. Sans source désignée, tout est à
 * oublier. Seul ce qui provient de la source l'est sinon : des dizaines de sources republient chacune
 * à leur rythme, et tout vider à chaque fois laisserait les caches presque toujours froids.
 */
export function onStopAreasInvalidated(listener: InvalidationListener) {
	invalidationListeners.add(listener);
}

onStopAreasInvalidated((source) => {
	if (source === undefined) {
		manifestsCache.clear();
		resolvedStopAreasCache.clear();
		return;
	}
	manifestsCache.deleteWhere((manifest) => isFromSource(manifest, source));
	// Une référence restée sans station a pu être créée par cette publication.
	resolvedStopAreasCache.deleteWhere((stopArea) => stopArea === null || isFromSource(stopArea, source));
});

function parseInvalidation(message: string): StopAreaSource | undefined {
	try {
		const { providerId, sourceId } = JSON.parse(message);
		if (typeof providerId === "string" && typeof sourceId === "string") return { providerId, sourceId };
	} catch {}
	return undefined;
}

export function startStopAreaInvalidation() {
	return subscribe(STOP_AREAS_INVALIDATION_CHANNEL, (message) => {
		const source = parseInvalidation(message);
		for (const listener of invalidationListeners) listener(source);
	});
}
