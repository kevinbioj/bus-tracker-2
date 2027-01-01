import { vehicleJourneyLineTypes } from "@bus-tracker/contracts";
import { type InferSelectModel, sql } from "drizzle-orm";
import {
	boolean,
	char,
	customType,
	date,
	index,
	integer,
	pgTable,
	primaryKey,
	serial,
	smallint,
	text,
	uniqueIndex,
	varchar,
} from "drizzle-orm/pg-core";

export const timestamp = customType<{
	data: Temporal.Instant;
	driverData: Date;
	config: { precision?: number };
}>({
	dataType(config) {
		const precision = config?.precision === undefined ? "" : ` (${config.precision})`;
		return `timestamp${precision}`;
	},
	fromDriver(value) {
		return Temporal.Instant.fromEpochMilliseconds(value.getTime());
	},
	toDriver(value) {
		return new Date(value.epochMilliseconds);
	},
});

export const json = customType<{ data: unknown; driverData: unknown }>({ dataType: () => "json" });

export const jsonb = customType<{ data: unknown; driverData: unknown }>({ dataType: () => "jsonb" });

export const regionsTable = pgTable("region", {
	id: serial("id").primaryKey(),
	name: jsonb("name").$type<Record<string, string>>().notNull(),
	sortOrder: integer("sort_order").notNull().unique(),
});

export type RegionEntity = InferSelectModel<typeof regionsTable>;

export const networkActivityLevels = ["LINE", "JOURNEY", "JOURNEY_CALLS"] as const;

export type NetworkActivityLevel = (typeof networkActivityLevels)[number];

export const networksTable = pgTable("network", {
	id: serial("id").primaryKey(),
	ref: varchar("ref").notNull().unique(),
	name: varchar("name").notNull(),
	authority: varchar("authority"),
	/** Code pays ISO 3166-1 alpha-2 du réseau, utilisé pour filtrer les véhicules affichés. */
	countryCode: char("country_code", { length: 2 }).notNull().default("FR"),
	timezone: varchar("timezone").notNull().default("Europe/Paris"),
	logoHref: varchar("logo_href"),
	darkModeLogoHref: varchar("dark_mode_logo_href"),
	color: char("color", { length: 6 }),
	textColor: char("text_color", { length: 6 }),
	hasVehiclesFeature: boolean("has_vehicles_feature").notNull().default(false),
	activityLevel: varchar("activity_level", { enum: networkActivityLevels, length: 16 }).notNull().default("LINE"),
	regionId: integer("region_id").references(() => regionsTable.id),
	embedMapCenter: jsonb("embed_map_center"),
	featuredOrder: integer("featured_order"),
});

export type NetworkEntity = InferSelectModel<typeof networksTable>;

export const operatorsTable = pgTable("operator", {
	id: serial("id").primaryKey(),
	networkId: integer("network_id")
		.notNull()
		.references(() => networksTable.id),
	ref: varchar("ref").notNull().unique(),
	name: varchar("name").notNull(),
	logoHref: varchar("logo_href"),
	sortOrder: integer("sort_order").notNull().default(0),
});

export type OperatorEntity = InferSelectModel<typeof operatorsTable>;

export const linesTable = pgTable(
	"line",
	{
		id: serial("id").primaryKey(),
		networkId: integer("network_id")
			.notNull()
			.references(() => networksTable.id),
		references: varchar("ref").array(),
		number: varchar("number").notNull(),
		girouetteNumber: varchar("girouette_number"),
		cartridgeHref: varchar("cartridge_href"),
		color: char("color", { length: 6 }),
		textColor: char("text_color", { length: 6 }),
		type: varchar("type", { enum: vehicleJourneyLineTypes, length: 32 }),
		sortOrder: integer("sort_order"),
		archivedAt: timestamp("archived_at"),
	},
	(table) => [index("network_idx").on(table.networkId), index("line_ref_gin_idx").using("gin", table.references)],
);

