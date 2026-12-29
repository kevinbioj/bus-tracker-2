import type { StopAreaMode, StopPoint } from "@bus-tracker/contracts";

import type { Bounds } from "../../utils/geo.js";
import { useCache } from "../../utils/use-cache.js";
import { findLinesRefs, type ResolvedLine, resolveLineRefs } from "./ref-service.js";
import { findStopAreasWithin, onStopAreasInvalidated, type StopAreaSource } from "./stop-area-service.js";

/** Plafond de stations servies en une fois : au-delà, l'emprise est trop large pour être lisible. */
const MARKERS_LIMIT = 1_500;

export type StopMarker = {
	ref: string;
	name: string;
	latitude: number;
	longitude: number;
	lineRefs: string[];
	mode: StopAreaMode;
	/** Réseau principal : il distingue sur la carte deux stations homonymes de réseaux différents. */
	networkId: number;
	stopPoints?: (Omit<StopPoint, "lineRefs" | "lineDestinations"> & { lines: ResolvedLine[] })[];
};

export type StopMarkersFilter = Bounds & {
	networkIds?: number[];
	lineIds?: number[];
	withStopPoints: boolean;
};

const markerStopPoints = (stopPoints: StopPoint[], areaLineRefs: string[], lines: Map<string, ResolvedLine>) =>
	stopPoints.map(({ lineRefs = areaLineRefs, lineDestinations, ...stopPoint }) => ({
		...stopPoint,
		lines: lineRefs.flatMap((lineRef) => lines.get(lineRef) ?? []),
	}));

const sourceKeyOf = ({ providerId, sourceId }: StopAreaSource) => `${providerId}:${sourceId}`;

export async function buildStopMarkers({ networkIds, lineIds, withStopPoints, ...bounds }: StopMarkersFilter) {
	const lineRefs = lineIds !== undefined ? new Set(await findLinesRefs(lineIds)) : undefined;
	const stopAreas = await findStopAreasWithin(bounds, {
		limit: MARKERS_LIMIT,
		networkIds,
		lineRefs: lineRefs !== undefined ? [...lineRefs] : undefined,
	});

	const lines =
		lineRefs !== undefined || withStopPoints
			? await resolveLineRefs(
					stopAreas.flatMap((stopArea) =>
						(stopArea.stopPoints ?? []).flatMap((stopPoint) => stopPoint.lineRefs ?? stopArea.lineRefs),
					),
				)
			: new Map<string, ResolvedLine>();

	const items: StopMarker[] = stopAreas.map(
		({ ref, name, latitude, longitude, lineRefs: areaLineRefs, mode, networkId, stopPoints = [] }) => ({
			ref,
			name,
			latitude,
			longitude,
			lineRefs: areaLineRefs,
			mode,
			networkId,
			// Sur une ligne filtrée, la carte ne montre que ses quais, à tout zoom : ils sont toujours servis.
			...(lineRefs !== undefined
				? {
						stopPoints: markerStopPoints(
							stopPoints.filter(
								(stopPoint) =>
									stopPoint.lineRefs === undefined || stopPoint.lineRefs.some((lineRef) => lineRefs.has(lineRef)),
							),
							areaLineRefs,
							lines,
						),
					}
				: withStopPoints
					? { stopPoints: markerStopPoints(stopPoints, areaLineRefs, lines) }
					: {}),
		}),
	);

	return { items, sourceKeys: new Set(stopAreas.map(sourceKeyOf)) };
}

/**
 * L'inventaire ne bouge qu'au rythme des ressources GTFS : une minute de cache est sans risque. Chaque
 * entrée retient les sources de ses stations, pour n'être oubliée qu'à la republication de l'une d'elles.
 */
const markersCache = useCache<Awaited<ReturnType<typeof buildStopMarkers>>>(60_000, 64);

onStopAreasInvalidated((source) => {
	if (source === undefined) markersCache.clear();
	else markersCache.deleteWhere(({ sourceKeys }) => sourceKeys.has(sourceKeyOf(source)));
});

/** Marqueurs de l'emprise, arrondie pour que deux cadrages voisins partagent la même entrée de cache. */
export async function findStopMarkers(filter: StopMarkersFilter) {
	const { swLat, swLon, neLat, neLon, ...scope } = filter;
	const cacheKey = JSON.stringify([[swLat, swLon, neLat, neLon].map((bound) => bound.toFixed(3)), scope]);
	return (await markersCache.getOrLoad(cacheKey, () => buildStopMarkers(filter))).items;
}
