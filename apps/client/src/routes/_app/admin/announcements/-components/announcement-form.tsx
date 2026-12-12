import { zodResolver } from "@hookform/resolvers/zod";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "@tanstack/react-router";
import { TrashIcon } from "lucide-react";
import { useSnackbar } from "notistack";
import { useId } from "react";
import { useForm, useWatch } from "react-hook-form";
import { z } from "zod";

import {
	adminAnnouncementsKey,
	CreateAnnouncementMutation,
	DeleteAnnouncementMutation,
	UpdateAnnouncementMutation,
} from "~/api/admin/announcements";
import type { Announcement } from "~/api/announcements";
import { DateTimeField } from "~/components/date-time-field";
import { RichTextEditor } from "~/components/rich-text-editor";
import { Button } from "~/components/ui/button";
import { Form, FormControl, FormDescription, FormField, FormItem, FormLabel, FormMessage } from "~/components/ui/form";
import { Input } from "~/components/ui/input";
import * as m from "~/paraglide/messages";
import { announcementContentClassName } from "~/routes/_app/-components/announcements/announcement";
import { ConfirmDialog } from "../../-components/confirm-dialog";
import { AnnouncementPreviewDialog } from "./announcement-preview-dialog";
import { AnnouncementTypeChoice } from "./announcement-type-choice";
import { EmbedInsertMenu } from "./embed-insert-menu";

const announcementFormSchema = z
	.object({
		title: z.string().trim().min(1),
		type: z.enum(["INFO", "OUTAGE"]),
		publishedAt: z.string().nullable(),
		expiresAt: z.string().nullable(),
		content: z.string().nullable(),
	})
	.refine(
		({ publishedAt, expiresAt }) =>
			publishedAt === null || expiresAt === null || new Date(expiresAt) > new Date(publishedAt),
		{ path: ["expiresAt"], message: m.admin_announcement_expires_before_publish() },
	);

type AnnouncementFormValues = z.infer<typeof announcementFormSchema>;

