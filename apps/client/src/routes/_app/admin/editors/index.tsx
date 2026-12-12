import { useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import dayjs from "dayjs";
import { ChevronRightIcon, PlusIcon, UsersIcon } from "lucide-react";

import { GetAdminEditorsQuery } from "~/api/admin/editors";
import { Button } from "~/components/ui/button";
import * as m from "~/paraglide/messages";
import { AdminListEmpty, adminListClassName, adminListItemClassName } from "../-components/admin-list";
import { AdminPageHeader } from "../-components/admin-page-header";
import { StatusBadge } from "../-components/status-badge";

export const Route = createFileRoute("/_app/admin/editors/")({
	component: AdminEditorsPage,
	loader: ({ context: { queryClient } }) => queryClient.ensureQueryData(GetAdminEditorsQuery),
});

function AdminEditorsPage() {
	const { data: editors } = useSuspenseQuery(GetAdminEditorsQuery);

	return (
		<>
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
				<ul className={adminListClassName}>
					{editors.map((editor) => (
						<li key={editor.id}>
							<Link
								className={adminListItemClassName}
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
						</li>
					))}
				</ul>
			)}
		</>
	);
}
