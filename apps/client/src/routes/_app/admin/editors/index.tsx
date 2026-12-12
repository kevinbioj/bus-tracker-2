import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import dayjs from "dayjs";
import { ChevronRightIcon, PlusIcon, UsersIcon } from "lucide-react";
import { useSnackbar } from "notistack";
import { parseAsString, useQueryState } from "nuqs";
import { useMemo } from "react";

import { type AdminEditor, adminEditorsKey, DeleteEditorsMutation, GetAdminEditorsQuery } from "~/api/admin/editors";
import { SearchBar } from "~/components/search-bar";
import { Button } from "~/components/ui/button";
import * as m from "~/paraglide/messages";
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
import { StatusBadge } from "../-components/status-badge";

const EDITOR_FIELDS: ReadonlyArray<SearchField<AdminEditor>> = [{ pick: (editor) => editor.username, weight: 1 }];

function searchEditors(editors: AdminEditor[], query: string) {
	const discordId = query.trim();
	if (discordId === "") return editors;
	const byName = new Set(filterItems(editors, query, EDITOR_FIELDS, { allowFuzzy: false }));
	return editors.filter((editor) => editor.discordId === discordId || byName.has(editor));
}

export const Route = createFileRoute("/_app/admin/editors/")({
	component: AdminEditorsPage,
	loader: ({ context: { queryClient } }) => queryClient.ensureQueryData(GetAdminEditorsQuery),
});

function AdminEditorsPage() {
	const queryClient = useQueryClient();
	const { enqueueSnackbar } = useSnackbar();
	const { data: editors } = useSuspenseQuery(GetAdminEditorsQuery);
	const [searchQuery, setSearchQuery] = useQueryState("q", parseAsString.withDefault(""));

	const results = useMemo(() => searchEditors(editors, searchQuery), [editors, searchQuery]);
	const editorIds = useMemo(() => editors.map(({ id }) => id), [editors]);
	const resultIds = useMemo(() => results.map(({ id }) => id), [results]);
	const selection = useAdminSelection(editorIds);

	const deleteMutation = useMutation({
		...DeleteEditorsMutation,
		onSuccess: async ({ ids }) => {
			for (const id of ids) queryClient.removeQueries({ queryKey: [...adminEditorsKey, id] });
			selection.clear();
			await queryClient.invalidateQueries({ queryKey: adminEditorsKey });
			enqueueSnackbar(m.admin_editors_deleted_many({ count: ids.length }), { variant: "success" });
		},
		onError: () => enqueueSnackbar(m.admin_error(), { variant: "error" }),
	});

	return (
		<div className="flex min-h-0 flex-1 flex-col">
			<AdminPageHeader
				actions={
					<Button nativeButton={false} render={<Link to="/admin/editors/new" />} size="sm" variant="branding-default">
						<PlusIcon />
						{m.admin_editors_new()}
					</Button>
				}
				title={m.admin_section_editors()}
			/>
			{editors.length === 0 ? (
				<AdminListEmpty icon={<UsersIcon className="size-5" />}>{m.admin_editors_empty()}</AdminListEmpty>
			) : (
				<>
					<div className="mb-3">
						<SearchBar
							onQueryChange={(value) => setSearchQuery(value.length > 0 ? value : null)}
							placeholder={m.admin_editors_search()}
							query={searchQuery}
						/>
					</div>
					<AdminSelectionBar
						confirmDescription={(count) => m.admin_editors_delete_many_confirm_description({ count })}
						confirmTitle={(count) => m.admin_editors_delete_many_confirm_title({ count })}
						onDelete={(ids) => deleteMutation.mutate(ids)}
						pending={deleteMutation.isPending}
						selectedLabel={(count) => m.admin_editors_selected({ count })}
						selection={selection}
						visibleIds={resultIds}
					/>
					{results.length === 0 ? (
						<AdminListNoResults>{m.admin_editors_search_empty()}</AdminListNoResults>
					) : (
						<ul className={adminScrollListClassName}>
							{results.map((editor) => (
								<AdminSelectableItem
									key={editor.id}
									label={m.admin_select_item({ name: editor.username })}
									onSelectedChange={(checked) => selection.update([editor.id], checked)}
									selected={selection.isSelected(editor.id)}
								>
									<Link
										className={adminSelectableLinkClassName}
										params={{ editorId: String(editor.id) }}
										to="/admin/editors/$editorId"
									>
										<span className="grid min-w-0 flex-1 gap-0.5">
											<span className="truncate text-sm font-medium">{editor.username}</span>
											<span className="truncate text-xs text-muted-foreground">
												{m.admin_editor_networks_count({ count: editor.allowedNetworks.length })}
												{" · "}
												{editor.lastSeenAt === null
													? m.admin_editor_never_seen()
													: m.admin_editor_last_seen({ date: dayjs(editor.lastSeenAt).fromNow() })}
											</span>
										</span>
										{!editor.enabled && <StatusBadge tone="neutral">{m.admin_editor_disabled()}</StatusBadge>}
										<ChevronRightIcon className="size-4 shrink-0 text-muted-foreground" />
									</Link>
								</AdminSelectableItem>
							))}
						</ul>
					)}
				</>
			)}
		</div>
	);
}
