import type {
	VehicleJourneyCallFlags,
	VehicleJourneyLineType,
	VehicleJourneyMarker,
	VehicleJourneyPaths,
} from "@bus-tracker/contracts";
import { keepPreviousData, queryOptions } from "@tanstack/react-query";
import type { LngLatBounds } from "react-map-gl/maplibre";

import { readDisplayedCountryCodes } from "~/components/vehicles-map/displayed-countries";
import {
	type PositionType,
	positionTypes,
	readDisplayedPositionTypes,
} from "~/components/vehicles-map/displayed-position-types";
import type { GirouetteData } from "~/components/vehicles-map/vehicles-markers/popup/girouette";
import { client, toSearchParams } from "./client";
import type { VehicleAirConditioningStatus } from "./vehicles";

export type { VehicleJourneyMarker };

export type DisposeableVehicleJourney = {
	id: string;
	countryCode: string;
	lineId?: number;
	direction?: "OUTBOUND" | "INBOUND";
	destination?: string;
	calls?: Array<{
		/** Heure de départ de l'arrêt — ou heure d'arrivée au terminus, qui n'a pas de départ. */
		aimedTime: string;
		expectedTime?: string;
		/** Heure d'arrivée, renseignée uniquement lorsqu'elle diffère du départ (stationnement). */
		aimedArrivalTime?: string;
		expectedArrivalTime?: string;
		stopRef: string;
		stopName: string;
		stopOrder: number;
		latitude?: number;
		longitude?: number;
		platformName?: string;
		distanceTraveled?: number;
		callStatus: "SCHEDULED" | "UNSCHEDULED" | "SKIPPED";
		flags?: VehicleJourneyCallFlags[];
	}>;
	position: {
		latitude: number;
		longitude: number;
		atStop: boolean;
		type: "GPS" | "COMPUTED";
		distanceTraveled?: number;
		recordedAt: string;
	};
	occupancy?: "LOW" | "MEDIUM" | "HIGH" | "NO_PASSENGERS";
	pathRef?: string;
	/** Course absente du GTFS statique : ses arrêts n'ont pas d'horaire théorique de référence. */
	isAdded?: boolean;
	networkId: number;
	operator?: number;
	line?: { number: string; color?: string; textColor?: string };
	vehicle?: {
		id?: number;
		number: string;
		type?: VehicleJourneyLineType;
		designation?: string;
		airConditioning?: VehicleAirConditioningStatus;
		usbPorts?: boolean;
	};
	missionCode?: string;
	voitureNumber?: string;
	/** Accessibilité de la course en fauteuil roulant. Absent : inconnue. */
	wheelchairAccessible?: boolean;
	/** Acceptation des vélos à bord. Absent : inconnue. */
	bikesAllowed?: boolean;
	serviceDate?: string;
	girouette?: GirouetteData;
	updatedAt: string;
};

export type VehicleJourneyMarkersFilter = {
	/** Réseau imposé par le mode embarqué : il court-circuite les préférences d'affichage. */
	embeddedNetworkId?: number;
	/** Réseau choisi par l'utilisateur depuis le module de filtre. */
	filteredNetworkId?: number;
	lineIds?: number[];
	/**
	 * Course ciblée (`?marker-id=`) : elle est renvoyée quels que soient les filtres et préférences
	 * d'affichage, sans quoi la carte ne trouverait jamais le marqueur sur lequel ouvrir la popup.
	 */
	targetedJourneyId?: string;
};

export type VehicleJourneyMarkersParams = {
	networkId?: number;
	lineIds?: number[];
	positionTypes?: PositionType[];
	countryCodes?: string[];
	includeMarker?: string;
};

