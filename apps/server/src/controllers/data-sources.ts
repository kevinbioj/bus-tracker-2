import { Hono } from "hono";
import * as z from "zod";

import { getNetworkDataSourceIssues, getNetworkDataSources } from "../core/services/data-source-service.js";
import { createParamValidator, idSchema } from "../utils/validator-helpers.js";

export const dataSourceRoutes = new Hono()
	.get("/data-sources", async (c) => c.json(await getNetworkDataSources()))
	.get("/data-sources/issues", async (c) => c.json(await getNetworkDataSourceIssues()))
	.get("/networks/:id/data-sources", createParamValidator(z.object({ id: idSchema })), async (c) => {
		const { id } = c.req.valid("param");
		const entry = (await getNetworkDataSources()).find(({ network }) => network.id === id);
		return c.json(entry?.sources ?? []);
	});
