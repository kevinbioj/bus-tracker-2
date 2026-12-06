import { describe, expect, it } from "vitest";

import { Shape } from "../model/shape.js";
import { advanceBearingTrack, inferBearing } from "./infer-bearing.js";

const eastboundShape = new Shape(
	"shape",
	new Float64Array([0, 0, Number.NaN, 0, 0.01, Number.NaN, 0, 0.02, Number.NaN]),
);

describe("advanceBearingTrack", () => {
	it("n'a pas de cap à la première position", () => {
		expect(advanceBearingTrack(undefined, { latitude: 0, longitude: 0 }).bearing).toBeUndefined();
	});

	it("garde l'ancrage et le cap tant que le véhicule n'a pas assez bougé", () => {
		const previous = { latitude: 0, longitude: 0, bearing: 90 };
		expect(advanceBearingTrack(previous, { latitude: 0.00005, longitude: 0 })).toBe(previous);
	});

	it("calcule le cap depuis l'ancrage lorsque le véhicule s'est déplacé", () => {
		const track = advanceBearingTrack(
			{ latitude: 0, longitude: 0, bearing: undefined },
			{ latitude: 0.001, longitude: 0 },
		);
		expect(track).toMatchObject({ latitude: 0.001, longitude: 0 });
		expect(track.bearing).toBeCloseTo(0, 5);
	});
});

describe("inferBearing", () => {
	it("prend le cap du tracé lorsque la position en est proche", () => {
		const track = { latitude: 0, longitude: 0, bearing: 180 };
		expect(inferBearing({ latitude: 0.0001, longitude: 0.005 }, eastboundShape, track)).toBeCloseTo(90, 5);
	});

	it("se rabat sur le déplacement lorsque la position est loin du tracé", () => {
		const track = { latitude: 0, longitude: 0, bearing: 180 };
		expect(inferBearing({ latitude: 0.01, longitude: 0.005 }, eastboundShape, track)).toBe(180);
	});

	it("se rabat sur le déplacement sans tracé", () => {
		expect(inferBearing({ latitude: 0, longitude: 0 }, undefined, { latitude: 0, longitude: 0, bearing: 45 })).toBe(45);
	});
});
