import {
	type EncodedVehicleJourneyPaths,
	encodeJourneyPath,
	encodeLinePath,
	REALTIME_PROTOCOL_VERSION,
	type RealtimeClientMessage,
	type RealtimeJourneyUpdate,
	type RealtimeNearbyWatch,
	type RealtimeServerMessage,
	type RealtimeStopWatch,
	type RealtimeUpdateMessage,
	realtimeClientMessageSchema,
	type VehicleJourneyMarker,
} from "@bus-tracker/contracts";
import { upgradeWebSocket } from "@hono/node-server";
import { Hono } from "hono";
import type { WebSocket } from "ws";

import type { DisposeableVehicleJourney } from "../core/journey.js";
import { RedisUnavailableError, unlessRedisUnavailable } from "../core/redis.js";
import { findLineDetails, findLinePath, type LineDetails } from "../core/services/line-details-service.js";
import {
	buildNearbyDepartures,
	type NearbyDeparturesPayload,
	nearbyKeyOf,
} from "../core/services/nearby-departures-service.js";
import { type ExposedServiceAlert, findJourneyAlerts, findLineAlerts } from "../core/services/service-alert-service.js";
import { onStopAreasInvalidated } from "../core/services/stop-area-service.js";
import {
	buildStopAlerts,
	buildStopDepartures,
	type StopDeparturesPayload,
	stopBoardKeyOf,
} from "../core/services/stop-board-service.js";
import { buildStopMarkers, type StopMarker, type StopMarkersFilter } from "../core/services/stop-markers-service.js";
import { buildJourneyDetails, type JourneyDetails } from "../core/services/vehicle-journey-details.js";
import {
	isMarkerVisible,
	loadLineStyles,
	type MarkersFilter,
	toMarker,
	visibleJourneys,
} from "../core/services/vehicle-journey-markers.js";
import { findJourneyPaths } from "../core/services/vehicle-journey-paths.js";
import { getJourney, onJourneysChanged } from "../core/store/journey-store.js";
import { allowedOrigins } from "../options.js";
import { useCache } from "../utils/use-cache.js";

const FLUSH_INTERVAL_MS = 1_000;
const ALERTS_REFRESH_INTERVAL_MS = 30_000;
const BOARDS_REFRESH_INTERVAL_MS = 5_000;
const HEARTBEAT_INTERVAL_MS = 30_000;
const MAX_BUFFERED_BYTES = 1024 * 1024;
const MAX_BUFFERED_BYTES_HARD = 8 * MAX_BUFFERED_BYTES;

type Payloads = {
	journey: JourneyDetails;
	alert: ExposedServiceAlert;
	line: LineDetails;
	stopMarker: StopMarker;
	stopDepartures: StopDeparturesPayload;
	nearbyDepartures: NearbyDeparturesPayload;
};

type UpdateMessage = RealtimeUpdateMessage<Payloads>;

type Sent = { sent: Map<string, string> };

type JourneyContext = Sent & { journeyId: string; lineId?: number; pathsKey?: string };

type LineContext = Sent & { lineId: number };

type BoardContext<Watch> = Sent & { watch: Watch; key: string };

type Connection = {
	socket: WebSocket;
	markers?: { seq: number; filter: MarkersFilter };
	sentMarkers: Map<string, number>;
	watchedJourney: JourneyContext | null;
	lines: Map<number, LineContext>;
	watchedStop: BoardContext<RealtimeStopWatch> | null;
	watchedNearby: BoardContext<RealtimeNearbyWatch> | null;
	stops: { seq: number; filter: StopMarkersFilter } | null;
	sentStops: Map<string, number>;
	queue: Promise<void>;
	needsResync: boolean;
	isAlive: boolean;
	isCongested: boolean;
};

const connections = new Set<Connection>();

function hasChanged(context: Sent, field: string, value: unknown) {
	const fingerprint = JSON.stringify(value) ?? "";
	if (context.sent.get(field) === fingerprint) return false;
	context.sent.set(field, fingerprint);
	return true;
}

/** Le tableau n'existe pas (station inconnue, filtre invalide) : le client le signale au lieu de l'afficher. */
const UNAVAILABLE = Symbol("unavailable");

