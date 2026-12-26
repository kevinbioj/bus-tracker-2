import type { StopAreaMode } from "@bus-tracker/contracts";
import { and, inArray } from "drizzle-orm";

import type { Coordinates } from "../../utils/geo.js";
import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { type LineEntity, linesTable, networksTable } from "../database/schema.js";
import { activeLineCondition, compareLines } from "../lines.js";
import { resolveLineRefs } from "./ref-service.js";
import { findStopAreas, type StopArea } from "./stop-area-service.js";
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

export type StopResult = {
	ref: string;
	name: string;
	latitude: number;
	longitude: number;
	mode: StopAreaMode;
	/**
	 * Réseaux qui desservent la station, chacun avec ses lignes en service : le principal d'abord, ou dans
	 * l'ordre de leur première ligne s'ils partagent la même échelle.
	 */
	networks: { id: number; lines: StopLine[] }[];
};

/** Un réseau sans ligne connue n'apprend rien ; le principal reste, faute d'autre, pour situer la station. */
export function groupLinesByNetwork(
	{ providerId, networkId, networkIds }: Pick<StopArea, "providerId" | "networkId" | "networkIds">,
	lines: StopLine[],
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

/** Stations déjà connues de l'utilisateur, ses favorites. Celles qui n'existent plus sont omises. */
export async function describeStops(refs: string[]) {
	return withLines(await findStopAreas([...new Set(refs)]));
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

type DescribedStopArea = Pick<
	StopArea,
	"ref" | "providerId" | "name" | "latitude" | "longitude" | "mode" | "networkId" | "networkIds" | "lineRefs"
>;

async function withLines(stopAreas: DescribedStopArea[]): Promise<StopResult[]> {
	const resolved = await resolveLineRefs(stopAreas.flatMap((stopArea) => stopArea.lineRefs));
	const lineIds = [...new Set([...resolved.values()].map(({ id }) => id))];
	const lines =
		lineIds.length > 0
			? await database
					.select(lineColumns)
					.from(linesTable)
					.where(and(inArray(linesTable.id, lineIds), activeLineCondition()))
			: [];

	return stopAreas.map((stopArea) => {
		const { ref, name, latitude, longitude, mode, lineRefs } = stopArea;
		// Plusieurs références peuvent désigner la même ligne.
		const servedIds = new Set(lineRefs.map((lineRef) => resolved.get(lineRef)?.id));
		const served = lines.filter((line) => servedIds.has(line.id));
		return { ref, name, latitude, longitude, mode, networks: groupLinesByNetwork(stopArea, served) };
	});
}
