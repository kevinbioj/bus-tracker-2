import { Hono } from "hono";

import { findVisibleAnnouncements } from "../core/services/announcement-service.js";

export const announcementRoutes = new Hono().get("/announcements", async (c) =>
	c.json(await findVisibleAnnouncements()),
);
