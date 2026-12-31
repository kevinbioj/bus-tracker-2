import { Hono } from "hono";
import { cors } from "hono/cors";
import { createMiddleware } from "hono/factory";

import { adminRoutes } from "./controllers/admin/index.js";
import { announcementRoutes } from "./controllers/announcements.js";
import { dataSourceRoutes } from "./controllers/data-sources.js";
import { editorRoutes } from "./controllers/editors.js";
import { girouetteRoutes } from "./controllers/girouettes.js";
import { journeyActivityRoutes } from "./controllers/journey-activities.js";
import { lineRoutes } from "./controllers/lines.js";
import { liveActivityRoutes } from "./controllers/live-activities.js";
import { networkNoteRoutes } from "./controllers/network-notes.js";
import { networkRoutes } from "./controllers/networks.js";
import { pageHeadRoutes } from "./controllers/page-head.js";
import { pingRoutes } from "./controllers/ping.js";
import { realtimeRoutes } from "./controllers/realtime.js";
import { regionRoutes } from "./controllers/regions.js";
import { sitemapRoutes } from "./controllers/sitemap.js";
import { stopRoutes } from "./controllers/stops.js";
import { vehicleJourneyRoutes } from "./controllers/vehicle-journeys.js";
import { vehicleRoutes } from "./controllers/vehicles.js";
import { redactError } from "./core/database/redact-error.js";
import { RedisUnavailableError } from "./core/redis.js";
import { mcpRoutes } from "./mcp/index.js";
import { allowedOrigins } from "./options.js";

export function createApp() {
	const app = new Hono();

	app.onError((error, c) => {
		if ("getResponse" in error) return error.getResponse();
		if (error instanceof RedisUnavailableError) return c.json({ error: error.message }, 503);
		console.error(redactError(error));
		return c.text("Internal Server Error", 500);
	});

	/**
	 * Journal des seules requêtes en erreur. Les clients rafraîchissent carte, courses et tableaux de
	 * passages toutes les quelques secondes : une ligne par requête noierait le journal, pour un coût
	 * d'écriture qui croît avec l'audience.
	 */
	app.use(
		createMiddleware(async (c, next) => {
			const startedAt = performance.now();
			await next();
			if (c.res.status < 500) return;
			console.error(
				"✘ %s %s %d %dms",
				c.req.method,
				c.req.path,
				c.res.status,
				Math.round(performance.now() - startedAt),
				c.error !== undefined ? redactError(c.error) : "",
			);
		}),
	);

	app.use(cors({ credentials: true, origin: allowedOrigins }));

	app.route("/", announcementRoutes);
	app.route("/", dataSourceRoutes);
	app.route("/", editorRoutes);
	app.route("/", girouetteRoutes);
	app.route("/", journeyActivityRoutes);
	app.route("/", lineRoutes);
	app.route("/", liveActivityRoutes);
	app.route("/", networkNoteRoutes);
	app.route("/", networkRoutes);
	app.route("/", pageHeadRoutes);
	app.route("/", pingRoutes);
	app.route("/", realtimeRoutes);
	app.route("/", regionRoutes);
	app.route("/", sitemapRoutes);
	app.route("/", stopRoutes);
	app.route("/", vehicleJourneyRoutes);
	app.route("/", vehicleRoutes);
	app.route("/admin", adminRoutes);
	app.route("/mcp", mcpRoutes);

	return app;
}
