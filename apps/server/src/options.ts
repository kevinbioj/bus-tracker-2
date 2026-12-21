import { parseArgs } from "node:util";

const { values } = parseArgs({
	options: {
		port: {
			type: "string",
			default: process.env.PORT ?? "8080",
			short: "p",
		},
		"site-url": {
			type: "string",
			default: process.env.SITE_URL ?? "https://bus-tracker.fr",
		},
	},
	strict: true,
});

const port = +values.port;

if (Number.isNaN(port) || port < 0 || port > 65535) {
	throw new Error(`Unable to parse '${values.port}' to a port number.`);
}

const siteUrl = values["site-url"].replace(/\/+$/, "");

const allowedOrigins = [
	"https://bus-tracker.fr",
	"https://www.bus-tracker.fr",
	"https://dev.bus-tracker.fr",
	"http://localhost:3000",
	"http://localhost:4173",
];

export { allowedOrigins, port, siteUrl };
