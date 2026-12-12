import { Accordion as AccordionPrimitive } from "@base-ui/react/accordion";
import dayjs from "dayjs";
import { ChevronDownIcon } from "lucide-react";

import type { NetworkNote } from "~/api/network-notes";
import { RichContent, richContentClassName } from "~/components/rich-content/rich-content";
import type { EmbedBehavior } from "~/components/rich-content/rich-content-embed";
import { AccordionContent } from "~/components/ui/accordion";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";

type NetworkNotesListProps = EmbedBehavior & {
	notes: Pick<NetworkNote, "id" | "title" | "content" | "updatedAt">[];
};

export function NetworkNotesList({ notes, ...behavior }: Readonly<NetworkNotesListProps>) {
	const [singleNote] = notes.length === 1 ? notes : [];

	if (singleNote !== undefined) {
		return (
			<article className="grid gap-2">
				<h3 className="font-semibold leading-snug">{singleNote.title}</h3>
				<NetworkNoteBody note={singleNote} {...behavior} />
			</article>
		);
	}

	return (
		<AccordionPrimitive.Root
			className="divide-y rounded-lg border"
			defaultValue={notes.slice(0, 1).map(({ id }) => id)}
		>
			{notes.map((note) => (
				<AccordionPrimitive.Item key={note.id} value={note.id}>
					<AccordionPrimitive.Header>
						<AccordionPrimitive.Trigger className="group/note flex w-full items-center gap-3 px-3 py-2.5 text-left transition-colors outline-none hover:bg-muted focus-visible:bg-muted">
							<span className="min-w-0 flex-1 text-sm font-semibold leading-snug">{note.title}</span>
							<ChevronDownIcon className="size-4 shrink-0 text-muted-foreground transition-transform group-aria-expanded/note:rotate-180" />
						</AccordionPrimitive.Trigger>
					</AccordionPrimitive.Header>
					<AccordionContent className="px-3 pb-3">
						<NetworkNoteBody note={note} {...behavior} />
					</AccordionContent>
				</AccordionPrimitive.Item>
			))}
		</AccordionPrimitive.Root>
	);
}

type NetworkNoteBodyProps = EmbedBehavior & {
	note: Pick<NetworkNote, "content" | "updatedAt">;
};

function NetworkNoteBody({ note, ...behavior }: Readonly<NetworkNoteBodyProps>) {
	const updatedAt = dayjs(note.updatedAt);

	return (
		<div className="grid gap-3 text-sm">
			{note.content !== null && (
				<RichContent
					className={cn("[&_a]:underline [&_a]:underline-offset-3 [&_p:not(:last-child)]:mb-4", richContentClassName)}
					html={note.content}
					{...behavior}
				/>
			)}
			<p className="text-xs text-muted-foreground">
				<time dateTime={updatedAt.toISOString()}>{m.network_notes_updated_at({ date: updatedAt.format("L") })}</time>
			</p>
		</div>
	);
}
