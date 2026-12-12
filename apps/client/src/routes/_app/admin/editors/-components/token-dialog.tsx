import { KeyRoundIcon } from "lucide-react";

import { CopyToClipboard } from "~/components/copy-to-clipboard";
import { Button } from "~/components/ui/button";
import {
	Dialog,
	DialogClose,
	DialogContent,
	DialogDescription,
	DialogFooter,
	DialogHeader,
	DialogTitle,
} from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";

export type IssuedToken = {
	username: string;
	token: string;
};

type TokenDialogProps = {
	issued: IssuedToken | null;
	onClose: () => void;
};

export function TokenDialog({ issued, onClose }: Readonly<TokenDialogProps>) {
	return (
		<Dialog
			disablePointerDismissal
			onOpenChange={(open) => {
				if (!open) onClose();
			}}
			open={issued !== null}
		>
			<DialogContent showCloseButton={false}>
				<DialogHeader>
					<DialogTitle className="flex items-center gap-2">
						<KeyRoundIcon className="size-4 text-muted-foreground" />
						{m.admin_editor_token_title()}
					</DialogTitle>
					<DialogDescription>
						{m.admin_editor_token_description({ username: issued?.username ?? "" })}
					</DialogDescription>
				</DialogHeader>
				<div className="flex items-center gap-2 rounded-lg border bg-muted/50 py-1.5 pr-1.5 pl-3">
					<code className="min-w-0 flex-1 font-mono text-sm break-all select-all">{issued?.token}</code>
					<CopyToClipboard data={issued?.token ?? ""} size="sm" />
				</div>
				<DialogFooter>
					<DialogClose render={<Button variant="branding-default">{m.common_close()}</Button>} />
				</DialogFooter>
			</DialogContent>
		</Dialog>
	);
}
