export type AnnouncementEmbed = { kind: "network" | "line"; id: number };

const EMBED_PATTERN = /\{\{\s*(network|line)\s*:\s*(\d+)\s*\}\}/;

export const embedToken = ({ kind, id }: AnnouncementEmbed) => `{{${kind}:${id}}}`;

export function splitEmbeds(text: string): (string | AnnouncementEmbed)[] {
	const parts = text.split(new RegExp(EMBED_PATTERN.source, "g"));
	const result: (string | AnnouncementEmbed)[] = [];
	for (let index = 0; index < parts.length; index += 3) {
		if (parts[index] !== "") result.push(parts[index]!);
		const kind = parts[index + 1];
		if (kind !== undefined) result.push({ kind: kind as AnnouncementEmbed["kind"], id: +parts[index + 2]! });
	}
	return result;
}
