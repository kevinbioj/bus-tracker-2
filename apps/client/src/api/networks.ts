import type { VehicleJourneyLineType } from "@bus-tracker/contracts";
import { keepPreviousData, queryOptions } from "@tanstack/react-query";

import { client } from "~/api/client";

export type NetworkActivityLevel = "LINE" | "JOURNEY" | "JOURNEY_CALLS";

export type Network = {
	id: number;
	ref: string;
	name: string;
	authority: string | null;
	countryCode: string;
	logoHref: string | null;
	darkModeLogoHref: string | null;
	color: string | null;
	textColor: string | null;
	hasVehiclesFeature: boolean;
	activityLevel: NetworkActivityLevel;
	regionId: number | null;
	timezone: string;
	embedMapCenter: [number, number, number];
	featuredOrder: number | null;
};

export type Operator = {
	id: number;
	ref: string;
	name: string;
	sortOrder: number;
};

export type Line = {
	id: number;
	ref: string;
	number: string;
	girouetteNumber: string | null;
	cartridgeHref: string | null;
	color: string | null;
	textColor: string | null;
	type: VehicleJourneyLineType | null;
	sortOrder: number | null;
	archivedAt: string | null;
	onlineMarkerCount: number;
	onlineVehicleCount: number;
};

export type NetworkWithDetails = Network & {
	operators: Operator[];
	lines: Line[];
};

export type NetworkStats = {
	network: Network;
	ongoingJourneyCount: number;
	onlineVehicleCount: number;
	totalVehicleCount: number;
};

export const GetNetworksQuery = queryOptions({
	queryKey: ["networks"],
	queryFn: () => client.get("/networks").then((response) => response.json<Network[]>()),
	select: (networks) =>
		networks
			.map((network) => ({
				...network,
				color: network.color ? `#${network.color}` : null,
				textColor: network.textColor ? `#${network.textColor}` : null,
			}))
			.sort((a, b) => a.name.localeCompare(b.name)),
});

/**
 * Défini une fois pour toutes : React Query ne rejoue un `select` que lorsque sa référence change.
 * Recréé à chaque appel, il repasserait sur toutes les lignes du réseau à chaque rendu de chacun de
 * ses consommateurs.
 */
function selectNetwork<N extends Network | NetworkWithDetails>(network: N) {
	return {
		...network,
		color: network.color ? `#${network.color}` : null,
		textColor: network.textColor ? `#${network.textColor}` : null,
		lines:
			"lines" in network
				? network.lines.map((line) => ({
						...line,
						color: line.color ? `#${line.color}` : null,
						textColor: line.textColor ? `#${line.textColor}` : null,
					}))
				: undefined,
	};
}

export const GetNetworkQuery = <T extends boolean>(networkId?: number, withDetails?: T, continuousRefetch?: boolean) =>
	queryOptions({
		enabled: networkId !== undefined,
		placeholderData: keepPreviousData,
		queryKey: ["networks", networkId, withDetails ?? false],
		queryFn: () =>
			client
				.get(`/networks/${networkId}`, { searchParams: { withDetails: String(withDetails ?? false) } })
				.then((response) => response.json<T extends true ? NetworkWithDetails : Network>()),
		staleTime: 300_000,
		refetchInterval: continuousRefetch ? 10_000 : undefined,
		select: selectNetwork,
	});
