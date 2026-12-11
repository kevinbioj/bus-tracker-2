import { describe, expect, it } from "vitest";

import { Shape } from "./shape.js";

/** Tracé rectiligne le long de l'équateur, jalonné tous les 0,01° — sans distances curvilignes. */
const shape = new Shape(
	"shape",
	new Float64Array([
		0,
		0,
		Number.NaN,
		0,
		0.01,
		Number.NaN,
		0,
		0.02,
		Number.NaN,
		0,
		0.03,
		Number.NaN,
		0,
		0.04,
		Number.NaN,
	]),
);

describe("Shape#sliceBetweenPositions", () => {
	it("découpe entre les points les plus proches des deux positions, distances curvilignes ou non", () => {
		// Les positions données tombent à côté du tracé : chacune est ramenée au point le plus proche.
		expect(
			shape.sliceBetweenPositions({ latitude: 0.001, longitude: 0.009 }, { latitude: -0.001, longitude: 0.031 }),
		).toEqual([
			[0, 0.01],
			[0, 0.02],
			[0, 0.03],
		]);
	});

	it("inclut les deux extrémités du tracé lorsqu'elles sont désignées", () => {
		expect(shape.sliceBetweenPositions({ latitude: 0, longitude: 0 }, { latitude: 0, longitude: 0.04 })).toHaveLength(
			5,
		);
	});

	it("refuse une plage vide ou remontant le tracé", () => {
		expect(shape.sliceBetweenPositions({ latitude: 0, longitude: 0.02 }, { latitude: 0, longitude: 0.02 })).toEqual([]);
		expect(shape.sliceBetweenPositions({ latitude: 0, longitude: 0.03 }, { latitude: 0, longitude: 0.01 })).toEqual([]);
	});
});

describe("Shape#projectPosition", () => {
	it("projette sur le segment le plus proche, entre deux sommets", () => {
		const projection = shape.projectPosition(0.001, 0.005);

		expect(projection?.latitude).toBeCloseTo(0, 5);
		expect(projection?.longitude).toBeCloseTo(0.005, 5);
		expect(projection?.distance).toBeCloseTo(111, 0);
	});

	it("ne projette rien hors d'un tracé vide", () => {
		expect(new Shape("shape:empty", new Float64Array([])).projectPosition(0, 0)).toBeUndefined();
	});
});

describe("Shape#distanceToPosition", () => {
	it("mesure jusqu'à la projection sur le segment, non jusqu'au sommet le plus proche", () => {
		// Position au milieu du premier segment, décalée de ~111 m au nord : les deux sommets qui
		// l'encadrent sont bien plus loin qu'elle ne l'est du segment lui-même.
		expect(shape.distanceToPosition(0.001, 0.005)).toBeCloseTo(111, 0);
	});

	it("renvoie une distance nulle pour une position posée sur le tracé", () => {
		expect(shape.distanceToPosition(0, 0.02)).toBeCloseTo(0, 5);
	});
});

describe("Shape#projectStopsInOrder", () => {
	/** Tracé à l'équateur, un sommet tous les 0,0001° (~11 m) : [longitude, distance]. */
	const createLineShape = (longitudes: number[]) => {
		const points = new Float64Array(longitudes.length * 3);
		let distance = 0;
		for (let i = 0; i < longitudes.length; i++) {
			if (i > 0) distance += Math.abs(longitudes[i]! - longitudes[i - 1]!) * 111_320;
			points[i * 3] = i > 0 && longitudes[i] === longitudes[i - 1] ? 0.0001 : 0;
			points[i * 3 + 1] = longitudes[i]!;
			points[i * 3 + 2] = distance;
		}
		return new Shape("line", points);
	};

	it("projette le terminus d'une boucle sur le retour du demi-tour, pas sur l'aller", () => {
		// Aller jusqu'à 0.0005 en passant devant le terminus (0.0003), demi-tour, retour jusqu'à lui.
		const shape = createLineShape([0, 0.0001, 0.0002, 0.0003, 0.0004, 0.0005, 0.0004, 0.0003]);
		const [first, terminus] = shape.projectStopsInOrder([
			{ latitude: 0, longitude: 0 },
			{ latitude: 0, longitude: 0.0003 },
		]);

		expect(first).toBe(0);
		expect(terminus).toBeCloseTo(0.0007 * 111_320, 3);
	});

	it("ne fait pas reculer un arrêt en deçà du précédent", () => {
		const shape = createLineShape([0, 0.0001, 0.0002, 0.0003, 0.0002, 0.0001]);
		const distances = shape.projectStopsInOrder([
			{ latitude: 0, longitude: 0 },
			{ latitude: 0, longitude: 0.0003 },
			{ latitude: 0, longitude: 0.0002 },
			{ latitude: 0, longitude: 0.0001 },
		]);

		expect(distances.map((distance) => Math.round(distance))).toEqual([0, 33, 45, 56]);
	});

	it("projette sur les segments, entre deux sommets", () => {
		const shape = createLineShape([0, 0.001]);
		const [distance] = shape.projectStopsInOrder([{ latitude: 0.00001, longitude: 0.00025 }]);

		expect(distance).toBeCloseTo(0.00025 * 111_320, 3);
	});
});

