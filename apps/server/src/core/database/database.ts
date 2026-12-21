import { readFile } from "node:fs/promises";
import { isMainThread } from "node:worker_threads";
import { SQL } from "bun";
import { drizzle } from "drizzle-orm/bun-sql";

import * as schema from "./schema.js";

const SERVER_POOL_MAX = 32;
const WORKER_POOL_MAX = 16;
const IDLE_TIMEOUT_SECONDS = 30;

let PG_PASSWORD = process.env.PG_PASSWORD;

const PG_PASSWORD_FILE = process.env.PG_PASSWORD_FILE;
if (PG_PASSWORD_FILE !== undefined) {
	PG_PASSWORD = (await readFile(PG_PASSWORD_FILE, "utf-8")).trim();
}

const connection = new SQL({
	hostname: process.env.PG_HOST,
	port: process.env.PG_PORT,
	username: process.env.PG_USER,
	password: PG_PASSWORD,
	database: process.env.PG_DATABASE,
	path: process.env.PG_PATH,
	max: isMainThread ? SERVER_POOL_MAX : WORKER_POOL_MAX,
	idleTimeout: IDLE_TIMEOUT_SECONDS,
});

export const database = drizzle(connection, {
	casing: "snake_case",
	schema,
});
