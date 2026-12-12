import { zodResolver } from "@hookform/resolvers/zod";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "@tanstack/react-router";
import { EyeIcon, TrashIcon } from "lucide-react";
import { useSnackbar } from "notistack";
import { useForm, useWatch } from "react-hook-form";
import { z } from "zod";

import {
	type AdminNetworkNote,
	adminNetworkNotesKey,
	CreateNetworkNoteMutation,
	DeleteNetworkNoteMutation,
	UpdateNetworkNoteMutation,
} from "~/api/admin/network-notes";
import { networkNotesKey } from "~/api/network-notes";
import type { Network } from "~/api/networks";
import { richContentClassName } from "~/components/rich-content/rich-content";
import { RichTextEditor } from "~/components/rich-text-editor";
import { Button } from "~/components/ui/button";
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogTrigger } from "~/components/ui/dialog";
import { Form, FormControl, FormDescription, FormField, FormItem, FormLabel, FormMessage } from "~/components/ui/form";
import { Input } from "~/components/ui/input";
import * as m from "~/paraglide/messages";
import { NetworkNotesList } from "~/routes/_app/data/-components/networks/network-notes-list";
import { ConfirmDialog } from "../../-components/confirm-dialog";
import { EmbedInsertMenu } from "../../-components/embed-insert-menu";

const networkNoteFormSchema = z.object({
	title: z.string().trim().min(1),
	content: z.string().nullable(),
});

type NetworkNoteFormValues = z.infer<typeof networkNoteFormSchema>;

type NetworkNoteFormProps = {
	network: Network;
	note?: AdminNetworkNote;
};

export function NetworkNoteForm({ network, note }: Readonly<NetworkNoteFormProps>) {
	const queryClient = useQueryClient();
	const navigate = useNavigate();
	const { enqueueSnackbar } = useSnackbar();

	const form = useForm<NetworkNoteFormValues>({
		resolver: zodResolver(networkNoteFormSchema),
		defaultValues: { title: note?.title ?? "", content: note?.content ?? null },
	});
	const values = useWatch({ control: form.control });

	const leave = async (message: string) => {
		await Promise.all([
			queryClient.invalidateQueries({ queryKey: adminNetworkNotesKey(network.id) }),
			queryClient.invalidateQueries({ queryKey: networkNotesKey(network.id) }),
		]);
		enqueueSnackbar(message, { variant: "success" });
		await navigate({ params: { networkId: String(network.id) }, to: "/admin/networks/$networkId" });
	};

	const onError = () => enqueueSnackbar(m.admin_error(), { variant: "error" });
	const onSuccess = () => leave(m.admin_network_note_saved());

	const createMutation = useMutation({ ...CreateNetworkNoteMutation(network.id), onSuccess, onError });
	const updateMutation = useMutation({ ...UpdateNetworkNoteMutation(note?.id ?? 0), onSuccess, onError });
	const deleteMutation = useMutation({
		...DeleteNetworkNoteMutation(note?.id ?? 0),
		onSuccess: () => {
			queryClient.removeQueries({ queryKey: ["admin", "network-notes", note?.id] });
			return leave(m.admin_network_note_deleted());
		},
		onError,
	});

	const onSubmit = (values: NetworkNoteFormValues) => {
		if (note === undefined) createMutation.mutate(values);
		else updateMutation.mutate(values);
	};

	const pending = createMutation.isPending || updateMutation.isPending || deleteMutation.isPending;

	return (
		<Form {...form}>
			<form className="grid gap-5" onSubmit={form.handleSubmit(onSubmit)}>
				<FormField
					control={form.control}
					name="title"
					render={({ field }) => (
						<FormItem>
							<FormLabel>{m.admin_network_note_field_title()}</FormLabel>
							<FormControl>
								<Input {...field} autoComplete="off" />
							</FormControl>
							<FormMessage />
						</FormItem>
					)}
				/>
				<FormField
					control={form.control}
					name="content"
					render={({ field }) => (
						<FormItem>
							<FormLabel>{m.admin_network_note_field_content()}</FormLabel>
							<FormControl>
								<RichTextEditor
									contentClassName={richContentClassName}
									onBlur={field.onBlur}
									onChange={field.onChange}
									renderToolbarExtra={(insertText) => <EmbedInsertMenu network={network} onInsert={insertText} />}
									value={field.value}
								/>
							</FormControl>
							<FormDescription className="text-xs wrap-anywhere">
								{m.admin_announcement_content_description({
									network: `{{network:${network.id}}}`,
									line: "{{line:456}}",
								})}
							</FormDescription>
							<FormMessage />
						</FormItem>
					)}
				/>
				<div className="flex flex-wrap items-center gap-2">
					{note !== undefined && (
						<ConfirmDialog
							confirmLabel={m.admin_network_note_delete()}
							description={m.admin_network_note_delete_confirm_description()}
							destructive
							onConfirm={() => deleteMutation.mutate()}
							pending={pending}
							title={m.admin_network_note_delete_confirm_title()}
							trigger={
								<Button disabled={pending} type="button" variant="destructive">
									<TrashIcon />
									{m.admin_network_note_delete()}
								</Button>
							}
						/>
					)}
					<div className="ml-auto flex gap-2">
						<NetworkNotePreviewDialog
							content={values.content ?? null}
							title={values.title || m.admin_network_notes_new()}
						/>
						<Button disabled={pending} type="submit" variant="branding-default">
							{m.admin_save()}
						</Button>
					</div>
				</div>
			</form>
		</Form>
	);
}

function NetworkNotePreviewDialog({ title, content }: Readonly<{ title: string; content: string | null }>) {
	return (
		<Dialog>
			<DialogTrigger
				render={
					<Button type="button" variant="outline">
						<EyeIcon />
						{m.admin_announcement_preview()}
					</Button>
				}
			/>
			<DialogContent
				aria-describedby={undefined}
				className="max-h-[95dvh] grid-rows-[auto_minmax(0,1fr)] overflow-hidden"
			>
				<DialogHeader className="pr-8">
					<DialogTitle>{m.network_notes_title()}</DialogTitle>
				</DialogHeader>
				<div className="overflow-y-auto overscroll-contain">
					<NetworkNotesList linkable={false} notes={[{ id: 0, title, content, updatedAt: new Date().toISOString() }]} />
				</div>
			</DialogContent>
		</Dialog>
	);
}