async function loadOrSkip<T>(what: string, load: () => Promise<T>) {
	try {
		return await load();
	} catch (error) {
		if (!(error instanceof RedisUnavailableError)) console.error(`✘ Failed to build ${what}:`, error);
		return undefined;
	}
}

const markers = new Map<string, { marker: VehicleJourneyMarker; version: number }>();
let nextMarkerVersion = 1;
let pendingJourneyIds = new Set<string>();
let isFlushing = false;

onJourneysChanged((journeyIds) => {
	for (const journeyId of journeyIds) pendingJourneyIds.add(journeyId);
});

function isSameMarker(a: VehicleJourneyMarker, b: VehicleJourneyMarker) {
	return (
		a.lineNumber === b.lineNumber &&
		a.vehicleNumber === b.vehicleNumber &&
		a.color === b.color &&
		a.fillColor === b.fillColor &&
		a.position.latitude === b.position.latitude &&
		a.position.longitude === b.position.longitude &&
		a.position.bearing === b.position.bearing &&
		a.position.type === b.position.type
	);
}

async function refreshMarkers(journeyIds: Set<string>) {
	const lineStyles = await loadLineStyles(
		journeyIds.values().flatMap((journeyId) => {
			const lineId = getJourney(journeyId)?.lineId;
			return lineId !== undefined ? [lineId] : [];
		}),
	);

	for (const journeyId of journeyIds) {
		const journey = getJourney(journeyId);
		if (journey === undefined) {
			markers.delete(journeyId);
			continue;
		}

		const lineStyle = journey.lineId !== undefined ? lineStyles.get(journey.lineId) : undefined;
		if (journey.lineId !== undefined && lineStyle === undefined && pendingJourneyIds.has(journeyId)) continue;

		const marker = toMarker(journey, lineStyle);
		const known = markers.get(journeyId);
		if (known === undefined || !isSameMarker(known.marker, marker)) {
			markers.set(journeyId, { marker, version: nextMarkerVersion++ });
		}
	}
}

function sendIfVisible(
	connection: Connection,
	journey: DisposeableVehicleJourney | undefined,
	upsert: VehicleJourneyMarker[],
): journey is DisposeableVehicleJourney {
	const filter = connection.markers?.filter;
	const entry = journey !== undefined ? markers.get(journey.id) : undefined;
	if (filter === undefined || journey === undefined || entry === undefined || !isMarkerVisible(journey, filter)) {
		return false;
	}
	if (connection.sentMarkers.get(journey.id) !== entry.version) {
		connection.sentMarkers.set(journey.id, entry.version);
		upsert.push(entry.marker);
	}
	return true;
}

function diffChangedMarkers(connection: Connection, journeyIds: Iterable<string>) {
	const upsert: VehicleJourneyMarker[] = [];
	const remove: string[] = [];
	for (const journeyId of journeyIds) {
		if (!sendIfVisible(connection, getJourney(journeyId), upsert) && connection.sentMarkers.delete(journeyId)) {
			remove.push(journeyId);
		}
	}
	return { upsert, remove };
}

function diffAllMarkers(connection: Connection) {
	const upsert: VehicleJourneyMarker[] = [];
	const remove: string[] = [];
	const visible = connection.markers !== undefined ? visibleJourneys(connection.markers.filter) : [];
	const visibleIds = new Set(
		visible.filter((journey) => sendIfVisible(connection, journey, upsert)).map((journey) => journey.id),
	);
	for (const journeyId of connection.sentMarkers.keys()) {
		if (visibleIds.has(journeyId)) continue;
		connection.sentMarkers.delete(journeyId);
		remove.push(journeyId);
	}
	return { upsert, remove };
}

async function journeyUpdate(journeyId: string): Promise<RealtimeJourneyUpdate<JourneyDetails>> {
	const journey = getJourney(journeyId);
	if (journey === undefined) return { id: journeyId, unavailable: true };

	const details = await loadOrSkip(`details of journey '${journeyId}'`, () => buildJourneyDetails(journey));
	return details !== undefined ? { id: journeyId, details } : { id: journeyId, unavailable: true };
}

function needsJourneyUpdate(connection: Connection, journeyIds: Set<string>) {
	const context = connection.watchedJourney;
	return context !== null && (connection.needsResync || journeyIds.has(context.journeyId));
}

