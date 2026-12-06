import { describe, expect, it } from "vitest";

import { Source } from "./source.js";

describe("Source (références saisies en configuration)", () => {
	it("remplace les : du réseau et de l'exploitant", () => {
		const source = new Source("test", {
			staticResourceHref: "https://example.com/gtfs.zip",
			getNetworkRef: () => "IDFM:1088",
			getOperatorRef: () => "SNCF:RER",
		});

		expect(source.options.getNetworkRef()).toBe("IDFMx1088");
		expect(source.options.getOperatorRef?.()).toBe("SNCFxRER");
	});

	it("laisse un exploitant absent tel quel", () => {
		const source = new Source("test", {
			staticResourceHref: "https://example.com/gtfs.zip",
			getNetworkRef: () => "TCL",
			getOperatorRef: () => undefined,
		});

		expect(source.options.getNetworkRef()).toBe("TCL");
		expect(source.options.getOperatorRef?.()).toBeUndefined();
	});
});
