import type { ReactNode } from "react";

export const adminListClassName = "divide-y overflow-hidden rounded-lg border bg-card";

export const adminListItemClassName =
	"flex items-center gap-3 px-3 py-2.5 transition-colors outline-none hover:bg-muted focus-visible:bg-muted";

export function AdminListEmpty({ icon, children }: Readonly<{ icon: ReactNode; children: ReactNode }>) {
	return (
		<div className="flex flex-col items-center gap-3 rounded-lg border px-6 py-12 text-center">
			<span className="flex size-12 items-center justify-center rounded-full bg-muted text-muted-foreground">
				{icon}
			</span>
			<p className="text-sm text-muted-foreground">{children}</p>
		</div>
	);
}