async function buildWatchedJourneyUpdates(journeyIds: Set<string>) {
	const watchedJourneyIds = new Set<string>();
	for (const connection of connections) {
		if (needsJourneyUpdate(connection, journeyIds)) watchedJourneyIds.add(connection.watchedJourney!.journeyId);
	}

	const updates = await Promise.all(watchedJourneyIds.values().map(journeyUpdate));
	return new Map(updates.map((update) => [update.id, update]));
}

const encodedJourneyPaths = useCache<EncodedVehicleJourneyPaths | null>(60_000);

async function lineDetailsOrNull(lineId: number) {
	return (await findLineDetails(lineId)) ?? null;
}

async function encodedLinePath(line: LineDetails) {
	const path = await unlessRedisUnavailable(findLinePath(line).then((path) => path ?? null));
	return path === undefined || path === null ? path : encodeLinePath(path);
}

async function encodedPathsOf(journey: DisposeableVehicleJourney, pathsKey: string) {
	return unlessRedisUnavailable(
		encodedJourneyPaths.getOrLoad(pathsKey, async () => {
			const paths = await findJourneyPaths(journey);
			if (paths === undefined) return null;
			return {
				path: encodeJourneyPath(paths.path),
				cancelled: paths.cancelled !== undefined ? encodeLinePath(paths.cancelled) : undefined,
			};
		}),
	);
}

async function composeJourney(
	message: UpdateMessage,
	context: JourneyContext,
	prebuiltUpdate?: RealtimeJourneyUpdate<JourneyDetails>,
) {
	message.journey = prebuiltUpdate ?? (await journeyUpdate(context.journeyId));

	const journey = getJourney(context.journeyId);
	if (journey === undefined) return;

	if (journey.lineId !== undefined && journey.lineId !== context.lineId) {
		const line = await lineDetailsOrNull(journey.lineId);
		context.lineId = journey.lineId;
		message.lines = [...(message.lines ?? []), { lineId: journey.lineId, line }];
	}

	const pathsKey = `${journey.pathRef}|${journey.cancelledPathRef}`;
	if (journey.pathRef !== undefined && pathsKey !== context.pathsKey) {
		const paths = await encodedPathsOf(journey, pathsKey);
		if (paths !== undefined) {
			context.pathsKey = pathsKey;
			message.journeyPaths = { journeyId: context.journeyId, pathRef: journey.pathRef, paths };
		}
	}

	await composeJourneyAlerts(message, context, journey);
}

async function composeJourneyAlerts(
	message: UpdateMessage,
	context: JourneyContext,
	journey: DisposeableVehicleJourney,
) {
	const items = await findJourneyAlerts(journey);
	if (hasChanged(context, "alerts", items)) message.journeyAlerts = { journeyId: context.journeyId, items };
}

async function composeLine(message: UpdateMessage, context: LineContext) {
	const line = await lineDetailsOrNull(context.lineId);
	message.lines = [...(message.lines ?? []), { lineId: context.lineId, line }];
	if (line === null) return;

	const path = await encodedLinePath(line);
	if (path !== undefined) {
		message.linePaths = [...(message.linePaths ?? []), { lineId: context.lineId, path }];
	}

	await composeLineAlerts(message, context, line);
}

async function composeLineAlerts(message: UpdateMessage, context: LineContext, line: LineDetails) {
	const items = await findLineAlerts(line);
	if (hasChanged(context, "alerts", items)) {
		message.lineAlerts = [...(message.lineAlerts ?? []), { lineId: context.lineId, items }];
	}
}

function hashOf(value: string) {
	let hash = 0x811c9dc5;
	for (let index = 0; index < value.length; index++) {
		hash ^= value.charCodeAt(index);
		hash = Math.imul(hash, 0x01000193);
	}
	return hash >>> 0;
}

async function composeStops(message: UpdateMessage, connection: Connection, seq: number) {
	const subscription = connection.stops;
	if (subscription === null || subscription.seq !== seq) return;

	const { items } = await buildStopMarkers(subscription.filter);
	if (connection.stops !== subscription) return;

	const upsert: StopMarker[] = [];
	const nextRefs = new Set<string>();
	for (const stop of items) {
		nextRefs.add(stop.ref);
		const hash = hashOf(JSON.stringify(stop));
		if (connection.sentStops.get(stop.ref) === hash) continue;
		connection.sentStops.set(stop.ref, hash);
		upsert.push(stop);
	}

	const remove: string[] = [];
	for (const ref of connection.sentStops.keys()) {
		if (nextRefs.has(ref)) continue;
		connection.sentStops.delete(ref);
		remove.push(ref);
	}

	message.stops = { seq, upsert, remove };
}

