import type { LinePath, VehicleJourneyLineType } from "@bus-tracker/contracts";
import { queryOptions } from "@tanstack/react-query";
import { HTTPError } from "ky";

import { client } from "./client";
import type { JourneyActivitySummary, Vehicle } from "./vehicles";

export type Line = {
	id: number;
	networkId: number;
	references: string[];
	number: string;
	girouetteNumber: string | null;
	cartridgeHref: string;
	color: string;
	textColor: string;
	type: VehicleJourneyLineType | null;
	archivedAt: string | null;
	activeMonths: string[];
	latestServiceDate: string | null;
};

export type LineVehicleAssignment = {
	id: number;
	number: string;
	designation: string;
	activities: { startedAt: string; endedAt: string }[];
	journeys: JourneyActivitySummary[];
};

export type LineVehicleAssignmentsResponse = {
	activeDays: string[];
	vehicles: LineVehicleAssignment[];
};

export const GetLineQuery = (lineId?: number, realtime = false) =>
	queryOptions({
		enabled: lineId !== undefined,
		staleTime: realtime ? Number.POSITIVE_INFINITY : 15_000,
		queryKey: ["lines", lineId],
		queryFn: () => client.get(`/lines/${lineId}`).then((response) => response.json<Line>()),
	});

export const GetLineOnlineVehiclesQuery = (lineId?: number) =>
	queryOptions({
		enabled: lineId !== undefined,
		staleTime: 15_000,
		refetchInterval: 5_000,
		queryKey: ["lines", lineId, "online"],
		queryFn: () => client.get(`/lines/${lineId}/online-vehicles`).then((response) => response.json<Vehicle[]>()),
	});

export type LineOnlineJourney = {
	id: string;
	number?: string;
	direction?: "OUTBOUND" | "INBOUND";
	monitoredStop?: string;
	running: boolean;
	atStop: boolean;
	destination?: string;
	departureTime?: string;
	arrivalTime?: string;
};

export const GetLineOnlineJourneysQuery = (lineId: number | undefined, positionTypes: readonly string[]) =>
	queryOptions({
		enabled: lineId !== undefined && positionTypes.length > 0,
		staleTime: 15_000,
		refetchInterval: 5_000,
		queryKey: ["lines", lineId, "online-journeys", positionTypes],
		queryFn: () =>
			client
				.get(`/lines/${lineId}/online-journeys`, { searchParams: { positionTypes: positionTypes.join(",") } })
				.then((response) => response.json<LineOnlineJourney[]>()),
	});

export const GetLineRecentDestinationsQuery = (lineId?: number) =>
	queryOptions({
		enabled: lineId !== undefined,
		staleTime: 15_000,
		refetchInterval: 30_000,
		queryKey: ["lines", lineId, "recent-destinations"],
		queryFn: () => client.get(`/lines/${lineId}/recent-destinations`).then((response) => response.json<string[]>()),
	});

export const GetLinePathQuery = (lineId?: number, realtime = false) =>
	queryOptions({
		enabled: lineId !== undefined && !realtime,
		retry: false,
		staleTime: 120_000,
		queryKey: ["lines", lineId, "path"],
		queryFn: async () => {
			try {
				return await client.get(`/lines/${lineId}/path`).json<LinePath>();
			} catch (error) {
				if (error instanceof HTTPError && error.response.status === 404) return undefined;
				throw error;
			}
		},
	});

export const GetLineVehicleAssignmentsQuery = (lineId: number, date: string) =>
	queryOptions({
		staleTime: 10_000,
		refetchInterval: 10_000,
		queryKey: ["lines", lineId, "vehicle-assignments", date],
		structuralSharing: false,
		queryFn: () =>
			client
				.get(`/lines/${lineId}/vehicle-assignments`, { searchParams: { date } })
				.then((response) => response.json<LineVehicleAssignmentsResponse>()),
	});
