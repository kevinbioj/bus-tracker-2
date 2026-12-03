import { type BitmapGrid, createGrid } from "~/components/vehicles-map/vehicles-markers/popup/girouette-bitmap";

const MIN_LIT_ALPHA = 128;
const MIN_LIT_BRIGHTNESS = 96;
const MAX_EXACT_COLORS = 8;

export type ImageImportResult =
	| { status: "ok"; grid: BitmapGrid }
	| { status: "unreadable" }
	| { status: "empty" }
	| { status: "too-large"; width: number; height: number };

function toHex(r: number, g: number, b: number) {
	return `#${[r, g, b].map((channel) => channel.toString(16).padStart(2, "0")).join("")}`.toUpperCase();
}

function fromHex(hex: string) {
	const value = Number.parseInt(hex.slice(1), 16);
	return [(value >> 16) & 0xff, (value >> 8) & 0xff, value & 0xff] as const;
}

function nearestColor(hex: string, candidates: string[]) {
	const [r, g, b] = fromHex(hex);
	let best = candidates[0];
	let bestDistance = Number.POSITIVE_INFINITY;
	for (const candidate of candidates) {
		const [cr, cg, cb] = fromHex(candidate);
		const distance = 2 * (r - cr) ** 2 + 4 * (g - cg) ** 2 + 3 * (b - cb) ** 2;
		if (distance < bestDistance) {
			best = candidate;
			bestDistance = distance;
		}
	}
	return best;
}

async function readPixels(file: File) {
	try {
		const image = await createImageBitmap(file, { colorSpaceConversion: "none", premultiplyAlpha: "none" });
		const canvas = document.createElement("canvas");
		canvas.width = image.width;
		canvas.height = image.height;
		const context = canvas.getContext("2d", { willReadFrequently: true });
		if (context === null) return null;
		context.drawImage(image, 0, 0);
		image.close();
		return context.getImageData(0, 0, canvas.width, canvas.height);
	} catch {
		return null;
	}
}

export async function importImage(
	file: File,
	maxWidth: number,
	maxHeight: number,
	swatches: string[],
): Promise<ImageImportResult> {
	const pixels = await readPixels(file);
	if (pixels === null || pixels.width === 0 || pixels.height === 0) return { status: "unreadable" };
	if (pixels.width > maxWidth || pixels.height > maxHeight) {
		return { status: "too-large", width: pixels.width, height: pixels.height };
	}

	const grid = createGrid(pixels.width, pixels.height);
	const colors = new Set<string>();
	for (let y = 0; y < pixels.height; y += 1) {
		for (let x = 0; x < pixels.width; x += 1) {
			const offset = (y * pixels.width + x) * 4;
			const [r, g, b, a] = pixels.data.subarray(offset, offset + 4);
			if (a < MIN_LIT_ALPHA || Math.max(r, g, b) < MIN_LIT_BRIGHTNESS) continue;
			const color = toHex(r, g, b);
			grid[y][x] = color;
			colors.add(color);
		}
	}

	if (colors.size === 0) return { status: "empty" };
	if (colors.size <= MAX_EXACT_COLORS) return { status: "ok", grid };

	const candidates = swatches.filter((swatch) => Math.max(...fromHex(swatch)) >= MIN_LIT_BRIGHTNESS);
	const snapped = new Map([...colors].map((color) => [color, nearestColor(color, candidates)]));
	return {
		status: "ok",
		grid: grid.map((row) => row.map((color) => (color === null ? null : (snapped.get(color) ?? null)))),
	};
}

export async function exportImage(grid: BitmapGrid, resolve: (color: string) => string) {
	const height = grid.length;
	const width = grid[0]?.length ?? 0;
	const canvas = document.createElement("canvas");
	canvas.width = width;
	canvas.height = height;
	const context = canvas.getContext("2d");
	if (context === null) return null;
	context.fillStyle = "#000000";
	context.fillRect(0, 0, width, height);
	for (let y = 0; y < height; y += 1) {
		for (let x = 0; x < width; x += 1) {
			const color = grid[y][x];
			if (color === null) continue;
			context.fillStyle = resolve(color);
			context.fillRect(x, y, 1, 1);
		}
	}
	return new Promise<Blob | null>((resolveBlob) => canvas.toBlob(resolveBlob, "image/png"));
}
