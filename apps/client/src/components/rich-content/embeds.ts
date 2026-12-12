export type Embed = { kind: "network" | "line"; id: number };

const EMBED_PATTERN = /\{\{\s*(network|line)\s*:\s*(\d+)\s*\}\}/;

export const embedToken = ({ kind, id }: Embed) => `{{${kind}:${id}}}`;

export function splitEmbeds(text: string): (string | Embed)[] {
	const parts = text.split(new RegExp(EMBED_PATTERN.source, "g"));
	const result: (string | Embed)[] = [];
	for (let index = 0; index < parts.length; index += 3) {
		if (parts[index] !== "") result.push(parts[index]!);
		const kind = parts[index + 1];
		if (kind !== undefined) result.push({ kind: kind as Embed["kind"], id: +parts[index + 2]! });
	}
	return result;
}
