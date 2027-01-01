import {
	combineDataSourceStatuses,
	DATA_SOURCES_CHANNEL,
	type DataSourceManifest,
	type DataSourceStatus,
	dataSourceManifestSchema,
} from "@bus-tracker/contracts";
import { ArkErrors } from "arktype";
import { gte, sql } from "drizzle-orm";
import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { type DataSourceEntity, dataSourcesTable, type NetworkEntity, networksTable } from "../database/schema.js";
import { subscribe } from "../redis.js";
import { assessDataSources, type DataSourceHealth } from "./data-source-health.js";

/**
 * Durée au-delà de laquelle une source qui n'a plus été annoncée par son provider cesse d'être
 * affichée. La ligne est conservée : le provider peut être temporairement arrêté, et une
 * réapparition doit retrouver son `firstSeenAt`.
 */
const DATA_SOURCE_FRESHNESS_MS = 7 * 24 * 60 * 60 * 1000;

const listeningSince = Temporal.Now.instant();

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
				equipmentFeeds: manifest.equipmentFeeds ?? [],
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
				networkRefs: sql`case when cardinality(excluded.network_refs) = 0 then ${dataSourcesTable.networkRefs} else excluded.network_refs end`,
				staticFeed: sql`excluded.static_feed`,
				realtimeFeeds: sql`excluded.realtime_feeds`,
				equipmentFeeds: sql`excluded.equipment_feeds`,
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

async function findAssessedDataSources(): Promise<AssessedDataSource[]> {
	const now = Temporal.Now.instant();
	const freshSince = now.subtract({ milliseconds: DATA_SOURCE_FRESHNESS_MS });

	const dataSourceList = await database
		.select()
		.from(dataSourcesTable)
		.where(gte(dataSourcesTable.lastSeenAt, freshSince));

	return assessDataSources(dataSourceList, now, listeningSince).sort(
		(a, b) => a.providerId.localeCompare(b.providerId) || a.sourceId.localeCompare(b.sourceId),
	);
}

type AssessedDataSource = DataSourceEntity & { health: DataSourceHealth };

type NetworkDataSources = {
	network: NetworkEntity;
	sources: AssessedDataSource[];
};

/** L'inventaire ne bouge qu'au rythme des publications des providers : un cache court suffit. */
const networkDataSourcesCache = useCache<NetworkDataSources[]>(60_000, 1);

export function getNetworkDataSources() {
	return networkDataSourcesCache.getOrLoad("all", loadNetworkDataSources);
}

/** Réseaux dont une source au moins pose problème, les seuls à signaler dans les listes et sur la carte. */
export async function getNetworkDataSourceIssues() {
	const issues: { networkId: number; status: Exclude<DataSourceStatus, "OK"> }[] = [];
	for (const { network, sources } of await getNetworkDataSources()) {
		const status = combineDataSourceStatuses(sources.map(({ health }) => health.status));
		if (status !== null && status !== "OK") issues.push({ networkId: network.id, status });
	}
	return issues;
}

/** Toutes les sources en service, masquées comprises, sans cache : c'est l'état du moment qui intéresse. */
export async function getMonitoredDataSources() {
	const [networkList, dataSourceList] = await Promise.all([
		database.select({ id: networksTable.id, ref: networksTable.ref, name: networksTable.name }).from(networksTable),
		findAssessedDataSources(),
	]);

	const networksByRef = new Map(networkList.map(({ ref, ...network }) => [ref, network]));
	return dataSourceList
		.filter(({ health }) => !health.withdrawn)
		.map((dataSource) => ({
			...dataSource,
			networks: dataSource.networkRefs
				.flatMap((ref) => networksByRef.get(ref) ?? [])
				.sort((a, b) => a.name.localeCompare(b.name)),
		}));
}

async function loadNetworkDataSources() {
	const [networkList, dataSourceList] = await Promise.all([
		database.select().from(networksTable),
		findAssessedDataSources(),
	]);

	const networksByRef = new Map(networkList.map((network) => [network.ref, network]));
	const sourcesByNetworkId = new Map<number, AssessedDataSource[]>();

	for (const dataSource of dataSourceList) {
		if (dataSource.hidden) continue;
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
