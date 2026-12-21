import { and, eq } from "drizzle-orm";
import type { Context } from "hono";
import { deleteCookie, getCookie, setCookie } from "hono/cookie";
import { createMiddleware } from "hono/factory";

import { database } from "../../core/database/database.js";
import { type EditorEntity, editorsTable } from "../../core/database/schema.js";
import { canManageNetwork } from "../../core/services/editor-permissions.js";
import { getClientIp } from "../../utils/client-ip.js";
import { httpError } from "../../utils/http-errors.js";

const AUTH_COOKIE_NAME = "auth";
const authCookieOptions = {
	httpOnly: true,
	maxAge: 60 * 60 * 24 * 365,
	path: "/",
	sameSite: "Strict",
	secure: true,
} as const;

const MAX_FAILED_AUTHENTICATIONS = 10;
const FAILED_AUTHENTICATIONS_WINDOW_MS = 15 * 60_000;

const failedAuthentications = new Map<string, { count: number; resetAt: number }>();

setInterval(() => {
	const now = Date.now();
	for (const [ip, entry] of failedAuthentications) {
		if (entry.resetAt <= now) failedAuthentications.delete(ip);
	}
}, FAILED_AUTHENTICATIONS_WINDOW_MS).unref();

function isAuthenticationBlocked(ip: string) {
	const entry = failedAuthentications.get(ip);
	return entry !== undefined && entry.resetAt > Date.now() && entry.count >= MAX_FAILED_AUTHENTICATIONS;
}

function recordFailedAuthentication(ip: string) {
	const now = Date.now();
	const entry = failedAuthentications.get(ip);
	if (entry === undefined || entry.resetAt <= now) {
		failedAuthentications.set(ip, { count: 1, resetAt: now + FAILED_AUTHENTICATIONS_WINDOW_MS });
	} else {
		entry.count += 1;
	}
}

async function authenticateEditor(editorToken: string) {
	const [editor] = await database
		.select()
		.from(editorsTable)
		.where(and(eq(editorsTable.token, editorToken), eq(editorsTable.enabled, true)));

	if (editor === undefined) return undefined;

	editor.lastSeenAt = Temporal.Now.instant();
	await database.update(editorsTable).set({ lastSeenAt: editor.lastSeenAt }).where(eq(editorsTable.id, editor.id));

	return editor;
}

/** Authentifie l'éditeur porteur du jeton et (re)pose son cookie de session. */
export async function signInEditor(c: Context, token: string) {
	const ip = getClientIp(c);
	if (isAuthenticationBlocked(ip)) throw httpError(429, "Too many failed authentication attempts.");

	const editor = await authenticateEditor(token);
	if (editor === undefined) {
		recordFailedAuthentication(ip);
		throw httpError(401, "No editor was found using the supplied token.");
	}

	setCookie(c, AUTH_COOKIE_NAME, token, authCookieOptions);
	return editor;
}

export function signOutEditor(c: Context) {
	deleteCookie(c, AUTH_COOKIE_NAME, { path: authCookieOptions.path, secure: authCookieOptions.secure });
}

export type EditorVariables = { Variables: { editor: EditorEntity } };

export const requireEditor = createMiddleware<EditorVariables>(async (c, next) => {
	const token = getCookie(c, AUTH_COOKIE_NAME) ?? c.req.header("X-Editor-Token");
	if (token === undefined) throw httpError(401, "Please authenticate.");

	c.set("editor", await signInEditor(c, token));
	await next();
});

export function assertCanManageNetwork(editor: EditorEntity, networkId: number, forbiddenMessage: string) {
	if (!canManageNetwork(editor, networkId)) throw httpError(403, forbiddenMessage);
}
