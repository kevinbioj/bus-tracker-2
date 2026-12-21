import { and, eq, exists } from "drizzle-orm";
import { type Context, Hono } from "hono";

import { database } from "../core/database/database.js";
import { lineActivitiesTable, linesTable } from "../core/database/schema.js";
import { activeLineCondition } from "../core/lines.js";
import { siteUrl } from "../options.js";
import { useCache } from "../utils/use-cache.js";

const MAX_URLS_PER_SITEMAP = 50_000;
const SITEMAP_TTL = 60 * 60 * 1000;

const sitemapSections = ["pages", "map"] as const;
const sitemapFilePattern = new RegExp(`^(${sitemapSections.join("|")})-([1-9]\\d*)\\.xml$`);

type SitemapSection = (typeof sitemapSections)[number];
type SitemapEntry = { path: string; lastModified?: string };

const sectionsCache = useCache<Record<SitemapSection, SitemapEntry[]>>(SITEMAP_TTL);

function loadSections() {
	return sectionsCache.getOrLoad("sections", computeSections);
}

async function computeSections() {
	const networks = await database
		.selectDistinct({ id: linesTable.networkId })
		.from(linesTable)
		.where(
			and(
				activeLineCondition(),
				exists(
					database
						.select({ id: lineActivitiesTable.id })
						.from(lineActivitiesTable)
						.where(eq(lineActivitiesTable.lineId, linesTable.id)),
				),
			),
		)
		.orderBy(linesTable.networkId);

	const sections: Record<SitemapSection, SitemapEntry[]> = {
		pages: [{ path: "/" }, { path: "/data" }, { path: "/attributions" }],
		map: networks.map(({ id }) => ({ path: `/?network-id=${id}` })),
	};

	return sections;
}

const xmlResponse = (c: Context, lines: string[]) =>
	c.body(['<?xml version="1.0" encoding="UTF-8"?>', ...lines, ""].join("\n"), 200, {
		"Cache-Control": "public, max-age=3600",
		"Content-Type": "application/xml; charset=utf-8",
	});

export const sitemapRoutes = new Hono()
	.get("/sitemap.xml", async (c) => {
		const sections = await loadSections();
		const files = sitemapSections.flatMap((section) =>
			Array.from(
				{ length: Math.ceil(sections[section].length / MAX_URLS_PER_SITEMAP) },
				(_, index) => `${siteUrl}/sitemaps/${section}-${index + 1}.xml`,
			),
		);

		return xmlResponse(c, [
			'<sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
			...files.map((loc) => `<sitemap><loc>${loc}</loc></sitemap>`),
			"</sitemapindex>",
		]);
	})
	.get("/sitemaps/:file", async (c) => {
		const match = sitemapFilePattern.exec(c.req.param("file"));
		if (match === null) return c.notFound();

		const section = match[1] as SitemapSection;
		const page = Number(match[2]);
		const entries = (await loadSections())[section].slice(
			(page - 1) * MAX_URLS_PER_SITEMAP,
			page * MAX_URLS_PER_SITEMAP,
		);
		if (entries.length === 0) return c.notFound();

		return xmlResponse(c, [
			'<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
			...entries.map(
				({ path, lastModified }) =>
					`<url><loc>${siteUrl}${path}</loc>${lastModified === undefined ? "" : `<lastmod>${lastModified}</lastmod>`}</url>`,
			),
			"</urlset>",
		]);
	});
