import { mutationOptions, queryOptions } from "@tanstack/react-query";

import { client } from "~/api/client";
import { type Editor, getLegacyEditorHeaders } from "~/api/editors";

export type AdminEditor = Editor & {
	discordId: string | null;
	enabled: boolean;
};

export type EditorInput = {
	username: string;
	discordId: string | null;
	enabled: boolean;
	networkIds: number[];
};

export type EditorWithToken = {
	editor: AdminEditor;
	token: string;
};

export const adminEditorsKey = ["admin", "editors"] as const;

export const GetAdminEditorsQuery = queryOptions({
	queryKey: adminEditorsKey,
	queryFn: () => client.get("/admin/editors", { headers: getLegacyEditorHeaders() }).json<AdminEditor[]>(),
});

export const GetAdminEditorQuery = (editorId: number) =>
	queryOptions({
		queryKey: [...adminEditorsKey, editorId],
		queryFn: () => client.get(`/admin/editors/${editorId}`, { headers: getLegacyEditorHeaders() }).json<AdminEditor>(),
	});

export const CreateEditorMutation = mutationOptions({
	mutationFn: (json: EditorInput) =>
		client.post("/admin/editors", { headers: getLegacyEditorHeaders(), json }).json<EditorWithToken>(),
});

export const UpdateEditorMutation = (editorId: number) =>
	mutationOptions({
		mutationFn: (json: Partial<EditorInput>) =>
			client.patch(`/admin/editors/${editorId}`, { headers: getLegacyEditorHeaders(), json }).json<AdminEditor>(),
	});

export const RegenerateEditorTokenMutation = (editorId: number) =>
	mutationOptions({
		mutationFn: () =>
			client.post(`/admin/editors/${editorId}/token`, { headers: getLegacyEditorHeaders() }).json<EditorWithToken>(),
	});

export const DeleteEditorMutation = (editorId: number) =>
	mutationOptions({
		mutationFn: async () => {
			await client.delete(`/admin/editors/${editorId}`, { headers: getLegacyEditorHeaders() });
		},
	});

export const DeleteEditorsMutation = mutationOptions({
	mutationFn: (ids: number[]) =>
		client.delete("/admin/editors", { headers: getLegacyEditorHeaders(), json: { ids } }).json<{ ids: number[] }>(),
});
