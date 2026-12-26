import type { StopAreaMode } from "@bus-tracker/contracts";
import { type Coordinates, distanceMeters } from "../../utils/geo.js";
import { normalizeSearchText } from "../../utils/search-text.js";
import { createStringPool } from "../../utils/string-pool.js";
import { redis } from "../redis.js";
import { onStopAreasInvalidated, readAllStopAreas, type StopArea } from "./stop-area-service.js";

const MAX_INDEX_AGE_MS = 10 * 60_000;
const MIN_REBUILD_INTERVAL_MS = 60_000;

/** Les noms d'arrêts se répètent d'une ville à l'autre : ceux des environs passent devant tous les autres. */
const SURROUNDINGS_RADIUS_M = 30_000;

type IndexedStopArea = {
	ref: string;
	providerId: string;
	name: string;
	searchName: string;
	latitude: number;
	longitude: number;
	mode: StopAreaMode;
	networkId: number;
	networkIds: number[];
	lineRefs: string[];
};

type StopSearchIndex = {
	stopAreas: IndexedStopArea[];
	byLineRef: Map<string, IndexedStopArea[]>;
	builtAtMs: number;
};

type StopSearchMatch = IndexedStopArea & { score: number };

type StopSearchOptions = {
	query: string;
	networkIds?: number[];
	/** Lieu autour duquel chercher d'abord. */
	near?: Coordinates;
	limit: number;
};

let index: StopSearchIndex | undefined;
let building: Promise<StopSearchIndex> | undefined;
let stale = false;

onStopAreasInvalidated(() => {
	stale = true;
});

export function buildStopSearchIndex(published: StopArea[]) {
	const strings = createStringPool();
	const stopAreas: IndexedStopArea[] = [];
	const byLineRef = new Map<string, IndexedStopArea[]>();

	for (const { ref, providerId, name, latitude, longitude, mode, networkId, networkIds, lineRefs } of published) {
		const stopArea: IndexedStopArea = {
			ref,
			providerId: strings.intern(providerId),
			name: strings.intern(name),
			searchName: strings.intern(normalizeSearchText(name)),
			latitude,
			longitude,
			mode,
			networkId,
			networkIds,
			lineRefs: lineRefs.map((lineRef) => strings.intern(lineRef)),
		};
		stopAreas.push(stopArea);

		for (const lineRef of stopArea.lineRefs) {
			const lineStopAreas = byLineRef.get(lineRef);
			if (lineStopAreas === undefined) byLineRef.set(lineRef, [stopArea]);
			else lineStopAreas.push(stopArea);
		}
	}

	return { stopAreas, byLineRef, builtAtMs: Date.now() } satisfies StopSearchIndex;
}

function rebuild() {
	building ??= readAllStopAreas()
		.then(buildStopSearchIndex)
		.then((built) => {
			index = built;
			stale = false;
			return built;
		})
		.finally(() => {
			building = undefined;
		});
	return building;
}

async function getStopSearchIndex() {
	if (index === undefined) {
		if (!redis.connected) return undefined;
		return rebuild();
	}

	const ageMs = Date.now() - index.builtAtMs;
	if (redis.connected && ageMs >= MIN_REBUILD_INTERVAL_MS && (stale || ageMs >= MAX_INDEX_AGE_MS)) {
		void rebuild().catch((error) => console.error("✘ Failed to rebuild the stop search index:", error));
	}
	return index;
}

function scoreOf(searchName: string, query: string, queryWords: string[]) {
	if (searchName === query) return 3;
	if (searchName.startsWith(query)) return 2;
	if (searchName.includes(query)) return 1;
	const nameWords = searchName.split(" ");
	return queryWords.every((word) => nameWords.some((nameWord) => nameWord.startsWith(word))) ? 0.5 : 0;
}

export function searchIndexedStopAreas(
	stopAreas: IndexedStopArea[],
	{ query, networkIds, near, limit }: StopSearchOptions,
): StopSearchMatch[] {
	const normalizedQuery = normalizeSearchText(query);
	if (normalizedQuery === "") return [];
	const queryWords = normalizedQuery.split(" ");

	const matches: StopSearchMatch[] = [];
	for (const stopArea of stopAreas) {
		if (networkIds !== undefined && !stopArea.networkIds.some((networkId) => networkIds.includes(networkId))) {
			continue;
		}
		const score = scoreOf(stopArea.searchName, normalizedQuery, queryWords);
		if (score > 0) matches.push({ ...stopArea, score });
	}

	const byRelevance = (a: StopSearchMatch, b: StopSearchMatch) =>
		b.score - a.score || a.name.length - b.name.length || a.name.localeCompare(b.name);
	if (near === undefined) return matches.sort(byRelevance).slice(0, limit);

	return matches
		.map((match) => {
			const distance = distanceMeters(near, match);
			return { match, distance, isAround: distance <= SURROUNDINGS_RADIUS_M };
		})
		.sort(
			(a, b) =>
				Number(b.isAround) - Number(a.isAround) ||
				b.match.score - a.match.score ||
				a.distance - b.distance ||
				byRelevance(a.match, b.match),
		)
		.slice(0, limit)
		.map(({ match }) => match);
}

export async function searchStopAreas(options: StopSearchOptions) {
	const current = await getStopSearchIndex();
	return current !== undefined ? searchIndexedStopAreas(current.stopAreas, options) : undefined;
}

export async function findStopAreasOfLine(lineRefs: string[]) {
	const current = await getStopSearchIndex();
	if (current === undefined) return undefined;

	const stopAreas = new Map<string, IndexedStopArea>();
	for (const lineRef of lineRefs) {
		for (const stopArea of current.byLineRef.get(lineRef) ?? []) stopAreas.set(stopArea.ref, stopArea);
	}
	return [...stopAreas.values()].toSorted((a, b) => a.name.localeCompare(b.name));
}
