import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import dayjs from "dayjs";
import { ArrowDownIcon, ArrowUpIcon, ChevronRightIcon, InfoIcon, PlusIcon } from "lucide-react";
import { useSnackbar } from "notistack";

import {
	type AdminNetworkNote,
	adminNetworkNotesKey,
	GetAdminNetworkNotesQuery,
	ReorderNetworkNotesMutation,
} from "~/api/admin/network-notes";
import { networkNotesKey } from "~/api/network-notes";
import { GetNetworksQuery } from "~/api/networks";
import { Button } from "~/components/ui/button";
import * as m from "~/paraglide/messages";
import { NetworkLogo } from "~/routes/_app/data/-components/network-logo";
import { AdminListEmpty, adminListClassName, adminListItemClassName } from "../../-components/admin-list";
import { AdminPageHeader } from "../../-components/admin-page-header";
import { useAdminNetwork } from "../-components/use-admin-network";

export const Route = createFileRoute("/_app/admin/networks/$networkId/")({
	component: AdminNetworkPage,
	loader: async ({ context: { queryClient }, params: { networkId } }) => {
		await Promise.all([
			queryClient.ensureQueryData(GetNetworksQuery),
			queryClient.ensureQueryData(GetAdminNetworkNotesQuery(+networkId)),
		]);
	},
});

function AdminNetworkPage() {
	const { networkId } = Route.useParams();
	const network = useAdminNetwork(+networkId);

	return (
		<>
			<AdminPageHeader
				backLink={<Link search={{ region: network.regionId ?? undefined }} to="/admin/networks" />}
				title={network.name}
			/>
			<div className="mb-6 flex items-center gap-3 rounded-lg border bg-card p-3">
				<NetworkLogo className="h-10 w-16 sm:h-11 sm:w-18" network={network} />
				<div className="grid min-w-0 flex-1 gap-0.5">
					<span className="truncate font-semibold leading-tight">{network.name}</span>
					{network.authority !== null && (
						<span className="truncate text-xs leading-tight text-muted-foreground">{network.authority}</span>
					)}
				</div>
				<Button
					nativeButton={false}
					render={<Link params={{ networkId }} to="/data/networks/$networkId" />}
					size="sm"
					variant="outline"
				>
					{m.admin_network_view_page()}
				</Button>
			</div>
			<NetworkNotesSection networkId={network.id} />
		</>
	);
}

function NetworkNotesSection({ networkId }: Readonly<{ networkId: number }>) {
	const queryClient = useQueryClient();
	const { enqueueSnackbar } = useSnackbar();
	const { data: notes } = useSuspenseQuery(GetAdminNetworkNotesQuery(networkId));

	const reorderMutation = useMutation({
		...ReorderNetworkNotesMutation(networkId),
		onMutate: async (noteIds) => {
			await queryClient.cancelQueries({ queryKey: adminNetworkNotesKey(networkId) });
			const byId = new Map(notes.map((note) => [note.id, note]));
			queryClient.setQueryData<AdminNetworkNote[]>(
				adminNetworkNotesKey(networkId),
				noteIds.flatMap((id) => byId.get(id) ?? []),
			);
		},
		onError: () => enqueueSnackbar(m.admin_error(), { variant: "error" }),
		onSettled: () =>
			Promise.all([
				queryClient.invalidateQueries({ queryKey: adminNetworkNotesKey(networkId) }),
				queryClient.invalidateQueries({ queryKey: networkNotesKey(networkId) }),
			]),
	});

	const move = (index: number, offset: -1 | 1) => {
		const noteIds = notes.map(({ id }) => id);
		[noteIds[index], noteIds[index + offset]] = [noteIds[index + offset]!, noteIds[index]!];
		reorderMutation.mutate(noteIds);
	};

	return (
		<section className="grid gap-3">
			<div className="flex min-h-8 items-center gap-2">
				<h2 className="min-w-0 flex-1 text-base font-semibold">{m.network_notes_title()}</h2>
				<Button
					nativeButton={false}
					render={<Link params={{ networkId: String(networkId) }} to="/admin/networks/$networkId/notes/new" />}
					size="sm"
					variant="branding-default"
				>
					<PlusIcon />
					{m.admin_network_notes_new()}
				</Button>
			</div>
			<p className="text-sm text-muted-foreground">{m.admin_network_notes_description()}</p>
			{notes.length === 0 ? (
				<AdminListEmpty icon={<InfoIcon className="size-5" />}>{m.admin_network_notes_empty()}</AdminListEmpty>
			) : (
				<ul className={adminListClassName}>
					{notes.map((note, index) => (
						<li className="flex items-center" key={note.id}>
							<Link
								className={`${adminListItemClassName} min-w-0 flex-1`}
								params={{ networkId: String(networkId), noteId: String(note.id) }}
								to="/admin/networks/$networkId/notes/$noteId"
							>
								<span className="grid min-w-0 flex-1 gap-0.5">
									<span className="truncate text-sm font-medium">{note.title}</span>
									<span className="text-xs text-muted-foreground">
										{m.network_notes_updated_at({ date: dayjs(note.updatedAt).format("L LT") })}
									</span>
								</span>
								<ChevronRightIcon className="size-4 shrink-0 text-muted-foreground" />
							</Link>
							<div className="flex shrink-0 gap-0.5 px-2">
								<Button
									aria-label={m.admin_network_notes_move_up({ title: note.title })}
									disabled={index === 0 || reorderMutation.isPending}
									onClick={() => move(index, -1)}
									size="icon-sm"
									title={m.admin_network_notes_move_up({ title: note.title })}
									variant="ghost"
								>
									<ArrowUpIcon className="size-4" />
								</Button>
								<Button
									aria-label={m.admin_network_notes_move_down({ title: note.title })}
									disabled={index === notes.length - 1 || reorderMutation.isPending}
									onClick={() => move(index, 1)}
									size="icon-sm"
									title={m.admin_network_notes_move_down({ title: note.title })}
									variant="ghost"
								>
									<ArrowDownIcon className="size-4" />
								</Button>
							</div>
						</li>
					))}
				</ul>
			)}
		</section>
	);
}
