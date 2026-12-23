import { Hono } from "hono";

import { getMonitoredDataSources } from "../../core/services/data-source-service.js";

export const dataSourceAdminRoutes = new Hono().get("/data-sources", async (c) =>
	c.json(await getMonitoredDataSources()),
);
