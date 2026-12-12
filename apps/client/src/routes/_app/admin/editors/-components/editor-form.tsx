import { zodResolver } from "@hookform/resolvers/zod";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "@tanstack/react-router";
import { KeyRoundIcon, TrashIcon } from "lucide-react";
import { useSnackbar } from "notistack";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";

import {
	type AdminEditor,
	adminEditorsKey,
	CreateEditorMutation,
	DeleteEditorMutation,
	type EditorWithToken,
	RegenerateEditorTokenMutation,
	UpdateEditorMutation,
} from "~/api/admin/editors";
import { NetworkPicker } from "~/components/network-picker";
import { Button } from "~/components/ui/button";
import { Checkbox } from "~/components/ui/checkbox";
import { Form, FormControl, FormField, FormItem, FormLabel, FormMessage } from "~/components/ui/form";
import { Input } from "~/components/ui/input";
import * as m from "~/paraglide/messages";
import { ConfirmDialog } from "../../-components/confirm-dialog";
import { type IssuedToken, TokenDialog } from "./token-dialog";

const editorFormSchema = z.object({
	username: z.string().trim().min(1).max(64),
	discordId: z.string().trim().max(32),
	enabled: z.boolean(),
	networkIds: z.array(z.number()),
});

type EditorFormValues = z.infer<typeof editorFormSchema>;

export function EditorForm({ editor }: Readonly<{ editor?: AdminEditor }>) {
	const queryClient = useQueryClient();
	const navigate = useNavigate();
	const { enqueueSnackbar } = useSnackbar();
	const [issued, setIssued] = useState<(IssuedToken & { editorId: number; created: boolean }) | null>(null);

	const form = useForm<EditorFormValues>({
		resolver: zodResolver(editorFormSchema),
		defaultValues: {
			username: editor?.username ?? "",
			discordId: editor?.discordId ?? "",
			enabled: editor?.enabled ?? true,
			networkIds: editor?.allowedNetworks ?? [],
		},
	});

	const invalidate = () =>
		Promise.all([
			queryClient.invalidateQueries({ queryKey: adminEditorsKey }),
			queryClient.invalidateQueries({ queryKey: ["editor"] }),
		]);

	const onError = () => {
		enqueueSnackbar(m.admin_error(), { variant: "error" });
	};

	const onTokenIssued = (created: boolean) => async (result: EditorWithToken) => {
		await invalidate();
		setIssued({ editorId: result.editor.id, username: result.editor.username, token: result.token, created });
	};

	const createMutation = useMutation({ ...CreateEditorMutation, onSuccess: onTokenIssued(true), onError });
	const regenerateMutation = useMutation({
		...RegenerateEditorTokenMutation(editor?.id ?? 0),
		onSuccess: onTokenIssued(false),
		onError,
	});
	const updateMutation = useMutation({
		...UpdateEditorMutation(editor?.id ?? 0),
		onSuccess: async () => {
			await invalidate();
			enqueueSnackbar(m.admin_editor_saved(), { variant: "success" });
			await navigate({ to: "/admin/editors" });
		},
		onError,
	});

	const onSubmit = ({ discordId, ...values }: EditorFormValues) => {
		const input = { ...values, discordId: discordId === "" ? null : discordId };
		if (editor === undefined) createMutation.mutate(input);
		else updateMutation.mutate(input);
	};

	const onTokenDialogClose = async () => {
		const wasCreated = issued?.created ?? false;
		setIssued(null);
		if (wasCreated) {
			enqueueSnackbar(m.admin_editor_saved(), { variant: "success" });
			await navigate({ to: "/admin/editors" });
		}
	};

	const deleteMutation = useMutation({
		...DeleteEditorMutation(editor?.id ?? 0),
		onSuccess: async () => {
			queryClient.removeQueries({ queryKey: [...adminEditorsKey, editor?.id] });
			await invalidate();
			enqueueSnackbar(m.admin_editor_deleted(), { variant: "success" });
			await navigate({ to: "/admin/editors" });
		},
		onError,
	});

	const pending =
		createMutation.isPending || updateMutation.isPending || regenerateMutation.isPending || deleteMutation.isPending;

	return (
		<>
			<Form {...form}>
				<form className="grid gap-5" onSubmit={form.handleSubmit(onSubmit)}>
					<div className="grid grid-cols-[minmax(0,1fr)_auto] gap-x-3 gap-y-5 sm:grid-cols-[minmax(0,1fr)_12rem_auto]">
						<FormField
							control={form.control}
							name="username"
							render={({ field }) => (
								<FormItem className="col-span-2 sm:col-span-1">
									<FormLabel>{m.admin_editor_field_username()}</FormLabel>
									<FormControl>
										<Input {...field} autoComplete="off" />
									</FormControl>
									<FormMessage />
								</FormItem>
							)}
						/>
						<FormField
							control={form.control}
							name="discordId"
							render={({ field }) => (
								<FormItem>
									<FormLabel>{m.admin_editor_field_discord_id()}</FormLabel>
									<FormControl>
										<Input {...field} autoComplete="off" className="tabular-nums" inputMode="numeric" maxLength={32} />
									</FormControl>
									<FormMessage />
								</FormItem>
							)}
						/>
						<FormField
							control={form.control}
							name="enabled"
							render={({ field }) => (
								<FormItem className="content-start justify-items-center">
									<FormLabel>{m.admin_editor_field_enabled()}</FormLabel>
									<div className="flex h-8 items-center">
										<FormControl>
											<Checkbox checked={field.value} onCheckedChange={field.onChange} />
										</FormControl>
									</div>
								</FormItem>
							)}
						/>
					</div>
					<FormField
						control={form.control}
						name="networkIds"
						render={({ field }) => (
							<FormItem>
								<FormLabel>{m.admin_editor_field_networks()}</FormLabel>
								<NetworkPicker onChange={field.onChange} value={field.value} />
								<FormMessage />
							</FormItem>
						)}
					/>
					<div className="flex flex-wrap items-center gap-2">
						{editor !== undefined && (
							<ConfirmDialog
								confirmLabel={m.admin_editor_delete()}
								description={m.admin_editor_delete_confirm_description()}
								destructive
								onConfirm={() => deleteMutation.mutate()}
								pending={pending}
								title={m.admin_editor_delete_confirm_title()}
								trigger={
									<Button disabled={pending} type="button" variant="destructive">
										<TrashIcon />
										{m.admin_editor_delete()}
									</Button>
								}
							/>
						)}
						{editor !== undefined && (
							<ConfirmDialog
								confirmLabel={m.admin_editor_regenerate_token()}
								description={m.admin_editor_regenerate_token_confirm_description()}
								onConfirm={() => regenerateMutation.mutate()}
								pending={pending}
								title={m.admin_editor_regenerate_token_confirm_title()}
								trigger={
									<Button disabled={pending} type="button" variant="outline">
										<KeyRoundIcon />
										{m.admin_editor_regenerate_token()}
									</Button>
								}
							/>
						)}
						<Button className="ml-auto" disabled={pending} type="submit" variant="branding-default">
							{m.admin_save()}
						</Button>
					</div>
				</form>
			</Form>
			<TokenDialog issued={issued} onClose={onTokenDialogClose} />
		</>
	);
}