export type LineEntity = InferSelectModel<typeof linesTable>;

export const girouettesTable = pgTable(
	"girouette",
	{
		id: serial("id").primaryKey(),
		networkId: integer("network_id")
			.notNull()
			.references(() => networksTable.id),
		lineId: integer("line_id").references(() => linesTable.id),
		directionId: smallint("direction_id"),
		destinations: varchar("destinations").array(),
		data: json("data").notNull(),
		enabled: boolean("enabled").notNull().default(true),
	},
	// La fiche d'une course cherche sa girouette par réseau et ligne à chaque rafraîchissement.
	(table) => [index("girouette_network_line_index").on(table.networkId, table.lineId)],
);

export type GirouetteEntity = InferSelectModel<typeof girouettesTable>;

export const vehicleArchiveReasons = ["FAILURE", "FIRE", "RETIRED", "SOLD", "TRANSFER", "OTHER"] as const;
export const vehicleAirConditioningStatuses = ["PRESENT", "OUT_OF_SERVICE", "ABSENT"] as const;

export const vehiclesTable = pgTable(
	"vehicle",
	{
		id: serial("id").primaryKey(),
		networkId: integer("network_id")
			.notNull()
			.references(() => networksTable.id),
		operatorId: integer("operator_id").references(() => operatorsTable.id),
		ref: varchar("ref").notNull(),
		type: varchar("type", {
			enum: vehicleJourneyLineTypes,
			length: 32,
		}).default("UNKNOWN"),
		number: varchar("number").notNull(),
		designation: varchar("designation"),
		tcId: integer("tc_id"),
		airConditioning: varchar("air_conditioning", {
			enum: vehicleAirConditioningStatuses,
			length: 32,
		}),
		usbPorts: boolean("usb_ports"),
		lastSeenAt: timestamp("last_seen_at", { precision: 0 }),
		archivedAt: timestamp("archived_at", { precision: 0 }),
		archivedFor: varchar("archived_for", { enum: vehicleArchiveReasons }),
	},
	// L'index unique sert aussi les recherches par réseau seul : un index sur `network_id` ferait doublon.
	(table) => [uniqueIndex("vehicle_network_ref_unique_index").on(table.networkId, table.ref)],
);

export type VehicleEntity = InferSelectModel<typeof vehiclesTable>;

export const vehicleReportFields = ["airConditioning"] as const;
export const vehicleReportStatuses = ["PENDING", "APPLIED", "IGNORED"] as const;

export const vehicleReportsTable = pgTable(
	"vehicle_report",
	{
		id: serial("id").primaryKey(),
		vehicleId: integer("vehicle_id")
			.notNull()
			.references(() => vehiclesTable.id),
		field: varchar("field", { enum: vehicleReportFields, length: 64 }).notNull(),
		value: varchar("value", { length: 64 }).notNull(),
		reporterHash: varchar("reporter_hash", { length: 64 }).notNull(),
		status: varchar("status", { enum: vehicleReportStatuses, length: 32 }).notNull().default("PENDING"),
		createdAt: timestamp("created_at").notNull().default(sql`now()`),
		appliedAt: timestamp("applied_at"),
	},
	(table) => [
		index("vehicle_report_vehicle_field_status_index").on(table.vehicleId, table.field, table.status),
		index("vehicle_report_reporter_index").on(table.reporterHash),
	],
);

export type VehicleReportEntity = InferSelectModel<typeof vehicleReportsTable>;

