import { mutationOptions, queryOptions } from "@tanstack/react-query";

import type { Announcement } from "~/api/announcements";
import { client } from "~/api/client";
import { getLegacyEditorHeaders } from "~/api/editors";

export type AnnouncementInput = {
	title: string;
	content: string | null;
	type: Announcement["type"];
	publishedAt: string | null;
	expiresAt: string | null;
};

export const adminAnnouncementsKey = ["admin", "announcements"] as const;

export const GetAdminAnnouncementsQuery = queryOptions({
	queryKey: adminAnnouncementsKey,
	queryFn: () => client.get("/admin/announcements", { headers: getLegacyEditorHeaders() }).json<Announcement[]>(),
});

export const GetAdminAnnouncementQuery = (announcementId: number) =>
	queryOptions({
		queryKey: [...adminAnnouncementsKey, announcementId],
		queryFn: () =>
			client.get(`/admin/announcements/${announcementId}`, { headers: getLegacyEditorHeaders() }).json<Announcement>(),
	});

export const CreateAnnouncementMutation = mutationOptions({
	mutationFn: (json: AnnouncementInput) =>
		client.post("/admin/announcements", { headers: getLegacyEditorHeaders(), json }).json<Announcement>(),
});

export const UpdateAnnouncementMutation = (announcementId: number) =>
	mutationOptions({
		mutationFn: (json: Partial<AnnouncementInput>) =>
			client
				.patch(`/admin/announcements/${announcementId}`, { headers: getLegacyEditorHeaders(), json })
				.json<Announcement>(),
	});

export const DeleteAnnouncementMutation = (announcementId: number) =>
	mutationOptions({
		mutationFn: async () => {
			await client.delete(`/admin/announcements/${announcementId}`, { headers: getLegacyEditorHeaders() });
		},
	});

export const DeleteAnnouncementsMutation = mutationOptions({
	mutationFn: (ids: number[]) =>
		client
			.delete("/admin/announcements", { headers: getLegacyEditorHeaders(), json: { ids } })
			.json<{ ids: number[] }>(),
});
