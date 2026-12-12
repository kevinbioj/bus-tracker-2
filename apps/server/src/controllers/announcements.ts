import { findVisibleAnnouncements } from "../core/services/announcement-service.js";
import { hono } from "../server.js";

hono.get("/announcements", async (c) => c.json(await findVisibleAnnouncements()));
