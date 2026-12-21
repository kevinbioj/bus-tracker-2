import { DATA_SOURCES_CHANNEL, type DataSourceManifest, dataSourceManifestSchema } from "@bus-tracker/contracts";
import { ArkErrors } from "arktype";
import { and, eq, gte, sql } from "drizzle-orm";
import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { type DataSourceEntity, dataSourcesTable, type NetworkEntity, networksTable } from "../database/schema.js";
import { subscribe } from "../redis.js";

/**
 * Durée au-delà de laquelle une source qui n'a plus été annoncée par son provider cesse d'être
 * affichée. La ligne est conservée : le provider peut être temporairement arrêté, et une
 * réapparition doit retrouver son `firstSeenAt`.
 */
const DATA_SOURCE_FRESHNESS_MS = 7 * 24 * 60 * 60 * 1000;

function parseDataSourceManifests(payload: unknown): DataSourceManifest[] {
	if (!Array.isArray(payload)) return [];

	const manifests: DataSourceManifest[] = [];
	let didWarn = false;

	for (const entry of payload) {
		const result = dataSourceManifestSchema(entry);
		if (result instanceof ArkErrors) {
			if (!didWarn) {
				console.warn("⚠ Rejected object(s) from data sources channel, sample:", entry);
				console.error(result.toString());
				didWarn = true;
			}
			continue;
		}
		manifests.push(result);
	}

	return manifests;
}

async function upsertDataSources(manifests: DataSourceManifest[]) {
	if (manifests.length === 0) return;

	await database
		.insert(dataSourcesTable)
		.values(
			manifests.map((manifest) => ({
				kind: manifest.kind,
				providerId: manifest.providerId,
				sourceId: manifest.sourceId,
				networkRefs: manifest.networkRefs,
				staticFeed: manifest.staticFeed,
				realtimeFeeds: manifest.realtimeFeeds,
				license: manifest.license ?? null,
				authenticated: manifest.authenticated,
				lastSeenAt: Temporal.Instant.from(manifest.updatedAt),
			})),
		)
		.onConflictDoUpdate({
			target: [dataSourcesTable.providerId, dataSourcesTable.sourceId],
			// `hidden` et `firstSeenAt` sont volontairement absents : le premier est une décision
			// éditoriale qu'une republication ne doit jamais écraser, le second date la découverte.
			set: {
				kind: sql`excluded.kind`,
				networkRefs: sql`excluded.network_refs`,
				staticFeed: sql`excluded.static_feed`,
				realtimeFeeds: sql`excluded.realtime_feeds`,
				license: sql`excluded.license`,
				authenticated: sql`excluded.authenticated`,
				lastSeenAt: sql`excluded.last_seen_at`,
			},
		});
}

/**
 * Les providers annoncent périodiquement les flux qu'ils consomment : ils sont persistés pour la page
 * d'attributions.
 */
export function startDataSourceSync() {
	return subscribe(DATA_SOURCES_CHANNEL, (message) => {
		const manifests = parseDataSourceManifests(JSON.parse(message));
		void upsertDataSources(manifests).catch((error) => {
			console.error("✘ Failed to persist data sources:", error);
		});
	});
}

async function getFreshDataSources(): Promise<DataSourceEntity[]> {
	const freshSince = Temporal.Now.instant().subtract({ milliseconds: DATA_SOURCE_FRESHNESS_MS });

	const dataSourceList = await database
		.select()
		.from(dataSourcesTable)
		.where(and(gte(dataSourcesTable.lastSeenAt, freshSince), eq(dataSourcesTable.hidden, false)));

	return dataSourceList.sort(
		(a, b) => a.providerId.localeCompare(b.providerId) || a.sourceId.localeCompare(b.sourceId),
	);
}

type NetworkDataSources = {
	network: NetworkEntity;
	sources: DataSourceEntity[];
};

/** L'inventaire ne bouge qu'au rythme des publications des providers : un cache court suffit. */
const networkDataSourcesCache = useCache<NetworkDataSources[]>(60_000, 1);

export function getNetworkDataSources() {
	return networkDataSourcesCache.getOrLoad("all", loadNetworkDataSources);
}

async function loadNetworkDataSources() {
	const [networkList, dataSourceList] = await Promise.all([
		database.select().from(networksTable),
		getFreshDataSources(),
	]);

	const networksByRef = new Map(networkList.map((network) => [network.ref, network]));
	const sourcesByNetworkId = new Map<number, DataSourceEntity[]>();

	for (const dataSource of dataSourceList) {
		for (const networkRef of dataSource.networkRefs) {
			const network = networksByRef.get(networkRef);
			if (network === undefined) continue;

			const sources = sourcesByNetworkId.get(network.id);
			if (sources === undefined) {
				sourcesByNetworkId.set(network.id, [dataSource]);
			} else if (!sources.includes(dataSource)) {
				sources.push(dataSource);
			}
		}
	}

	return networkList
		.flatMap((network) => {
			const sources = sourcesByNetworkId.get(network.id);
			return sources === undefined ? [] : [{ network, sources }];
		})
		.sort((a, b) => a.network.name.localeCompare(b.network.name));
}
