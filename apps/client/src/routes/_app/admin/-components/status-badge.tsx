import type { ReactNode } from "react";

import { cn } from "~/utils/cn";

const tones = {
	positive: "bg-green-500/10 text-green-700 dark:text-green-400",
	neutral: "bg-muted text-muted-foreground",
	accent: "bg-branding/10 text-branding dark:text-branding-foreground",
} as const;

export function StatusBadge({ tone, children }: Readonly<{ tone: keyof typeof tones; children: ReactNode }>) {
	return (
		<span className={cn("shrink-0 rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap", tones[tone])}>
			{children}
		</span>
	);
}
