import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { clsx } from "clsx";
import dayjs from "dayjs";
import { ChevronRightIcon, MegaphoneIcon, PlusIcon } from "lucide-react";
import { useSnackbar } from "notistack";
import { parseAsString, useQueryState } from "nuqs";
import { useMemo } from "react";

import {
	adminAnnouncementsKey,
	DeleteAnnouncementsMutation,
	GetAdminAnnouncementsQuery,
} from "~/api/admin/announcements";
import type { Announcement } from "~/api/announcements";
import { SearchBar } from "~/components/search-bar";
import { Button } from "~/components/ui/button";
import * as m from "~/paraglide/messages";
import { announcementTypes, getAnnouncementDate } from "~/routes/_app/-components/announcements/announcement";
import { filterItems, type SearchField } from "~/utils/search";
import {
	AdminListEmpty,
	AdminListNoResults,
	AdminSelectableItem,
	AdminSelectionBar,
	adminScrollListClassName,
	adminSelectableLinkClassName,
	useAdminSelection,
} from "../-components/admin-list";
import { AdminPageHeader } from "../-components/admin-page-header";
import { AnnouncementStatusBadge } from "./-components/announcement-status";

const ANNOUNCEMENT_FIELDS: ReadonlyArray<SearchField<Announcement>> = [
	{ pick: (announcement) => announcement.title, weight: 1 },
];

export const Route = createFileRoute("/_app/admin/announcements/")({
	component: AdminAnnouncementsPage,
	loader: ({ context: { queryClient } }) => queryClient.ensureQueryData(GetAdminAnnouncementsQuery),
});

function AdminAnnouncementsPage() {
	const queryClient = useQueryClient();
	const { enqueueSnackbar } = useSnackbar();
	const { data: announcements } = useSuspenseQuery(GetAdminAnnouncementsQuery);
	const [searchQuery, setSearchQuery] = useQueryState("q", parseAsString.withDefault(""));

	const results = useMemo(
		() => filterItems(announcements, searchQuery, ANNOUNCEMENT_FIELDS, { allowFuzzy: false }),
		[announcements, searchQuery],
	);
	const announcementIds = useMemo(() => announcements.map(({ id }) => id), [announcements]);
	const resultIds = useMemo(() => results.map(({ id }) => id), [results]);
	const selection = useAdminSelection(announcementIds);

	const deleteMutation = useMutation({
		...DeleteAnnouncementsMutation,
		onSuccess: async ({ ids }) => {
			for (const id of ids) queryClient.removeQueries({ queryKey: [...adminAnnouncementsKey, id] });
			selection.clear();
			await Promise.all([
				queryClient.invalidateQueries({ queryKey: adminAnnouncementsKey }),
				queryClient.invalidateQueries({ queryKey: ["announcements"] }),
			]);
			enqueueSnackbar(m.admin_announcements_deleted_many({ count: ids.length }), { variant: "success" });
		},
		onError: () => enqueueSnackbar(m.admin_error(), { variant: "error" }),
	});

	return (
		<div className="flex min-h-0 flex-1 flex-col">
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
				<>
					<div className="mb-3">
						<SearchBar
							onQueryChange={(value) => setSearchQuery(value.length > 0 ? value : null)}
							placeholder={m.admin_announcements_search()}
							query={searchQuery}
						/>
					</div>
					<AdminSelectionBar
						confirmDescription={(count) => m.admin_announcements_delete_many_confirm_description({ count })}
						confirmTitle={(count) => m.admin_announcements_delete_many_confirm_title({ count })}
						onDelete={(ids) => deleteMutation.mutate(ids)}
						pending={deleteMutation.isPending}
						selectedLabel={(count) => m.admin_announcements_selected({ count })}
						selection={selection}
						visibleIds={resultIds}
					/>
					{results.length === 0 ? (
						<AdminListNoResults>{m.admin_announcements_search_empty()}</AdminListNoResults>
					) : (
						<ul className={adminScrollListClassName}>
							{results.map((announcement) => {
								const { icon: Icon, label, tileClasses } = announcementTypes[announcement.type];
								const date = getAnnouncementDate(announcement);
								return (
									<AdminSelectableItem
										key={announcement.id}
										label={m.admin_select_item({ name: announcement.title })}
										onSelectedChange={(checked) => selection.update([announcement.id], checked)}
										selected={selection.isSelected(announcement.id)}
									>
										<Link
											className={adminSelectableLinkClassName}
											params={{ announcementId: String(announcement.id) }}
											to="/admin/announcements/$announcementId"
										>
											<span
												className={clsx("flex size-8 shrink-0 items-center justify-center rounded-md", tileClasses)}
											>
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
									</AdminSelectableItem>
								);
							})}
						</ul>
					)}
				</>
			)}
		</div>
	);
}
