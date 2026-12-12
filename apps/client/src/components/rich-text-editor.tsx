import { EditorContent, type Editor as TiptapEditor, useEditor, useEditorState } from "@tiptap/react";
import StarterKit from "@tiptap/starter-kit";
import {
	BoldIcon,
	ItalicIcon,
	LinkIcon,
	ListIcon,
	ListOrderedIcon,
	type LucideIcon,
	Redo2Icon,
	UnderlineIcon,
	Undo2Icon,
} from "lucide-react";
import { type FormEvent, type ReactNode, useState } from "react";

import { Button } from "~/components/ui/button";
import { Input } from "~/components/ui/input";
import { Popover, PopoverContent, PopoverTrigger } from "~/components/ui/popover";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";

type RichTextEditorProps = {
	id?: string;
	value: string | null;
	onChange: (value: string | null) => void;
	onBlur?: () => void;
	contentClassName?: string;
	renderToolbarExtra?: (insertText: (text: string) => void) => ReactNode;
	"aria-invalid"?: boolean;
	"aria-describedby"?: string;
};

export function RichTextEditor({
	id,
	value,
	onChange,
	onBlur,
	contentClassName,
	renderToolbarExtra,
	"aria-invalid": ariaInvalid,
	"aria-describedby": ariaDescribedBy,
}: Readonly<RichTextEditorProps>) {
	const editor = useEditor({
		extensions: [
			StarterKit.configure({
				blockquote: false,
				code: false,
				codeBlock: false,
				heading: false,
				horizontalRule: false,
				strike: false,
				link: { autolink: true, defaultProtocol: "https", openOnClick: false },
			}),
		],
		content: value ?? "",
		shouldRerenderOnTransaction: false,
		editorProps: {
			attributes: {
				...(id !== undefined && { id }),
				...(ariaDescribedBy !== undefined && { "aria-describedby": ariaDescribedBy }),
				"aria-multiline": "true",
				role: "textbox",
				class: cn(
					"min-h-40 px-3 py-2 text-sm wrap-anywhere outline-none [&_a]:underline [&_a]:underline-offset-3 [&_p:not(:last-child)]:mb-4",
					contentClassName,
				),
			},
		},
		onUpdate: ({ editor }) => onChange(editor.isEmpty ? null : editor.getHTML()),
		onBlur: () => onBlur?.(),
	});

	return (
		<div
			aria-invalid={ariaInvalid}
			className="overflow-hidden rounded-lg border border-input transition-colors focus-within:border-ring focus-within:ring-3 focus-within:ring-ring/50 aria-invalid:border-destructive aria-invalid:ring-3 aria-invalid:ring-destructive/20 dark:bg-input/30"
		>
			<RichTextToolbar
				editor={editor}
				extra={renderToolbarExtra?.((text) => editor.chain().focus().insertContent(text).run())}
			/>
			<EditorContent editor={editor} />
		</div>
	);
}