/** Tracé rectiligne vers l'est le long de l'équateur, avec distances curvilignes (1 000 m / 0,01°). */
const distancedShape = new Shape("shape:distanced", new Float64Array([0, 0, 0, 0, 0.01, 1000, 0, 0.02, 2000]));

describe("Shape#interpolateAt", () => {
	it("donne au dernier point le cap du segment qui y mène", () => {
		expect(distancedShape.interpolateAt(2000)?.bearing).toBeCloseTo(90, 5);
	});

	it("ne situe aucun point sur un tracé sans distances curvilignes", () => {
		expect(shape.interpolateAt(1500)).toBeUndefined();
	});
});

describe("Shape#locateStop", () => {
	it("place un arrêt à côté du tracé sur le tracé, à sa distance curviligne", () => {
		// Arrêt ~22 m au nord du tracé, sur le trottoir.
		const point = distancedShape.locateStop({ latitude: 0.0002, longitude: 0.005 }, 500);

		expect(point?.latitude).toBeCloseTo(0, 6);
		expect(point?.longitude).toBeCloseTo(0.005, 6);
		expect(point?.bearing).toBeCloseTo(90, 5);
		expect(point?.distanceTraveled).toBe(500);
	});

	it("projette l'arrêt quand sa distance curviligne désigne un point éloigné de lui", () => {
		// Distance relative à un autre tracé : elle désigne un point à plus d'un kilomètre de l'arrêt.
		const point = distancedShape.locateStop({ latitude: 0.0002, longitude: 0.015 }, 200);

		expect(point?.latitude).toBeCloseTo(0, 6);
		expect(point?.longitude).toBeCloseTo(0.015, 6);
		expect(point?.distanceTraveled).toBeCloseTo(1500, 5);
	});

	it("projette l'arrêt faute de distance curviligne", () => {
		const point = distancedShape.locateStop({ latitude: -0.0002, longitude: 0.012 }, undefined);

		expect(point?.longitude).toBeCloseTo(0.012, 6);
		expect(point?.distanceTraveled).toBeCloseTo(1200, 5);
	});

	it("ne donne aucune distance curviligne sur un tracé qui n'en porte pas", () => {
		const point = shape.locateStop({ latitude: 0.0002, longitude: 0.015 }, undefined);

		expect(point?.longitude).toBeCloseTo(0.015, 6);
		expect(point?.distanceTraveled).toBeUndefined();
	});

	it("projette l'arrêt quand seuls les horaires portent des distances curvilignes", () => {
		const point = shape.locateStop({ latitude: 0.0002, longitude: 0.015 }, 1500);

		expect(point?.latitude).toBeCloseTo(0, 6);
		expect(point?.longitude).toBeCloseTo(0.015, 6);
	});
});

function legacyPathJson(shape: Shape) {
	const p: [number, number, number | undefined][] = [];
	for (let i = 0; i < shape.length; i++) {
		const longitude = shape.getPointLongitude(i);
		const latitude = shape.getPointLatitude(i);
		const distanceTraveled = shape.getPointDistanceTraveled(i);
		p.push([
			Math.round(latitude * 1000000) / 1000000,
			Math.round(longitude * 1000000) / 1000000,
			distanceTraveled ? Math.round(distanceTraveled * 10) / 10 : undefined,
		]);
	}
	return JSON.stringify({ p });
}

describe("Shape#toPathJson", () => {
	it("sérialise le tracé comme l'ancien format des tracés de course", () => {
		const withDistances = new Shape("d", new Float64Array([49.44, 1.09, 0, 49.45, 1.1, 120.54, 49.46, 1.11, 250]));
		const rounded = new Shape("r", new Float64Array([49.12345678, -1.0000004, 12.345, -0.0000001, 179.9999999, 1e-7]));
		const empty = new Shape("empty", new Float64Array(0));

		for (const s of [withDistances, shape, rounded, empty]) {
			expect(s.toPathJson()).toBe(legacyPathJson(s));
		}
		expect(empty.toPathJson()).toBe('{"p":[]}');
	});
});
