import { MegaphoneIcon, XIcon } from "lucide-react";
import type { ReactNode } from "react";

import { Button } from "~/components/ui/button";
import { DialogClose, DialogContent, DialogTitle } from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";

type AnnouncementsDialogContentProps = {
	actions?: ReactNode;
	children: ReactNode;
};

export function AnnouncementsDialogContent({ actions, children }: Readonly<AnnouncementsDialogContentProps>) {
	return (
		<DialogContent
			aria-describedby={undefined}
			className="flex max-h-[80dvh] flex-col gap-0 overflow-hidden p-0 font-sans sm:max-w-md"
			showCloseButton={false}
		>
			<div className="flex shrink-0 items-center gap-2 border-b py-1.5 pr-1.5 pl-3">
				<MegaphoneIcon className="size-4 text-muted-foreground" />
				<DialogTitle className="flex-1 text-sm leading-normal font-semibold">{m.announcements_title()}</DialogTitle>
				{actions}
				<DialogClose
					render={
						<Button className="size-7" size="icon" title={m.common_close()} variant="ghost">
							<XIcon className="size-4" />
						</Button>
					}
				/>
			</div>
			{children}
		</DialogContent>
	);
}
