import { mutationOptions, queryOptions } from "@tanstack/react-query";

import { client } from "~/api/client";
import { getLegacyEditorHeaders } from "~/api/editors";
import type { NetworkNote } from "~/api/network-notes";

export type AdminNetworkNote = NetworkNote & {
	networkId: number;
	sortOrder: number;
	createdAt: string;
};

export type NetworkNoteInput = {
	title: string;
	content: string | null;
};

export const adminNetworkNotesKey = (networkId: number) => ["admin", "networks", networkId, "notes"] as const;

export const GetAdminNetworkNotesQuery = (networkId: number) =>
	queryOptions({
		queryKey: adminNetworkNotesKey(networkId),
		queryFn: () =>
			client
				.get(`/admin/networks/${networkId}/notes`, { headers: getLegacyEditorHeaders() })
				.json<AdminNetworkNote[]>(),
	});

export const GetAdminNetworkNoteQuery = (noteId: number) =>
	queryOptions({
		queryKey: ["admin", "network-notes", noteId],
		queryFn: () =>
			client.get(`/admin/network-notes/${noteId}`, { headers: getLegacyEditorHeaders() }).json<AdminNetworkNote>(),
	});

export const CreateNetworkNoteMutation = (networkId: number) =>
	mutationOptions({
		mutationFn: (json: NetworkNoteInput) =>
			client
				.post(`/admin/networks/${networkId}/notes`, { headers: getLegacyEditorHeaders(), json })
				.json<AdminNetworkNote>(),
	});

export const UpdateNetworkNoteMutation = (noteId: number) =>
	mutationOptions({
		mutationFn: (json: Partial<NetworkNoteInput>) =>
			client
				.patch(`/admin/network-notes/${noteId}`, { headers: getLegacyEditorHeaders(), json })
				.json<AdminNetworkNote>(),
	});

export const DeleteNetworkNoteMutation = (noteId: number) =>
	mutationOptions({
		mutationFn: async () => {
			await client.delete(`/admin/network-notes/${noteId}`, { headers: getLegacyEditorHeaders() });
		},
	});

export const ReorderNetworkNotesMutation = (networkId: number) =>
	mutationOptions({
		mutationFn: (noteIds: number[]) =>
			client
				.put(`/admin/networks/${networkId}/notes/order`, { headers: getLegacyEditorHeaders(), json: { noteIds } })
				.json<AdminNetworkNote[]>(),
	});
