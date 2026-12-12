import { useQuery } from "@tanstack/react-query";
import { InfoIcon } from "lucide-react";
import { type ReactElement, useState } from "react";

import { GetNetworkNotesQuery } from "~/api/network-notes";
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogTrigger } from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";
import { DataPageAction } from "~/routes/_app/data/-components/data-page-header";
import { NetworkNotesList } from "~/routes/_app/data/-components/networks/network-notes-list";

type NetworkNotesDialogProps = {
	networkId: number;
	trigger?: ReactElement;
};

export function NetworkNotesDialog({ networkId, trigger }: Readonly<NetworkNotesDialogProps>) {
	const { data: notes } = useQuery(GetNetworkNotesQuery(networkId));
	const [open, setOpen] = useState(false);

	if (notes === undefined || notes.length === 0) return null;

	return (
		<Dialog onOpenChange={setOpen} open={open}>
			<DialogTrigger render={trigger ?? <DataPageAction icon={InfoIcon} label={m.network_notes_title()} />} />
			<DialogContent
				aria-describedby={undefined}
				className="max-h-[95dvh] grid-rows-[auto_minmax(0,1fr)] overflow-hidden"
			>
				<DialogHeader className="pr-8">
					<DialogTitle>{m.network_notes_title()}</DialogTitle>
				</DialogHeader>
				<div className="overflow-y-auto overscroll-contain">
					<NetworkNotesList notes={notes} onNavigate={() => setOpen(false)} />
				</div>
			</DialogContent>
		</Dialog>
	);
}
