import { ArrowLeftIcon } from "lucide-react";
import type { ReactElement, ReactNode } from "react";

import { Button } from "~/components/ui/button";
import * as m from "~/paraglide/messages";

type AdminPageHeaderProps = {
	title: string;
	backLink?: ReactElement;
	actions?: ReactNode;
};

export function AdminPageHeader({ title, backLink, actions }: Readonly<AdminPageHeaderProps>) {
	return (
		<>
			<title>{`${title} – ${m.page_title_admin()}`}</title>
			<header className="mb-3 flex min-h-8 items-center gap-2">
				{backLink !== undefined && (
					<Button
						aria-label={m.admin_back()}
						nativeButton={false}
						render={backLink}
						size="icon"
						title={m.admin_back()}
						variant="outline"
					>
						<ArrowLeftIcon className="size-4" />
					</Button>
				)}
				<h1 className="min-w-0 flex-1 truncate text-lg font-bold sm:text-2xl">{title}</h1>
				{actions !== undefined && <div className="flex shrink-0 items-center gap-1.5">{actions}</div>}
			</header>
		</>
	);
}