onStopAreasInvalidated(() => {
	for (const connection of connections) {
		const subscription = connection.stops;
		if (subscription !== null) {
			enqueue(connection, createUpdateMessage(), (message) => composeStops(message, connection, subscription.seq));
		}
	}
});

/** Le client désignait autrefois une seule ligne par `lineId`. */
function lineIdsOf({ lineId, lineIds }: { lineId?: number; lineIds?: number[] }) {
	return lineIds ?? (lineId !== undefined ? [lineId] : undefined);
}

type Board<Watch, Payload> = {
	contextOf: (connection: Connection) => BoardContext<Watch> | null;
	keyOf: (watch: Watch) => string;
	load: (watch: Watch) => Promise<Payload | typeof UNAVAILABLE | undefined>;
	assign: (message: UpdateMessage, watch: Watch, payload: Payload | typeof UNAVAILABLE) => void;
};

const stopBoard: Board<RealtimeStopWatch, StopDeparturesPayload> = {
	contextOf: (connection) => connection.watchedStop,
	keyOf: (watch) => stopBoardKeyOf(watch.ref, watch.direction, lineIdsOf(watch)),
	load: (watch) =>
		loadOrSkip(`departures of stop '${watch.ref}'`, async () => {
			const result = await buildStopDepartures(watch.ref, watch.direction, lineIdsOf(watch));
			return "error" in result ? UNAVAILABLE : result.payload;
		}),
	assign: (message, watch, payload) => {
		message.stopDepartures =
			payload === UNAVAILABLE ? { ...watch, unavailable: true } : { ...watch, departures: payload };
	},
};

const nearbyBoard: Board<RealtimeNearbyWatch, NearbyDeparturesPayload> = {
	contextOf: (connection) => connection.watchedNearby,
	keyOf: nearbyKeyOf,
	load: (watch) => loadOrSkip("nearby departures", () => buildNearbyDepartures(watch)),
	assign: (message, watch, payload) => {
		message.nearbyDepartures =
			payload === UNAVAILABLE ? { ...watch, unavailable: true } : { ...watch, departures: payload };
	},
};

function composeBoard<Watch, Payload extends { at: unknown }>(
	board: Board<Watch, Payload>,
	message: UpdateMessage,
	context: BoardContext<Watch>,
	payload: Payload | typeof UNAVAILABLE,
) {
	const fingerprint = payload === UNAVAILABLE ? "unavailable" : { ...payload, at: undefined };
	if (hasChanged(context, "departures", fingerprint)) board.assign(message, context.watch, payload);
}

async function refreshBoards<Watch, Payload extends { at: unknown }>(board: Board<Watch, Payload>) {
	const watches = new Map<string, Watch>();
	for (const connection of connections) {
		const context = board.contextOf(connection);
		if (context !== null) watches.set(context.key, context.watch);
	}
	if (watches.size === 0) return;

	const results = new Map(
		await Promise.all(watches.entries().map(async ([key, watch]) => [key, await board.load(watch)] as const)),
	);

	for (const connection of connections) {
		const context = board.contextOf(connection);
		const payload = context !== null ? results.get(context.key) : undefined;
		if (context !== null && payload !== undefined) {
			enqueue(connection, createUpdateMessage(), async (message) => composeBoard(board, message, context, payload));
		}
	}
}

async function composeWatchedBoard<Watch, Payload extends { at: unknown }>(
	board: Board<Watch, Payload>,
	message: UpdateMessage,
	context: BoardContext<Watch>,
) {
	const payload = await board.load(context.watch);
	if (payload !== undefined) composeBoard(board, message, context, payload);
}

async function composeStopAlerts(message: UpdateMessage, context: BoardContext<RealtimeStopWatch>) {
	const items = await buildStopAlerts(context.watch.ref);
	if (items !== undefined && hasChanged(context, "alerts", items))
		message.stopAlerts = { ref: context.watch.ref, items };
}

function send(connection: Connection, message: RealtimeServerMessage<Payloads>) {
	const { socket } = connection;
	if (socket.readyState !== socket.OPEN) return;
	if (socket.bufferedAmount > MAX_BUFFERED_BYTES_HARD) {
		socket.terminate();
		return;
	}
	socket.send(JSON.stringify(message));
}

