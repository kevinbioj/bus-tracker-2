import type { ReactElement } from "react";

import { Button } from "~/components/ui/button";
import {
	Dialog,
	DialogClose,
	DialogContent,
	DialogDescription,
	DialogFooter,
	DialogHeader,
	DialogTitle,
	DialogTrigger,
} from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";

type ConfirmDialogProps = {
	trigger: ReactElement;
	title: string;
	description: string;
	confirmLabel: string;
	destructive?: boolean;
	pending?: boolean;
	onConfirm: () => void;
};

export function ConfirmDialog({
	trigger,
	title,
	description,
	confirmLabel,
	destructive,
	pending,
	onConfirm,
}: Readonly<ConfirmDialogProps>) {
	return (
		<Dialog>
			<DialogTrigger render={trigger} />
			<DialogContent showCloseButton={false}>
				<DialogHeader>
					<DialogTitle>{title}</DialogTitle>
					<DialogDescription>{description}</DialogDescription>
				</DialogHeader>
				<DialogFooter>
					<DialogClose render={<Button variant="outline">{m.admin_cancel()}</Button>} />
					<DialogClose
						render={
							<Button disabled={pending} onClick={onConfirm} variant={destructive ? "destructive" : "branding-default"}>
								{confirmLabel}
							</Button>
						}
					/>
				</DialogFooter>
			</DialogContent>
		</Dialog>
	);
}