export const lineActivitiesTable = pgTable(
	"line_activity",
	{
		id: serial("id").primaryKey(),
		vehicleId: integer("vehicle_id")
			.notNull()
			.references(() => vehiclesTable.id),
		lineId: integer("line_id")
			.notNull()
			.references(() => linesTable.id),
		serviceDate: date("service_date", { mode: "string" }).notNull(),
		startedAt: timestamp("started_at", { precision: 0 }).notNull(),
		updatedAt: timestamp("updated_at", { precision: 0 }).notNull(),
	},
	// `updated_at` n'est volontairement dans aucun index : réécrit à chaque passage d'un véhicule, il
	// empêcherait PostgreSQL de mettre la ligne à jour sur place (HOT), et chaque écriture devrait
	// alors toucher tous les index de la table.
	(table) => [
		index("line_activity_line_service_date_index").on(table.lineId, table.serviceDate),
		index("line_activity_vehicle_service_date_index").on(table.vehicleId, table.serviceDate),
		// L'activité à prolonger est la dernière démarrée du couple : ses activités se succèdent sans se chevaucher.
		index("line_activity_vehicle_line_started_at_index").on(table.vehicleId, table.lineId, table.startedAt),
	],
);

export type LineActivityEntity = InferSelectModel<typeof lineActivitiesTable>;

export const journeyStopsTable = pgTable(
	"journey_stop",
	{
		id: serial("id").primaryKey(),
		networkId: integer("network_id")
			.notNull()
			.references(() => networksTable.id),
		ref: varchar("ref").notNull(),
		name: varchar("name").notNull(),
	},
	(table) => [uniqueIndex("journey_stop_network_ref_name_unique_index").on(table.networkId, table.ref, table.name)],
);

export type JourneyStopEntity = InferSelectModel<typeof journeyStopsTable>;

export const journeyActivitiesTable = pgTable(
	"journey_activity",
	{
		id: serial("id").notNull(),
		vehicleId: integer("vehicle_id")
			.notNull()
			.references(() => vehiclesTable.id),
		lineId: integer("line_id")
			.notNull()
			.references(() => linesTable.id),
		serviceDate: date("service_date", { mode: "string" }).notNull(),
		directionId: smallint("direction_id"),
		originStopId: integer("origin_stop_id").references(() => journeyStopsTable.id),
		terminusStopId: integer("terminus_stop_id").references(() => journeyStopsTable.id),
		departureMinute: smallint("departure_minute"),
		arrivalMinute: smallint("arrival_minute"),
		firstSeenMinute: smallint("first_seen_minute").notNull(),
		lastSeenMinute: smallint("last_seen_minute").notNull(),
		passedUntilOrder: smallint("passed_until_order"),
		tripId: varchar("trip_id").notNull(),
		voitureNumber: varchar("voiture_number"),
		callOrders: smallint("call_orders").array(),
		callStopIds: integer("call_stop_ids").array(),
		callAimedMinutes: smallint("call_aimed_minutes").array(),
		callObservedMinutes: smallint("call_observed_minutes").array(),
		callSkippedOrders: smallint("call_skipped_orders").array(),
	},
	(table) => [
		primaryKey({ columns: [table.id, table.serviceDate] }),
		uniqueIndex("journey_activity_vehicle_service_date_trip_unique_index").on(
			table.vehicleId,
			table.serviceDate,
			table.tripId,
		),
		index("journey_activity_line_service_date_index").on(table.lineId, table.serviceDate),
	],
);

export type JourneyActivityEntity = InferSelectModel<typeof journeyActivitiesTable>;

export const lineDestinationsTable = pgTable(
	"line_destination",
	{
		lineId: integer("line_id")
			.notNull()
			.references(() => linesTable.id),
		destination: varchar("destination").notNull(),
		lastSeenAt: timestamp("last_seen_at", { precision: 0 }).notNull(),
	},
	(table) => [primaryKey({ columns: [table.lineId, table.destination] })],
);

/**
 * Inventaire des sources de données consommées par les providers, publié par ceux-ci et affiché
 * en attributions. Une source alimente un ou plusieurs réseaux : le rattachement se fait par
 * référence de réseau plutôt que par clé étrangère, un provider pouvant tourner avant que le
 * réseau correspondant n'existe en base.
 */
