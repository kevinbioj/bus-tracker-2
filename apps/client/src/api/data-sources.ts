import type {
	DataSourceRealtimeFeedStatus,
	DataSourceStaticFeedStatus,
	DataSourceStatus,
} from "@bus-tracker/contracts";
import { queryOptions } from "@tanstack/react-query";

import { client } from "~/api/client";
import type { Network } from "~/api/networks";

export type DataSourceRealtimeEntityType =
	"TRIP_UPDATES" | "VEHICLE_POSITIONS" | "TRIP_MODIFICATIONS" | "SERVICE_ALERTS";

export type DataSourceStaticFeed = {
	href: string;
	lastModified: string | null;
	importedAt?: string;
	health?: { status: DataSourceStaticFeedStatus; since?: string };
};

export type DataSourceRealtimeFeed = {
	href: string;
	entityTypes?: DataSourceRealtimeEntityType[];
	health?: { status: DataSourceRealtimeFeedStatus; since?: string };
};

export type DataSourceLicense = {
	name: string;
	url?: string;
};

export type DataSourceEquipmentFeed = {
	href: string;
	license?: DataSourceLicense;
};

export type DataSource = {
	id: number;
	kind: "GTFS";
	providerId: string;
	sourceId: string;
	networkRefs: string[];
	staticFeed: DataSourceStaticFeed;
	realtimeFeeds: DataSourceRealtimeFeed[];
	equipmentFeeds: DataSourceEquipmentFeed[];
	license: DataSourceLicense | null;
	authenticated: boolean;
	health: { status: DataSourceStatus | null; interruptedSince: string | null };
	firstSeenAt: string;
	lastSeenAt: string;
};

export type NetworkDataSources = {
	network: Network;
	sources: DataSource[];
};

export type NetworkDataSourceIssue = {
	networkId: number;
	status: Exclude<DataSourceStatus, "OK">;
};

export const GetDataSourcesQuery = queryOptions({
	queryKey: ["data-sources"],
	queryFn: () => client.get("/data-sources").then((response) => response.json<NetworkDataSources[]>()),
	staleTime: 300_000,
});

export const GetDataSourceIssuesQuery = queryOptions({
	queryKey: ["data-sources", "issues"],
	queryFn: () => client.get("/data-sources/issues").then((response) => response.json<NetworkDataSourceIssue[]>()),
	staleTime: 60_000,
	refetchInterval: 60_000,
});

export const GetNetworkDataSourcesQuery = (networkId?: number) =>
	queryOptions({
		enabled: networkId !== undefined,
		queryKey: ["networks", networkId, "data-sources"],
		queryFn: () => client.get(`/networks/${networkId}/data-sources`).then((response) => response.json<DataSource[]>()),
		staleTime: 60_000,
		refetchInterval: 60_000,
	});
