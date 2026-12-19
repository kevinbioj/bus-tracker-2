const MINUTE_MS = 60_000;

const serviceDayStartMs = (serviceDate: string) =>
	Temporal.PlainDate.from(serviceDate).toZonedDateTime("UTC").epochMilliseconds;

export function toServiceMinute(serviceDate: string, instant: Temporal.Instant | string) {
	const epochMs =
		typeof instant === "string" ? Temporal.Instant.from(instant).epochMilliseconds : instant.epochMilliseconds;
	return Math.round((epochMs - serviceDayStartMs(serviceDate)) / MINUTE_MS);
}

export function fromServiceMinute(serviceDate: string, minute: number) {
	return Temporal.Instant.fromEpochMilliseconds(serviceDayStartMs(serviceDate) + minute * MINUTE_MS);
}

export const isSmallint = (value: number) => Number.isInteger(value) && value >= -32_768 && value <= 32_767;
