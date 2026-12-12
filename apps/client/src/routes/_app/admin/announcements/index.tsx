import { useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { clsx } from "clsx";
import dayjs from "dayjs";
import { ChevronRightIcon, MegaphoneIcon, PlusIcon } from "lucide-react";

import { GetAdminAnnouncementsQuery } from "~/api/admin/announcements";
import { Button } from "~/components/ui/button";
import * as m from "~/paraglide/messages";
import { announcementTypes, getAnnouncementDate } from "~/routes/_app/-components/announcements/announcement";
import { AdminListEmpty, adminListClassName, adminListItemClassName } from "../-components/admin-list";
import { AdminPageHeader } from "../-components/admin-page-header";
import { AnnouncementStatusBadge } from "./-components/announcement-status";

export const Route = createFileRoute("/_app/admin/announcements/")({
	component: AdminAnnouncementsPage,
	loader: ({ context: { queryClient } }) => queryClient.ensureQueryData(GetAdminAnnouncementsQuery),
});

function AdminAnnouncementsPage() {
	const { data: announcements } = useSuspenseQuery(GetAdminAnnouncementsQuery);

	return (
		<>
			<AdminPageHeader
				actions={
					<Button
						nativeButton={false}
						render={<Link to="/admin/announcements/new" />}
						size="sm"
						variant="branding-default"
					>
						<PlusIcon />
						{m.admin_announcements_new()}
					</Button>
				}
				title={m.admin_section_announcements()}
			/>
			{announcements.length === 0 ? (
				<AdminListEmpty icon={<MegaphoneIcon className="size-5" />}>{m.admin_announcements_empty()}</AdminListEmpty>
			) : (
				<ul className={adminListClassName}>
					{announcements.map((announcement) => {
						const { icon: Icon, label, tileClasses } = announcementTypes[announcement.type];
						const date = getAnnouncementDate(announcement);
						return (
							<li key={announcement.id}>
								<Link
									className={adminListItemClassName}
									params={{ announcementId: String(announcement.id) }}
									to="/admin/announcements/$announcementId"
								>
									<span className={clsx("flex size-8 shrink-0 items-center justify-center rounded-md", tileClasses)}>
										<Icon className="size-4" />
									</span>
									<span className="grid min-w-0 flex-1 gap-0.5">
										<span className="truncate text-sm font-medium">{announcement.title}</span>
										<span className="text-xs text-muted-foreground">
											{label()} · <time dateTime={date.toISOString()}>{date.format("L LT")}</time>
											{announcement.expiresAt !== null &&
												` · ${m.admin_announcements_expires_on({ date: dayjs(announcement.expiresAt).format("L LT") })}`}
										</span>
									</span>
									<AnnouncementStatusBadge announcement={announcement} />
									<ChevronRightIcon className="size-4 shrink-0 text-muted-foreground" />
								</Link>
							</li>
						);
					})}
				</ul>
			)}
		</>
	);
}