function enqueue(connection: Connection, message: UpdateMessage, compose?: (message: UpdateMessage) => Promise<void>) {
	connection.queue = connection.queue.then(async () => {
		if (compose !== undefined) {
			try {
				await compose(message);
			} catch (error) {
				if (!(error instanceof RedisUnavailableError)) console.error("✘ Failed to compose a realtime update:", error);
			}
		}

		if (Object.keys(message).length <= 2) return;
		message.at = Temporal.Now.instant().toString();
		send(connection, message);
	});
}

function createUpdateMessage(): UpdateMessage {
	return { type: "update", at: "" };
}

function flushConnection(
	connection: Connection,
	journeyIds: Set<string>,
	journeyUpdates: Map<string, RealtimeJourneyUpdate<JourneyDetails>>,
) {
	if (connection.socket.bufferedAmount > MAX_BUFFERED_BYTES) {
		connection.needsResync = true;
		return;
	}

	const context = needsJourneyUpdate(connection, journeyIds) ? connection.watchedJourney : null;
	const resync = connection.needsResync;
	connection.needsResync = false;

	const message = createUpdateMessage();

	if (connection.markers !== undefined) {
		const { upsert, remove } = resync ? diffAllMarkers(connection) : diffChangedMarkers(connection, journeyIds);
		if (upsert.length > 0 || remove.length > 0) {
			message.markers = { seq: connection.markers.seq, upsert, remove };
		}
	}

	enqueue(
		connection,
		message,
		context !== null ? (message) => composeJourney(message, context, journeyUpdates.get(context.journeyId)) : undefined,
	);
}

function refreshAlerts(connection: Connection) {
	const context = connection.watchedJourney;
	const lineContexts = [...connection.lines.values()];
	const stopContext = connection.watchedStop;

	enqueue(connection, createUpdateMessage(), async (message) => {
		if (stopContext !== null) await composeStopAlerts(message, stopContext);

		const journey = context !== null ? getJourney(context.journeyId) : undefined;
		if (context !== null && journey !== undefined) await composeJourneyAlerts(message, context, journey);

		for (const lineContext of lineContexts) {
			const line = await lineDetailsOrNull(lineContext.lineId);
			if (line !== null) await composeLineAlerts(message, lineContext, line);
		}
	});
}

async function flush() {
	if (isFlushing) return;
	if (pendingJourneyIds.size === 0 && !connections.values().some((connection) => connection.needsResync)) return;

	isFlushing = true;
	const journeyIds = pendingJourneyIds;
	pendingJourneyIds = new Set();

	try {
		await refreshMarkers(journeyIds);
		const journeyUpdates = await buildWatchedJourneyUpdates(journeyIds);
		for (const connection of connections) flushConnection(connection, journeyIds, journeyUpdates);
	} catch (error) {
		for (const journeyId of journeyIds) pendingJourneyIds.add(journeyId);
		console.error("✘ Failed to flush realtime updates:", error);
	} finally {
		isFlushing = false;
	}
}

setInterval(flush, FLUSH_INTERVAL_MS).unref();

setInterval(() => {
	for (const connection of connections) refreshAlerts(connection);
}, ALERTS_REFRESH_INTERVAL_MS).unref();

let isRefreshingBoards = false;

setInterval(() => {
	if (isRefreshingBoards) return;
	isRefreshingBoards = true;
	Promise.all([refreshBoards(stopBoard), refreshBoards(nearbyBoard)])
		.catch((error) => console.error("✘ Failed to refresh departure boards:", error))
		.finally(() => {
			isRefreshingBoards = false;
		});
}, BOARDS_REFRESH_INTERVAL_MS).unref();

setInterval(() => {
	for (const connection of connections) {
		const isCongested = connection.socket.bufferedAmount > MAX_BUFFERED_BYTES;
		if (!connection.isAlive || (isCongested && connection.isCongested)) {
			connection.socket.terminate();
			continue;
		}
		connection.isAlive = false;
		connection.isCongested = isCongested;
		connection.socket.ping();
	}
}, HEARTBEAT_INTERVAL_MS).unref();

setInterval(() => {
	console.log("► %d realtime connection(s) open.", connections.size);
}, 60_000).unref();

