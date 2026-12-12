import { useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link, notFound } from "@tanstack/react-router";

import { GetAdminNetworkNoteQuery } from "~/api/admin/network-notes";
import { GetNetworksQuery } from "~/api/networks";
import { notFoundOnHttp404 } from "~/api/not-found";
import * as m from "~/paraglide/messages";
import { AdminPageHeader } from "../../../-components/admin-page-header";
import { NetworkNoteForm } from "../../-components/network-note-form";
import { useAdminNetwork } from "../../-components/use-admin-network";

export const Route = createFileRoute("/_app/admin/networks/$networkId/notes/$noteId")({
	component: EditNetworkNotePage,
	loader: async ({ context: { queryClient }, params: { networkId, noteId } }) => {
		const [, note] = await Promise.all([
			queryClient.ensureQueryData(GetNetworksQuery),
			queryClient.ensureQueryData(GetAdminNetworkNoteQuery(+noteId)),
		]);
		if (note.networkId !== +networkId) throw notFound();
	},
	onError: notFoundOnHttp404,
});

function EditNetworkNotePage() {
	const { networkId, noteId } = Route.useParams();
	const network = useAdminNetwork(+networkId);
	const { data: note } = useSuspenseQuery(GetAdminNetworkNoteQuery(+noteId));

	return (
		<>
			<AdminPageHeader
				backLink={<Link params={{ networkId }} to="/admin/networks/$networkId" />}
				title={`${m.admin_network_notes_edit()} – ${network.name}`}
			/>
			<NetworkNoteForm key={note.id} network={network} note={note} />
		</>
	);
}
