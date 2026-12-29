import { isRefOf, type StopAreaMode, type StopPoint } from "@bus-tracker/contracts";
import { and, inArray } from "drizzle-orm";

import type { Coordinates } from "../../utils/geo.js";
import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { type LineEntity, linesTable, networksTable } from "../database/schema.js";
import { activeLineCondition, compareLines } from "../lines.js";
import { resolveLineRefs } from "./ref-service.js";
import { findStopAreas, resolveStop, type StopArea } from "./stop-area-service.js";
import { searchStopAreas } from "./stop-search-service.js";

export const MIN_STOP_QUERY_LENGTH = 2;

const RESULTS_LIMIT = 12;

/**
 * Providers dont tous les réseaux ordonnent leurs lignes sur une même échelle, celle de
 * `scripts/idf-line-sort-order.sql`. Ailleurs, l'ordre d'un réseau ne se compare pas à celui d'un autre.
 */
const SHARED_LINE_ORDER_PROVIDERS = new Set(["idf"]);

/** Ce qu'il faut pour dessiner le pictogramme d'une ligne, sans avoir à charger son réseau. */
const lineColumns = {
	id: linesTable.id,
	networkId: linesTable.networkId,
	number: linesTable.number,
	girouetteNumber: linesTable.girouetteNumber,
	cartridgeHref: linesTable.cartridgeHref,
	color: linesTable.color,
	textColor: linesTable.textColor,
	type: linesTable.type,
	sortOrder: linesTable.sortOrder,
};

export type StopLine = Pick<LineEntity, keyof typeof lineColumns>;

type LineDirection = Omit<NonNullable<StopPoint["lineDestinations"]>[number], "lineRef">;

export type ServedLine = StopLine & { directions?: LineDirection[] };

export type StopResult = {
	ref: string;
	stationRef?: string;
	name: string;
	platformCode?: string;
	code?: string;
	temporary?: boolean;
	latitude: number;
	longitude: number;
	mode: StopAreaMode;
	/**
	 * Réseaux qui desservent la station, chacun avec ses lignes en service : le principal d'abord, ou dans
	 * l'ordre de leur première ligne s'ils partagent la même échelle.
	 */
	networks: { id: number; lines: ServedLine[] }[];
};

/** Un réseau sans ligne connue n'apprend rien ; le principal reste, faute d'autre, pour situer la station. */
export function groupLinesByNetwork(
	{ providerId, networkId, networkIds }: Pick<StopArea, "providerId" | "networkId" | "networkIds">,
	lines: ServedLine[],
) {
	const networks = [...new Set([networkId, ...networkIds])]
		.map((id) => ({ id, lines: lines.filter((line) => line.networkId === id).toSorted(compareLines) }))
		.filter((network) => network.lines.length > 0);
	if (networks.length === 0) return [{ id: networkId, lines: [] }];
	return SHARED_LINE_ORDER_PROVIDERS.has(providerId)
		? networks.toSorted((a, b) => compareLines(a.lines[0]!, b.lines[0]!))
		: networks;
}

const networksOfCountriesCache = useCache<number[]>(60_000, 64);

function findNetworksOfCountries(countryCodes: string[]) {
	const codes = [...new Set(countryCodes)].toSorted();
	return networksOfCountriesCache.getOrLoad(codes.join(","), async () => {
		const networks = await database
			.select({ id: networksTable.id })
			.from(networksTable)
			.where(inArray(networksTable.countryCode, codes));
		return networks.map(({ id }) => id);
	});
}

/** Stations et quais déjà connus de l'utilisateur, ses favoris. Ceux qui n'existent plus sont omis. */
export async function describeStops(refs: string[]) {
	const uniqueRefs = [...new Set(refs)];
	const [stopAreas, platforms] = await Promise.all([
		findStopAreas(uniqueRefs.filter((ref) => isRefOf(ref, "StopArea"))),
		Promise.all(uniqueRefs.filter((ref) => isRefOf(ref, "StopPoint")).map(findPlatform)),
	]);
	return withLines([...stopAreas, ...platforms.filter((platform) => platform !== undefined)]);
}