export function getVehicleJourneyMarkersParams(
	{ embeddedNetworkId, filteredNetworkId, lineIds, targetedJourneyId }: VehicleJourneyMarkersFilter,
	activeMarkerId: string | null,
): VehicleJourneyMarkersParams {
	const networkId = embeddedNetworkId ?? filteredNetworkId;
	// En mode embarqué seulement : les réglages d'affichage de l'utilisateur ne s'appliquent pas.
	const displayedPositionTypes = embeddedNetworkId ? positionTypes : readDisplayedPositionTypes();

	return {
		networkId,
		lineIds,
		positionTypes: displayedPositionTypes.length < positionTypes.length ? [...displayedPositionTypes] : undefined,
		// Le réseau étant imposé, filtrer par pays serait redondant — et masquerait tout si le pays
		// du réseau se trouve décoché dans les préférences.
		countryCodes: networkId ? undefined : readDisplayedCountryCodes(),
		// Ne pas réintroduire de force un véhicule qui n'appartient pas au filtre demandé — sauf s'il
		// a été explicitement ciblé.
		includeMarker:
			targetedJourneyId ??
			(lineIds === undefined && filteredNetworkId === undefined ? (activeMarkerId ?? undefined) : undefined),
	};
}

export const GetVehicleJourneyMarkersQuery = (
	bounds: LngLatBounds,
	filter: VehicleJourneyMarkersFilter = {},
	realtime = false,
) =>
	queryOptions({
		enabled: !realtime,
		placeholderData: keepPreviousData,
		refetchInterval: realtime ? false : 10_000,
		staleTime: 20_000,
		structuralSharing: false,
		queryKey: ["vehicle-journeys", filter.embeddedNetworkId, filter.filteredNetworkId, filter.lineIds],
		queryFn: () => {
			const { networkId, lineIds, positionTypes, countryCodes, includeMarker } = getVehicleJourneyMarkersParams(
				filter,
				localStorage.getItem("active-feature"),
			);

			return client
				.get("/vehicle-journeys/markers", {
					searchParams: toSearchParams(
						{
							swLat: String(Math.max(bounds.getSouthWest().lat, -90)),
							swLon: String(Math.max(bounds.getSouthWest().lng, -180)),
							neLat: String(Math.min(bounds.getNorthEast().lat, 90)),
							neLon: String(Math.min(bounds.getNorthEast().lng, 180)),
							networkId: networkId ? String(networkId) : undefined,
							positionTypes: positionTypes?.join(","),
							countryCodes: countryCodes?.join(","),
							includeMarker,
						},
						{ lineId: lineIds },
					),
				})
				.then((response) => response.json<{ items: VehicleJourneyMarker[] }>());
		},
	});

export const GetVehicleJourneyQuery = (id: string | null, refetch?: boolean, realtime = false) =>
	queryOptions({
		enabled: id !== null && !realtime,
		retry: false,
		refetchInterval: refetch && !realtime ? 5_000 : undefined,
		staleTime: 10_000,
		queryKey: ["vehicle-journeys", id],
		queryFn: () => client.get(`/vehicle-journeys/${id}`).then((response) => response.json<DisposeableVehicleJourney>()),
	});

/**
 * Tracés d'une course en un seul appel : celui qu'elle suit, et les portions que sa déviation lui
 * fait abandonner.
 *
 * `pathRef` entre dans la clé du cache en guise de version : il change dès que la course emprunte un
 * autre tracé — application ou levée d'une déviation — et les deux tracés sont alors rechargés.
 */
export const GetJourneyPathsQuery = (journeyId?: string, pathRef?: string, realtime = false) =>
	queryOptions({
		enabled: journeyId !== undefined && pathRef !== undefined && !realtime,
		retry: false,
		staleTime: 120_000,
		queryKey: ["vehicle-journeys", journeyId, "paths", pathRef],
		queryFn: () =>
			client.get(`/vehicle-journeys/${journeyId}/paths`).then((response) => response.json<VehicleJourneyPaths>()),
	});

export type ShowcaseJourney = {
	id: string;
	position: { latitude: number; longitude: number };
	stop?: { ref: string; latitude: number; longitude: number };
};

export const fetchShowcaseJourney = (near?: { latitude: number; longitude: number }) =>
	client
		.get("/vehicle-journeys/showcase", {
			searchParams: near !== undefined ? { latitude: near.latitude, longitude: near.longitude } : undefined,
		})
		.then((response) => response.json<ShowcaseJourney>())
		.catch(() => undefined);