function watchBoard<Watch, Payload>(board: Board<Watch, Payload>, watch: Watch | null): BoardContext<Watch> | null {
	return watch !== null ? { watch, key: board.keyOf(watch), sent: new Map() } : null;
}

function handleMessage(connection: Connection, message: RealtimeClientMessage) {
	switch (message.type) {
		case "subscribe-markers": {
			const { type: _, seq, ...filter } = message;
			connection.markers = { seq, filter };

			const subscribedLineIds = new Set(filter.lineIds ?? []);
			for (const lineId of connection.lines.keys()) {
				if (!subscribedLineIds.has(lineId)) connection.lines.delete(lineId);
			}

			const addedLines: LineContext[] = [];
			for (const lineId of subscribedLineIds) {
				if (connection.lines.has(lineId)) continue;
				const context: LineContext = { lineId, sent: new Map() };
				connection.lines.set(lineId, context);
				addedLines.push(context);
			}

			const update = createUpdateMessage();
			update.markers = { seq, ...diffAllMarkers(connection) };
			enqueue(
				connection,
				update,
				addedLines.length > 0
					? async (update) => {
							for (const context of addedLines) await composeLine(update, context);
						}
					: undefined,
			);
			return;
		}

		case "subscribe-stops": {
			const { seq, subscription } = message;
			if (subscription === null) {
				connection.stops = null;
				connection.sentStops.clear();
				return;
			}

			const { lineId, lineIds, ...filter } = subscription;
			connection.stops = { seq, filter: { ...filter, lineIds: lineIdsOf({ lineId, lineIds }) } };
			enqueue(connection, createUpdateMessage(), (update) => composeStops(update, connection, seq));
			return;
		}

		case "watch-stop": {
			const context = watchBoard(stopBoard, message.stop);
			connection.watchedStop = context;
			if (context !== null) {
				enqueue(connection, createUpdateMessage(), async (update) => {
					await composeWatchedBoard(stopBoard, update, context);
					await composeStopAlerts(update, context);
				});
			}
			return;
		}

		case "watch-nearby": {
			const context = watchBoard(nearbyBoard, message.position);
			connection.watchedNearby = context;
			if (context !== null) {
				enqueue(connection, createUpdateMessage(), (update) => composeWatchedBoard(nearbyBoard, update, context));
			}
			return;
		}

		default: {
			const context = message.id !== null ? { journeyId: message.id, sent: new Map() } : null;
			connection.watchedJourney = context;
			if (context !== null) enqueue(connection, createUpdateMessage(), (update) => composeJourney(update, context));
		}
	}
}

export function closeRealtimeConnections() {
	for (const connection of connections) connection.socket.close(1012, "Server restarting");
}

export const realtimeRoutes = new Hono().get(
	"/ws",
	async (c, next) => {
		const origin = c.req.header("origin");
		if (origin !== undefined && !allowedOrigins.includes(origin)) return c.text("Origin not allowed.", 403);
		await next();
	},
	upgradeWebSocket(() => {
		let connection: Connection | undefined;

		return {
			onOpen(_, ws) {
				const socket = ws.raw as WebSocket;
				const openedConnection: Connection = {
					socket,
					sentMarkers: new Map(),
					watchedJourney: null,
					lines: new Map(),
					watchedStop: null,
					watchedNearby: null,
					stops: null,
					sentStops: new Map(),
					queue: Promise.resolve(),
					needsResync: false,
					isAlive: true,
					isCongested: false,
				};
				socket.on("pong", () => {
					openedConnection.isAlive = true;
				});
				connection = openedConnection;
				connections.add(openedConnection);
				send(openedConnection, { type: "hello", version: REALTIME_PROTOCOL_VERSION });
			},
			onMessage(event) {
				if (connection === undefined || typeof event.data !== "string") return;

				let payload: unknown;
				try {
					payload = JSON.parse(event.data);
				} catch {
					connection.socket.close(1007, "Invalid JSON.");
					return;
				}

				const result = realtimeClientMessageSchema.safeParse(payload);
				if (!result.success) {
					connection.socket.close(1008, "Invalid message.");
					return;
				}

				handleMessage(connection, result.data);
			},
			onClose() {
				if (connection !== undefined) connections.delete(connection);
			},
		};
	}),
);
