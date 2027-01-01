import { createFileRoute } from "@tanstack/react-router";
import { MailIcon } from "lucide-react";

import { Canonical } from "~/components/seo";
import { buttonVariants } from "~/components/ui/button";
import { Card, CardContent } from "~/components/ui/card";
import { DiscordLogo } from "~/icons/brand-logos";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";
import { isAndroid, isIos } from "~/utils/pwa-install";

const CONTACT_EMAIL = "contact@bus-tracker.fr";

export const Route = createFileRoute("/_app/support")({
	component: SupportPage,
});

function getAppName() {
	if (isIos()) return "Bus Tracker iOS";
	if (isAndroid()) return "Bus Tracker Android";
	return "Bus Tracker";
}

function SupportPage() {
	const emailHref = `mailto:${CONTACT_EMAIL}?subject=${encodeURIComponent(m.support_email_subject({ app: getAppName() }))}`;

	return (
		<>
			<title>{m.support_page_title()}</title>
			<meta content={m.page_description_support()} name="description" />
			<Canonical path="/support" />
			<main className="mx-auto flex w-full max-w-3xl flex-col gap-8 px-3 py-10 sm:py-16">
				<div className="flex flex-col items-center gap-3 text-center">
					<img alt="" className="size-24 drop-shadow-md" src="/logo.svg" />
					<h1 className="text-3xl font-bold text-balance">{m.support_title()}</h1>
					<p className="max-w-prose text-balance text-muted-foreground">{m.support_intro()}</p>
				</div>

				<div className="grid gap-4 sm:grid-cols-2">
					<Card>
						<CardContent className="flex flex-1 flex-col items-start gap-3">
							<DiscordLogo className="size-8 text-[#5865F2]" />
							<h2 className="text-lg font-bold">{m.support_discord_title()}</h2>
							<p className="flex-1 text-muted-foreground">{m.support_discord_description()}</p>
							<a
								className={cn(buttonVariants({ size: "lg", variant: "branding-default" }), "w-full")}
								href="https://discord.gg/DpwtEU4qBg"
								rel="noopener"
								target="_blank"
							>
								{m.support_discord_action()}
							</a>
						</CardContent>
					</Card>
					<Card>
						<CardContent className="flex flex-1 flex-col items-start gap-3">
							<MailIcon className="size-8 text-branding dark:text-foreground" />
							<h2 className="text-lg font-bold">{m.support_email_title()}</h2>
							<p className="flex-1 text-muted-foreground">
								{m.support_email_description()} <span className="text-foreground select-all">{CONTACT_EMAIL}</span>
							</p>
							<a className={cn(buttonVariants({ size: "lg", variant: "branding-default" }), "w-full")} href={emailHref}>
								{m.support_email_action()}
							</a>
						</CardContent>
					</Card>
				</div>

				<p className="text-center text-sm text-balance text-muted-foreground">{m.support_hint()}</p>
			</main>
		</>
	);
}
