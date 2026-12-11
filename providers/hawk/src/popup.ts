const statusRegex = /\[<span[^>]*>([^<]+)<\/span>\]/i;
const lineRegex = /(?:{Route}:|Ligne:)(?:\s*<\/?[^>]+>)*\s*(?:<[^>]+>)?([\w\d-]+)(?:<\/[^>]+>)?/i;
const destinationRegex = /(?:{RunDestination}:|Destination:)\s*([^<\n]+)/i;
const lastLocRegex = /(?:{LastLoc}:|Dernière position:)\s*([\d]{2}\/[\d]{2}\/[\d]{4} [\d]{2}:[\d]{2}:[\d]{2})/i;

const OFF_MARKERS = ["Eteint", "SwitchedOff"];
const DEADHEAD_STATUSES = new Set(["En haut le pied"]);

export type PopUp =
	| { kind: "off" }
	| { kind: "out-of-service"; status: string | undefined }
	| { kind: "unreadable"; status: string | undefined }
	| { kind: "in-service"; line: string; destination: string | undefined; lastPositionAt: string };

export function parsePopUp(text: string): PopUp {
	if (OFF_MARKERS.some((marker) => text.includes(marker))) return { kind: "off" };

	const status = statusRegex.exec(text)?.[1]?.trim();
	const line = lineRegex.exec(text)?.[1];
	if (line === undefined || (status !== undefined && DEADHEAD_STATUSES.has(status))) {
		return { kind: "out-of-service", status };
	}

	const lastPositionAt = lastLocRegex.exec(text)?.[1];
	if (lastPositionAt === undefined) return { kind: "unreadable", status };

	const destination = destinationRegex.exec(text)?.[1]?.trim();
	return { kind: "in-service", line, destination: destination || undefined, lastPositionAt };
}
