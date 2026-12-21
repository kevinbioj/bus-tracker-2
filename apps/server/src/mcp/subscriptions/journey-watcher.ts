import { getJourney, onJourneysChanged } from "../../core/store/journey-store.js";
import type { ResourceTemplateDefinition } from "../resources/templates.js";
import type { SubscriptionRegistry } from "./registry.js";
import type { ThrottledNotifier } from "./throttled-notifier.js";

export function watchJourneys(
	registry: SubscriptionRegistry,
	notifier: ThrottledNotifier,
	templates: ResourceTemplateDefinition[],
) {
	const sources = templates.flatMap(({ kind, changes }) =>
		"withJourney" in changes ? [{ kind, idOf: changes.withJourney }] : [],
	);

	return onJourneysChanged((journeyIds) => {
		if (registry.isEmpty) return;

		const uris = new Set<string>();
		for (const journeyId of journeyIds) {
			const journey = getJourney(journeyId);
			for (const { kind, idOf } of sources) {
				const id = idOf(journeyId, journey);
				if (id !== undefined) for (const uri of registry.urisOf(kind, id)) uris.add(uri);
			}
		}
		for (const uri of uris) notifier.notify(uri);
	});
}
