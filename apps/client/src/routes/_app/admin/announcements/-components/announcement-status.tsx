import dayjs from "dayjs";

import type { Announcement } from "~/api/announcements";
import * as m from "~/paraglide/messages";
import { StatusBadge } from "../../-components/status-badge";

export function getAnnouncementStatus({ publishedAt, expiresAt }: Pick<Announcement, "publishedAt" | "expiresAt">) {
	const now = dayjs();
	if (publishedAt === null) return "draft";
	if (dayjs(publishedAt).isAfter(now)) return "scheduled";
	if (expiresAt !== null && !dayjs(expiresAt).isAfter(now)) return "expired";
	return "published";
}

const statuses = {
	draft: { tone: "neutral", label: m.admin_announcements_status_draft },
	scheduled: { tone: "accent", label: m.admin_announcements_status_scheduled },
	published: { tone: "positive", label: m.admin_announcements_status_published },
	expired: { tone: "neutral", label: m.admin_announcements_status_expired },
} as const;

export function AnnouncementStatusBadge({ announcement }: Readonly<{ announcement: Announcement }>) {
	const { tone, label } = statuses[getAnnouncementStatus(announcement)];
	return <StatusBadge tone={tone}>{label()}</StatusBadge>;
}