function RichTextToolbar({ editor, extra }: Readonly<{ editor: TiptapEditor; extra?: ReactNode }>) {
	const state = useEditorState({
		editor,
		selector: ({ editor }) => ({
			bold: editor.isActive("bold"),
			italic: editor.isActive("italic"),
			underline: editor.isActive("underline"),
			link: editor.isActive("link"),
			bulletList: editor.isActive("bulletList"),
			orderedList: editor.isActive("orderedList"),
			canUndo: editor.can().undo(),
			canRedo: editor.can().redo(),
		}),
	});

	return (
		<div
			aria-label={m.rich_text_toolbar()}
			className="flex flex-wrap items-center gap-0.5 border-b bg-muted/40 p-1"
			role="toolbar"
		>
			<ToolbarButton
				active={state.bold}
				icon={BoldIcon}
				label={m.rich_text_bold()}
				onClick={() => editor.chain().focus().toggleBold().run()}
			/>
			<ToolbarButton
				active={state.italic}
				icon={ItalicIcon}
				label={m.rich_text_italic()}
				onClick={() => editor.chain().focus().toggleItalic().run()}
			/>
			<ToolbarButton
				active={state.underline}
				icon={UnderlineIcon}
				label={m.rich_text_underline()}
				onClick={() => editor.chain().focus().toggleUnderline().run()}
			/>
			<LinkButton active={state.link} editor={editor} />
			{extra}
			<span aria-hidden className="mx-1 h-5 w-px bg-border" />
			<ToolbarButton
				active={state.bulletList}
				icon={ListIcon}
				label={m.rich_text_bullet_list()}
				onClick={() => editor.chain().focus().toggleBulletList().run()}
			/>
			<ToolbarButton
				active={state.orderedList}
				icon={ListOrderedIcon}
				label={m.rich_text_ordered_list()}
				onClick={() => editor.chain().focus().toggleOrderedList().run()}
			/>
			<span aria-hidden className="mx-1 h-5 w-px bg-border" />
			<ToolbarButton
				disabled={!state.canUndo}
				icon={Undo2Icon}
				label={m.rich_text_undo()}
				onClick={() => editor.chain().focus().undo().run()}
			/>
			<ToolbarButton
				disabled={!state.canRedo}
				icon={Redo2Icon}
				label={m.rich_text_redo()}
				onClick={() => editor.chain().focus().redo().run()}
			/>
		</div>
	);
}

type ToolbarButtonProps = {
	active?: boolean;
	disabled?: boolean;
	icon: LucideIcon;
	label: string;
	onClick: () => void;
};

function ToolbarButton({ active, disabled, icon: Icon, label, onClick }: Readonly<ToolbarButtonProps>) {
	return (
		<Button
			aria-label={label}
			aria-pressed={active}
			className={cn(active && "bg-muted text-foreground")}
			disabled={disabled}
			onClick={onClick}
			size="icon-sm"
			title={label}
			type="button"
			variant="ghost"
		>
			<Icon className="size-4" />
		</Button>
	);
}

function LinkButton({ active, editor }: Readonly<{ active: boolean; editor: TiptapEditor }>) {
	const [open, setOpen] = useState(false);
	const [href, setHref] = useState("");

	const onOpenChange = (nextOpen: boolean) => {
		if (nextOpen) setHref(editor.getAttributes("link").href ?? "");
		setOpen(nextOpen);
	};

	const onSubmit = (event: FormEvent<HTMLFormElement>) => {
		event.preventDefault();
		event.stopPropagation();
		const trimmed = href.trim();
		const chain = editor.chain().focus().extendMarkRange("link");
		if (trimmed === "") chain.unsetLink().run();
		else chain.setLink({ href: trimmed }).run();
		setOpen(false);
	};

	const onRemove = () => {
		editor.chain().focus().extendMarkRange("link").unsetLink().run();
		setOpen(false);
	};

	return (
		<Popover open={open} onOpenChange={onOpenChange}>
			<PopoverTrigger
				render={
					<Button
						aria-label={m.rich_text_link()}
						aria-pressed={active}
						className={cn(active && "bg-muted text-foreground")}
						size="icon-sm"
						title={m.rich_text_link()}
						type="button"
						variant="ghost"
					>
						<LinkIcon className="size-4" />
					</Button>
				}
			/>
			<PopoverContent align="start" className="w-80">
				<form className="grid gap-2" onSubmit={onSubmit}>
					<Input
						aria-label={m.rich_text_link_url()}
						autoFocus
						inputMode="url"
						onChange={(event) => setHref(event.target.value)}
						placeholder="https://"
						value={href}
					/>
					<div className="flex justify-end gap-1.5">
						{active && (
							<Button onClick={onRemove} size="sm" type="button" variant="ghost">
								{m.rich_text_link_remove()}
							</Button>
						)}
						<Button size="sm" type="submit" variant="branding-default">
							{m.rich_text_link_apply()}
						</Button>
					</div>
				</form>
			</PopoverContent>
		</Popover>
	);
}