export function AnnouncementForm({ announcement }: Readonly<{ announcement?: Announcement }>) {
	const queryClient = useQueryClient();
	const navigate = useNavigate();
	const { enqueueSnackbar } = useSnackbar();

	const form = useForm<AnnouncementFormValues>({
		resolver: zodResolver(announcementFormSchema),
		defaultValues: {
			title: announcement?.title ?? "",
			type: announcement?.type ?? "INFO",
			publishedAt: announcement?.publishedAt ?? null,
			expiresAt: announcement?.expiresAt ?? null,
			content: announcement?.content ?? null,
		},
	});
	const values = useWatch({ control: form.control });
	const typeLabelId = useId();

	const onSaved = async () => {
		await Promise.all([
			queryClient.invalidateQueries({ queryKey: adminAnnouncementsKey }),
			queryClient.invalidateQueries({ queryKey: ["announcements"] }),
		]);
		enqueueSnackbar(m.admin_announcement_saved(), { variant: "success" });
		await navigate({ to: "/admin/announcements" });
	};

	const onError = () => enqueueSnackbar(m.admin_error(), { variant: "error" });

	const createMutation = useMutation({ ...CreateAnnouncementMutation, onSuccess: onSaved, onError });
	const updateMutation = useMutation({
		...UpdateAnnouncementMutation(announcement?.id ?? 0),
		onSuccess: onSaved,
		onError,
	});
	const deleteMutation = useMutation({
		...DeleteAnnouncementMutation(announcement?.id ?? 0),
		onSuccess: async () => {
			queryClient.removeQueries({ queryKey: [...adminAnnouncementsKey, announcement?.id] });
			await Promise.all([
				queryClient.invalidateQueries({ queryKey: adminAnnouncementsKey }),
				queryClient.invalidateQueries({ queryKey: ["announcements"] }),
			]);
			enqueueSnackbar(m.admin_announcement_deleted(), { variant: "success" });
			await navigate({ to: "/admin/announcements" });
		},
		onError,
	});

	const onSubmit = (values: AnnouncementFormValues) => {
		if (announcement === undefined) createMutation.mutate(values);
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
							<FormLabel>{m.admin_announcement_field_title()}</FormLabel>
							<FormControl>
								<Input {...field} autoComplete="off" />
							</FormControl>
							<FormMessage />
						</FormItem>
					)}
				/>
				<FormField
					control={form.control}
					name="type"
					render={({ field }) => (
						<div className="grid gap-2">
							<span className="text-sm leading-none font-medium" id={typeLabelId}>
								{m.admin_announcement_field_type()}
							</span>
							<AnnouncementTypeChoice
								aria-labelledby={typeLabelId}
								name={field.name}
								onChange={field.onChange}
								value={field.value}
							/>
						</div>
					)}
				/>
				<div className="grid gap-5 sm:grid-cols-2">
					<FormField
						control={form.control}
						name="publishedAt"
						render={({ field }) => (
							<FormItem className="content-start">
								<FormLabel>{m.admin_announcement_field_published_at()}</FormLabel>
								<FormControl>
									<DateTimeField
										clearLabel={m.admin_date_clear()}
										nowLabel={m.admin_date_now()}
										onChange={field.onChange}
										placeholder={m.admin_date_placeholder()}
										value={field.value}
									/>
								</FormControl>
								<FormDescription className="text-xs">
									{m.admin_announcement_field_published_at_description()}
								</FormDescription>
								<FormMessage />
							</FormItem>
						)}
					/>
					<FormField
						control={form.control}
						name="expiresAt"
						render={({ field }) => (
							<FormItem className="content-start">
								<FormLabel>{m.admin_announcement_field_expires_at()}</FormLabel>
								<FormControl>
									<DateTimeField
										clearLabel={m.admin_date_clear()}
										nowLabel={m.admin_date_now()}
										onChange={field.onChange}
										placeholder={m.admin_date_placeholder()}
										value={field.value}
									/>
								</FormControl>
								<FormDescription className="text-xs">
									{m.admin_announcement_field_expires_at_description()}
								</FormDescription>
								<FormMessage />
							</FormItem>
						)}
					/>
				</div>
				<FormField
					control={form.control}
					name="content"
					render={({ field }) => (
						<FormItem>
							<FormLabel>{m.admin_announcement_field_content()}</FormLabel>
							<FormControl>
								<RichTextEditor
									contentClassName={announcementContentClassName}
									onBlur={field.onBlur}
									onChange={field.onChange}
									renderToolbarExtra={(insertText) => <EmbedInsertMenu onInsert={insertText} />}
									value={field.value}
								/>
							</FormControl>
							<FormDescription className="text-xs wrap-anywhere">
								{m.admin_announcement_content_description({
									network: "{{network:123}}",
									line: "{{line:456}}",
								})}
							</FormDescription>
							<FormMessage />
						</FormItem>
					)}
				/>
				<div className="flex flex-wrap items-center gap-2">
					{announcement !== undefined && (
						<ConfirmDialog
							confirmLabel={m.admin_announcement_delete()}
							description={m.admin_announcement_delete_confirm_description()}
							destructive
							onConfirm={() => deleteMutation.mutate()}
							pending={pending}
							title={m.admin_announcement_delete_confirm_title()}
							trigger={
								<Button disabled={pending} type="button" variant="destructive">
									<TrashIcon />
									{m.admin_announcement_delete()}
								</Button>
							}
						/>
					)}
					<div className="ml-auto flex gap-2">
						<AnnouncementPreviewDialog
							announcement={{
								id: announcement?.id ?? 0,
								title: values.title || m.admin_announcements_new(),
								content: values.content ?? null,
								type: values.type ?? "INFO",
								publishedAt: values.publishedAt ?? null,
								expiresAt: values.expiresAt ?? null,
								createdAt: announcement?.createdAt,
								updatedAt: announcement === undefined ? undefined : new Date().toISOString(),
							}}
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
