import {
	type DataSourceLicense,
	type DataSourceRealtimeFeed,
	type DataSourceStaticFeed,
	getVehicleJourneyPositionType,
} from "@bus-tracker/contracts";
import { and, asc, count, eq, isNull } from "drizzle-orm";
import * as z from "zod";

import { database } from "../../../core/database/database.js";
import { linesTable, operatorsTable } from "../../../core/database/schema.js";
import { getNetworkDataSources } from "../../../core/services/data-source-service.js";
import { resolveEmbeds } from "../../../core/services/embed-service.js";
import { findNetworkNotes } from "../../../core/services/network-note-service.js";
import { journeyStore } from "../../../core/store/journey-store.js";
import { idSchema } from "../../../utils/validator-helpers.js";
import { defineTool } from "../../define-tool.js";
import { getNetwork } from "../../lookups/networks.js";
import { stripHtml } from "../../presenters/alert.js";
import { networkUrl } from "../../presenters/links.js";
import { nowIn, toLocalTime } from "../../presenters/time.js";

export const getNetworkTool = defineTool({
	name: "get_network",
	title: "Network details",
	description:
		"Details of a network: authority, region, operators, number of active lines, real-time tracking quality right now (GPS vs timetable-estimated journeys), the open data feeds it is built from (with freshness and licence) and explanatory notes from the Bus Tracker team about network-specific quirks (e.g. a line that is not located in one direction).",
	icon: "network",
	input: z.object({
		networkId: idSchema.describe("Network id from search_networks."),
	}),
	output: z.object({
		now: z.string(),
		networkId: z.number(),
		name: z.string(),
		authority: z.string().nullable(),
		region: z.string().nullable(),
		countryCode: z.string(),
		timezone: z.string(),
		hasFleetData: z.boolean(),
		activeLineCount: z.number(),
		operators: z.array(z.object({ operatorId: z.number(), name: z.string() })),
		realtime: z.object({
			trackedJourneys: z.number(),
			gpsJourneys: z.number(),
			estimatedJourneys: z.number(),
			scheduledJourneys: z.number(),
			vehiclesInService: z.number(),
		}),
		dataSources: z.array(
			z.object({
				kind: z.string(),
				staticFeed: z.object({
					href: z.string(),
					lastModified: z.string().nullable().optional(),
					importedAt: z.string().optional(),
				}),
				realtimeFeeds: z.array(z.object({ href: z.string(), entityTypes: z.array(z.string()).optional() })),
				license: z.object({ name: z.string(), url: z.string().optional() }).nullable(),
				authenticated: z.boolean(),
				lastSeenAt: z.string(),
			}),
		),
		notes: z.array(z.object({ title: z.string(), content: z.string().nullable() })),
		url: z.string(),
	}),
	handler: async ({ networkId }) => {
		const network = await getNetwork(networkId);

		const [operators, [lineCount], networkDataSources, notes] = await Promise.all([
			database
				.select({ operatorId: operatorsTable.id, name: operatorsTable.name })
				.from(operatorsTable)
				.where(eq(operatorsTable.networkId, networkId))
				.orderBy(asc(operatorsTable.sortOrder), asc(operatorsTable.name)),
			database
				.select({ value: count() })
				.from(linesTable)
				.where(and(eq(linesTable.networkId, networkId), isNull(linesTable.archivedAt))),
			getNetworkDataSources(),
			findNetworkNotes(networkId),
		]);
		const resolveContent = await resolveEmbeds(notes.map(({ content }) => content));

		const journeys = journeyStore
			.values()
			.filter((journey) => journey.networkId === networkId)
			.toArray();
		const positionTypes = journeys.map(getVehicleJourneyPositionType);
		const sources = networkDataSources.find((entry) => entry.network.id === networkId)?.sources ?? [];

		return {
			now: nowIn(network.timezone),
			networkId: network.id,
			name: network.name,
			authority: network.authority,
			region: network.region,
			countryCode: network.countryCode,
			timezone: network.timezone,
			hasFleetData: network.hasVehiclesFeature,
			activeLineCount: lineCount?.value ?? 0,
			operators,
			realtime: {
				trackedJourneys: journeys.length,
				gpsJourneys: positionTypes.filter((type) => type === "GPS").length,
				estimatedJourneys: positionTypes.filter((type) => type === "ESTIMATED").length,
				scheduledJourneys: positionTypes.filter((type) => type === "SCHEDULED").length,
				vehiclesInService: new Set(journeys.flatMap((journey) => journey.vehicle?.id ?? [])).size,
			},
			dataSources: sources.map((source) => ({
				kind: source.kind,
				staticFeed: source.staticFeed as DataSourceStaticFeed,
				realtimeFeeds: source.realtimeFeeds as DataSourceRealtimeFeed[],
				license: source.license as DataSourceLicense | null,
				authenticated: source.authenticated,
				lastSeenAt: toLocalTime(source.lastSeenAt, network.timezone),
			})),
			notes: notes.map(({ title, content }) => ({
				title,
				content: stripHtml(resolveContent(content) ?? undefined) ?? null,
			})),
			url: networkUrl(network.id),
		};
	},
});
