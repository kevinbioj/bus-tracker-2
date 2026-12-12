import * as z from "zod";

import { announcementType } from "../../../core/database/schema.js";
import { findVisibleAnnouncements } from "../../../core/services/announcement-service.js";
import { resolveEmbeds } from "../../../core/services/embed-service.js";
import { defineTool } from "../../define-tool.js";
import { DEFAULT_TIMEZONE, toLocalTime } from "../../presenters/time.js";

const MAX_ANNOUNCEMENTS = 10;

export const getAnnouncementsTool = defineTool({
	name: "get_announcements",
	title: "Bus Tracker announcements",
	description:
		"Latest announcements published by the Bus Tracker team: new features and known outages of the service itself (e.g. a network whose data is currently unavailable). Check it when data looks missing.",
	icon: "info",
	input: z.object({}),
	output: z.object({
		announcements: z.array(
			z.object({
				title: z.string(),
				content: z.string().nullable(),
				type: z.enum(announcementType),
				publishedAt: z.string(),
			}),
		),
	}),
	handler: async () => {
		const announcements = await findVisibleAnnouncements(MAX_ANNOUNCEMENTS);
		const resolveContent = await resolveEmbeds(announcements.map(({ content }) => content));

		return {
			announcements: announcements.flatMap((announcement) =>
				announcement.publishedAt !== null
					? [
							{
								title: announcement.title,
								content: resolveContent(announcement.content),
								type: announcement.type,
								publishedAt: toLocalTime(announcement.publishedAt, DEFAULT_TIMEZONE),
							},
						]
					: [],
			),
		};
	},
});
