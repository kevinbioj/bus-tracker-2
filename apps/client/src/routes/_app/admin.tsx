import { useQuery } from "@tanstack/react-query";
import { createFileRoute, Link, Navigate, notFound, Outlet } from "@tanstack/react-router";

import { GetEditorSelf } from "~/api/editors";
import { NoIndex } from "~/components/seo";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";
import { isAdmin } from "~/utils/editor-permissions";
import { adminSections } from "./admin/-sections";

export const Route = createFileRoute("/_app/admin")({
	component: AdminLayout,
	beforeLoad: async ({ context: { queryClient } }) => {
		const editor = await queryClient.ensureQueryData(GetEditorSelf);
		if (!isAdmin(editor)) throw notFound();
	},
});

function AdminLayout() {
	const { data: editor } = useQuery(GetEditorSelf);
	if (!isAdmin(editor)) return <Navigate to="/" />;

	return (
		<>
			<title>{m.page_title_admin()}</title>
			<NoIndex />
			<main className="mx-auto flex h-[calc(100dvh-var(--header-height))] w-full max-w-(--breakpoint-xl) flex-col gap-3 p-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] md:flex-row md:gap-6">
				<nav aria-label={m.admin_sections_aria_label()} className="shrink-0 md:w-52">
					<p className="mb-2 hidden px-2.5 text-xs font-semibold tracking-wide text-muted-foreground uppercase md:block">
						{m.admin_title()}
					</p>
					<ul className="-mx-3 flex gap-1 overflow-x-auto px-3 md:mx-0 md:flex-col md:px-0">
						{adminSections.map(({ to, label, icon: Icon }) => (
							<li key={to}>
								<Link
									activeProps={{ className: "bg-muted text-foreground" }}
									className={cn(
										"flex items-center gap-2 rounded-lg px-2.5 py-2 text-sm font-medium whitespace-nowrap text-muted-foreground transition-colors outline-none hover:bg-muted hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50",
									)}
									to={to}
								>
									<Icon className="size-4 shrink-0" />
									{label()}
								</Link>
							</li>
						))}
					</ul>
				</nav>
				<div className="-m-1 flex min-h-0 min-w-0 flex-1 flex-col overflow-y-auto p-1">
					<Outlet />
				</div>
			</main>
		</>
	);
}