export async function describePlatforms(ref: string): Promise<StopResult[] | undefined> {
	const stop = await resolveStop(ref);
	if (stop === undefined) return undefined;
	const { stopArea } = stop;
	const [station, ...platforms] = await withLines([
		stopArea,
		...(stopArea.stopPoints ?? []).map((stopPoint) => toPlatform(stopArea, stopPoint, stopPoint.ref)),
	]);
	const stationLineIds = station!.networks.flatMap(({ lines }) => lines.map(({ id }) => id));
	return platforms
		.flatMap((platform) => {
			const line = platform.networks[0]?.lines[0];
			if (line === undefined) return [];
			return [{ platform, lineRank: stationLineIds.indexOf(line.id), directionRank: rankOf(line.directions?.[0]) }];
		})
		.toSorted(
			(a, b) =>
				a.lineRank - b.lineRank ||
				a.directionRank - b.directionRank ||
				Number(a.platform.temporary ?? false) - Number(b.platform.temporary ?? false),
		)
		.map(({ platform }) => platform);
}

const rankOf = (direction: LineDirection | undefined) => (direction?.direction === "INBOUND" ? 1 : 0);

async function findPlatform(ref: string) {
	const stop = await resolveStop(ref);
	return stop?.stopPoint !== undefined ? toPlatform(stop.stopArea, stop.stopPoint, ref) : undefined;
}

function toPlatform(stopArea: StopArea, stopPoint: StopPoint, ref: string): DescribedStop {
	const { lineDestinations } = stopPoint;
	return {
		...stopArea,
		ref,
		stationRef: stopArea.ref,
		name: stopPoint.name ?? stopArea.name,
		latitude: stopPoint.latitude,
		longitude: stopPoint.longitude,
		mode: stopPoint.mode ?? stopArea.mode,
		platformCode: stopPoint.platformCode,
		code: stopPoint.code,
		temporary: stopPoint.temporary,
		lineRefs: lineDestinations?.map(({ lineRef }) => lineRef) ?? stopPoint.lineRefs ?? stopArea.lineRefs,
		lineDestinations,
	};
}

function mergeDirections(announced: LineDirection[]): LineDirection[] {
	const destinations = Map.groupBy(announced, ({ direction }) => direction);
	return [...destinations]
		.map(([direction, group]) => ({
			direction,
			destinations: [...new Set(group.flatMap(({ destinations }) => destinations))],
		}))
		.toSorted((a, b) => rankOf(a) - rankOf(b));
}

/** Stations dont le nom correspond. Rien si l'inventaire est indisponible. */
export async function searchStops({
	query,
	countryCodes,
	near,
}: {
	query: string;
	countryCodes?: string[];
	near?: Coordinates;
}): Promise<StopResult[] | undefined> {
	const networkIds = countryCodes !== undefined ? await findNetworksOfCountries(countryCodes) : undefined;
	const stopAreas = await searchStopAreas({ query, networkIds, near, limit: RESULTS_LIMIT });
	return stopAreas !== undefined ? withLines(stopAreas) : undefined;
}

type DescribedStop = Pick<
	StopArea,
	"ref" | "providerId" | "name" | "code" | "latitude" | "longitude" | "mode" | "networkId" | "networkIds" | "lineRefs"
> &
	Pick<StopResult, "stationRef"> &
	Pick<StopPoint, "platformCode" | "lineDestinations" | "temporary">;

async function withLines(stops: DescribedStop[]): Promise<StopResult[]> {
	const resolved = await resolveLineRefs(stops.flatMap((stop) => stop.lineRefs));
	const lineIds = [...new Set([...resolved.values()].map(({ id }) => id))];
	const lines =
		lineIds.length > 0
			? await database
					.select(lineColumns)
					.from(linesTable)
					.where(and(inArray(linesTable.id, lineIds), activeLineCondition()))
			: [];

	return stops.map((stop) => {
		const { ref, stationRef, name, platformCode, code, temporary, latitude, longitude, mode } = stop;
		const { lineRefs, lineDestinations } = stop;
		// Plusieurs références peuvent désigner la même ligne.
		const servedIds = new Set(lineRefs.map((lineRef) => resolved.get(lineRef)?.id));
		const served = lines
			.filter((line) => servedIds.has(line.id))
			.map((line) => {
				const announced = lineDestinations?.filter(({ lineRef }) => resolved.get(lineRef)?.id === line.id);
				return announced !== undefined ? { ...line, directions: mergeDirections(announced) } : line;
			});
		return {
			ref,
			stationRef,
			name,
			platformCode,
			code,
			temporary,
			latitude,
			longitude,
			mode,
			networks: groupLinesByNetwork(stop, served),
		};
	});
}
