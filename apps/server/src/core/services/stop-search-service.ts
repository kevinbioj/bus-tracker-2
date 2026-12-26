import type { StopAreaMode } from "@bus-tracker/contracts";
import { type Coordinates, distanceMeters } from "../../utils/geo.js";
import { normalizeSearchText } from "../../utils/search-text.js";
import { createStringPool } from "../../utils/string-pool.js";
import { database } from "../database/database.js";
import { networksTable } from "../database/schema.js";
import { redis } from "../redis.js";
import { onStopAreasInvalidated, readAllStopAreas, type StopArea } from "./stop-area-service.js";

const MAX_INDEX_AGE_MS = 10 * 60_000;
const MIN_REBUILD_INTERVAL_MS = 60_000;

/** Les noms d'arrêts se répètent d'une ville à l'autre : ceux des environs passent devant tous les autres. */
const SURROUNDINGS_RADIUS_M = 30_000;

/** Un mot plus court (« de », « en ») ne suffit pas à désigner un réseau. */
const MIN_NETWORK_WORD_LENGTH = 3;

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
	networkWords: Map<number, Set<string>>;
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

export function buildStopSearchIndex(published: StopArea[], networks: { id: number; name: string }[]) {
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

	const networkWords = new Map(networks.map(({ id, name }) => [id, new Set(normalizeSearchText(name).split(" "))]));
	return { stopAreas, byLineRef, networkWords, builtAtMs: Date.now() } satisfies StopSearchIndex;
}

function rebuild() {
	building ??= Promise.all([
		readAllStopAreas(),
		database.select({ id: networksTable.id, name: networksTable.name }).from(networksTable),
	])
		.then(([stopAreas, networks]) => buildStopSearchIndex(stopAreas, networks))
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

/** Pour chaque réseau que la recherche nomme, ce qu'elle y cherche : « gare » pour « LiA gare ». */
function findNamedNetworks(networkWords: StopSearchIndex["networkWords"], queryWords: string[]) {
	const remainders = new Map<number, string[]>();
	for (const [networkId, words] of networkWords) {
		if (!queryWords.some((word) => word.length >= MIN_NETWORK_WORD_LENGTH && words.has(word))) continue;
		const remainder = queryWords.filter((word) => !words.has(word));
		if (remainder.length > 0) remainders.set(networkId, remainder);
	}
	return remainders;
}

export function searchIndexedStopAreas(
	{ stopAreas, networkWords }: Pick<StopSearchIndex, "stopAreas" | "networkWords">,
	{ query, networkIds, near, limit }: StopSearchOptions,
): StopSearchMatch[] {
	const normalizedQuery = normalizeSearchText(query);
	if (normalizedQuery === "") return [];
	const queryWords = normalizedQuery.split(" ");
	const namedNetworks = findNamedNetworks(networkWords, queryWords);

	// Entre les noms qui contiennent la recherche telle quelle (1 et plus) et ceux qui n'en ont que les mots épars (0,5).
	const scoreWithinNetworks = ({ searchName, networkIds }: IndexedStopArea) => {
		const scores = networkIds.map((networkId) => {
			const remainder = namedNetworks.get(networkId);
			return remainder !== undefined ? scoreOf(searchName, remainder.join(" "), remainder) : 0;
		});
		const best = Math.max(0, ...scores);
		return best > 0 ? 0.5 + best / 10 : 0;
	};

	const matches: StopSearchMatch[] = [];
	for (const stopArea of stopAreas) {
		if (networkIds !== undefined && !stopArea.networkIds.some((networkId) => networkIds.includes(networkId))) {
			continue;
		}
		const nameScore = scoreOf(stopArea.searchName, normalizedQuery, queryWords);
		const score = namedNetworks.size > 0 ? Math.max(nameScore, scoreWithinNetworks(stopArea)) : nameScore;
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
	return current !== undefined ? searchIndexedStopAreas(current, options) : undefined;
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