export const dataSourcesTable = pgTable(
	"data_source",
	{
		id: serial("id").primaryKey(),
		kind: varchar("kind", { length: 32 }).notNull(),
		providerId: varchar("provider_id").notNull(),
		sourceId: varchar("source_id").notNull(),
		networkRefs: varchar("network_refs").array().notNull(),
		/** `{ href, lastModified, importedAt }` du flux GTFS théorique. */
		staticFeed: jsonb("static_feed").notNull(),
		/** `[{ href, entityTypes }]` des flux GTFS-RT. */
		realtimeFeeds: jsonb("realtime_feeds").notNull(),
		equipmentFeeds: jsonb("equipment_feeds").notNull().default([]),
		license: jsonb("license"),
		authenticated: boolean("authenticated").notNull().default(false),
		/**
		 * Retire la source des attributions publiées. Renseigné à la main : les providers republient
		 * leur inventaire en continu sans jamais toucher à ce drapeau.
		 */
		hidden: boolean("hidden").notNull().default(false),
		firstSeenAt: timestamp("first_seen_at").notNull().default(sql`now()`),
		lastSeenAt: timestamp("last_seen_at").notNull(),
	},
	(table) => [
		uniqueIndex("data_source_provider_source_unique_index").on(table.providerId, table.sourceId),
		index("data_source_network_refs_gin_index").using("gin", table.networkRefs),
	],
);

export type DataSourceEntity = InferSelectModel<typeof dataSourcesTable>;

export const announcementType = ["INFO", "OUTAGE"] as const;

export const announcementsTable = pgTable("announcement", {
	id: serial("id").primaryKey(),
	title: varchar("title").notNull(),
	content: text("content"),
	type: varchar({ enum: announcementType }).notNull().default("INFO"),
	publishedAt: timestamp("published_at"),
	expiresAt: timestamp("expires_at"),
	updatedAt: timestamp("updated_at").notNull().default(sql`now()`),
	createdAt: timestamp("created_at").notNull().default(sql`now()`),
});

export type AnnouncementEntity = InferSelectModel<typeof announcementsTable>;

export const networkNotesTable = pgTable(
	"network_note",
	{
		id: serial("id").primaryKey(),
		networkId: integer("network_id")
			.notNull()
			.references(() => networksTable.id, { onDelete: "cascade" }),
		title: varchar("title").notNull(),
		content: text("content"),
		sortOrder: integer("sort_order").notNull().default(0),
		updatedAt: timestamp("updated_at").notNull().default(sql`now()`),
		createdAt: timestamp("created_at").notNull().default(sql`now()`),
	},
	(table) => [index("network_note_network_index").on(table.networkId, table.sortOrder)],
);

export type NetworkNoteEntity = InferSelectModel<typeof networkNotesTable>;

export const editorRoles = ["ADMIN", "EDITOR"] as const;

export type EditorRole = (typeof editorRoles)[number];

export const editorsTable = pgTable("editor", {
	id: serial("id").primaryKey(),
	username: varchar().notNull(),
	discordId: varchar("discord_id"),
	token: varchar().unique().notNull(),
	enabled: boolean().default(true),
	role: varchar({ enum: editorRoles }).notNull().default("EDITOR"),
	manageableNetworks: json("manageable_networks").$type<number[]>().notNull().default([]),
	lastSeenAt: timestamp("last_seen_at"),
	createdAt: timestamp("created_at").notNull().default(sql`now()`),
});

export type EditorEntity = InferSelectModel<typeof editorsTable>;

export const editionLogsTable = pgTable("edition_log", {
	id: serial("id").primaryKey(),
	editorId: integer("editor_id").references(() => editorsTable.id, { onDelete: "set null" }),
	networkId: integer("network_id")
		.notNull()
		.references(() => networksTable.id),
	lineId: integer("line_id").references(() => linesTable.id),
	vehicleId: integer("vehicle_id").references(() => vehiclesTable.id),
	updatedFields: json("updated_fields").notNull(),
	recordedAt: timestamp("recorded_at").notNull().default(sql`now()`),
});

export type EditionLogEntity = InferSelectModel<typeof editionLogsTable>;
