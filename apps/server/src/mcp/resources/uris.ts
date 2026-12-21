const resources = {
	network: { template: "bus-tracker://networks/{networkId}", numeric: true },
	line: { template: "bus-tracker://lines/{lineId}", numeric: true },
	lineAlerts: { template: "bus-tracker://lines/{lineId}/alerts", numeric: true },
	vehicle: { template: "bus-tracker://vehicles/{vehicleId}", numeric: true },
	journey: { template: "bus-tracker://journeys/{journeyId}", numeric: false },
	stopDepartures: { template: "bus-tracker://stops/{stopRef}/departures", numeric: false },
} as const;

export type ResourceKind = keyof typeof resources;

const RESOURCE_KINDS = Object.keys(resources) as ResourceKind[];

export const NETWORKS_URI = "bus-tracker://networks";

export const uriTemplateOf = (kind: ResourceKind) => resources[kind].template;

const patterns = Object.fromEntries(
	RESOURCE_KINDS.map((kind) => {
		const { template, numeric } = resources[kind];
		const [prefix, suffix] = template.split(/\{\w+\}/).map((part) => part.replace(/[/.]/g, "\\$&"));
		return [kind, new RegExp(`^${prefix}(${numeric ? "\\d+" : "[^/]+"})${suffix}$`)];
	}),
) as Record<ResourceKind, RegExp>;

export function resourceUri(kind: ResourceKind, id: string | number) {
	return uriTemplateOf(kind).replace(/\{\w+\}/, encodeURIComponent(String(id)));
}

export const safeDecode = (value: string) => {
	try {
		return decodeURIComponent(value);
	} catch {
		return undefined;
	}
};

export function parseResourceUri(uri: string): { kind: ResourceKind; id: string } | undefined {
	for (const kind of RESOURCE_KINDS) {
		const encodedId = patterns[kind].exec(uri)?.[1];
		if (encodedId === undefined) continue;
		const id = safeDecode(encodedId);
		return id !== undefined ? { kind, id } : undefined;
	}
	return undefined;
}
