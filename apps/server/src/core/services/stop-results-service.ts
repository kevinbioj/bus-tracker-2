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
	/** Réseaux qui desservent la station, le principal d'abord, chacun avec ses lignes en service. */
	networks: { id: number; lines: StopLine[] }[];
};

/** Un réseau sans ligne connue n'apprend rien ; le principal reste, faute d'autre, pour situer la station. */
export function groupLinesByNetwork(networkId: number, networkIds: number[], lines: StopLine[]) {
	const networks = [...new Set([networkId, ...networkIds])]
		.map((id) => ({ id, lines: lines.filter((line) => line.networkId === id).toSorted(compareLines) }))
		.filter((network) => network.lines.length > 0);
	return networks.length > 0 ? networks : [{ id: networkId, lines: [] }];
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
	"ref" | "name" | "latitude" | "longitude" | "mode" | "networkId" | "networkIds" | "lineRefs"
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

	return stopAreas.map(({ ref, name, latitude, longitude, mode, networkId, networkIds, lineRefs }) => {
		// Plusieurs références peuvent désigner la même ligne.
		const servedIds = new Set(lineRefs.map((lineRef) => resolved.get(lineRef)?.id));
		const served = lines.filter((line) => servedIds.has(line.id));
		return { ref, name, latitude, longitude, mode, networks: groupLinesByNetwork(networkId, networkIds, served) };
	});
}
