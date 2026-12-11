import { getDirection } from "../utils/get-direction.js";
import { getDistance } from "../utils/get-distance.js";

const toJsonNumber = (value: number) => (Number.isFinite(value) ? String(value) : "null");

/**
 * Écart, en mètres au-delà du passage le plus proche, en deçà duquel un autre passage du tracé est
 * considéré comme desservant lui aussi l'arrêt.
 */
const STOP_PASS_TOLERANCE_M = 10;

/**
 * Écart maximal, en mètres, entre un arrêt et le point du tracé désigné par sa distance curviligne.
 * Au-delà, cette distance se rapporte à un autre tracé que celui-ci et l'arrêt est projeté à la place.
 */
const STOP_LOCATION_TOLERANCE_M = 50;

export class Shape {
	#unitsPerMeter: number | undefined;

	constructor(
		readonly id: string,
		private readonly points: Float64Array,
		readonly recalculatedDistances = false,
		/** Coordonnées arrondies à la source, comme celles d'une polyligne encodée (1e-5). */
		readonly approximateCoordinates = false,
	) {}

	get length() {
		return this.points.length / 3;
	}

	getPointLatitude(index: number) {
		return this.points[index * 3]!;
	}

	getPointLongitude(index: number) {
		return this.points[index * 3 + 1]!;
	}

	getPointDistanceTraveled(index: number) {
		return this.points[index * 3 + 2];
	}

	get unitsPerMeter() {
		if (this.#unitsPerMeter !== undefined) return this.#unitsPerMeter;

		let meters = 0;
		for (let i = 1; i < this.length; i++) {
			meters += getDistance(
				this.getPointLatitude(i - 1),
				this.getPointLongitude(i - 1),
				this.getPointLatitude(i),
				this.getPointLongitude(i),
			);
		}
		const units = (this.getPointDistanceTraveled(this.length - 1) ?? 0) - (this.getPointDistanceTraveled(0) ?? 0);
		const ratio = units / meters;
		this.#unitsPerMeter = this.recalculatedDistances || !Number.isFinite(ratio) || ratio <= 0 ? 1 : ratio;
		return this.#unitsPerMeter;
	}

	getPoint(index: number): [number, number] {
		return [this.getPointLatitude(index), this.getPointLongitude(index)];
	}

	/**
	 * Indice du point du tracé le plus proche de la position donnée.
	 *
	 * Les points sont classés sur leur écart planaire (projection équirectangulaire locale), qui suffit
	 * à les départager à l'échelle d'un tracé : un haversine par point coûterait bien davantage, pour
	 * un classement identique au voisinage de la position.
	 */
	findClosestPointIndex(lat: number, lon: number) {
		const cosLat = Math.cos((lat * Math.PI) / 180);
		let closestDist = Infinity;
		let closestIndex = 0;

		for (let i = 0; i < this.length; i++) {
			const dx = (this.getPointLongitude(i) - lon) * cosLat;
			const dy = this.getPointLatitude(i) - lat;
			const dist = dx * dx + dy * dy;

			if (dist < closestDist) {
				closestDist = dist;
				closestIndex = i;
			}
		}

		return closestIndex;
	}

	findClosestPointDistance(lat: number, lon: number) {
		return this.getPointDistanceTraveled(this.findClosestPointIndex(lat, lon)) || 0;
	}

	/**
	 * Distances curvilignes d'arrêts desservis dans l'ordre donné, projetés sur le tracé.
	 *
	 * Chaque arrêt est cherché sur les segments du tracé à partir de la projection du précédent : un
	 * tracé qui repasse près d'un arrêt ne le fait pas revenir en arrière. Quand il passe plusieurs
	 * fois près du même arrêt, le premier arrêt retient le premier passage et le dernier arrêt le
	 * dernier — un terminus en boucle, desservi au retour d'un demi-tour, est passé une première fois
	 * à l'aller ; les autres, le passage le plus proche.
	 *
	 * Sans distances curvilignes exploitables, chaque arrêt est ramené au sommet le plus proche.
	 */
	projectStopsInOrder(stops: { latitude: number; longitude: number }[]): number[] {
		if (this.length < 2) return stops.map(() => this.getPointDistanceTraveled(0) || 0);

		for (let i = 0; i < this.length; i++) {
			if (Number.isNaN(this.getPointDistanceTraveled(i) ?? Number.NaN)) {
				return stops.map((stop) => this.findClosestPointDistance(stop.latitude, stop.longitude));
			}
		}

		const offsets = new Float64Array(this.length - 1);
		const alongs = new Float64Array(this.length - 1);
		const distances: number[] = [];
		let minDistance = Number.NEGATIVE_INFINITY;

		for (let k = 0; k < stops.length; k++) {
			const { latitude, longitude } = stops[k]!;
			const metersPerDegreeLatitude = 111_320;
			const metersPerDegreeLongitude = metersPerDegreeLatitude * Math.cos((latitude * Math.PI) / 180);

			let bestOffset = Number.POSITIVE_INFINITY;
			let bestSegment = -1;

			for (let j = 0; j < this.length - 1; j++) {
				const aDistance = this.getPointDistanceTraveled(j)!;
				const bDistance = this.getPointDistanceTraveled(j + 1)!;
				offsets[j] = Number.POSITIVE_INFINITY;
				if (bDistance < minDistance) continue;

				const ax = (this.getPointLongitude(j) - longitude) * metersPerDegreeLongitude;
				const ay = (this.getPointLatitude(j) - latitude) * metersPerDegreeLatitude;
				const dx = (this.getPointLongitude(j + 1) - this.getPointLongitude(j)) * metersPerDegreeLongitude;
				const dy = (this.getPointLatitude(j + 1) - this.getPointLatitude(j)) * metersPerDegreeLatitude;
				const lengthSquared = dx * dx + dy * dy;

				let t = lengthSquared === 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / lengthSquared));
				// Le segment qui porte la projection de l'arrêt précédent n'est parcouru qu'au-delà d'elle.
				if (aDistance < minDistance && bDistance > aDistance) {
					t = Math.max(t, (minDistance - aDistance) / (bDistance - aDistance));
				}

				offsets[j] = Math.hypot(ax + t * dx, ay + t * dy);
				alongs[j] = aDistance + t * (bDistance - aDistance);

				if (offsets[j]! < bestOffset) {
					bestOffset = offsets[j]!;
					bestSegment = j;
				}
			}

			// Tracé épuisé par les arrêts précédents : l'arrêt est rendu à la fin du tracé.
			if (bestSegment === -1) {
				distances.push(Math.max(minDistance, this.getPointDistanceTraveled(this.length - 1)!));
				continue;
			}

			let chosenSegment = bestSegment;
			const isFirst = k === 0;
			const isLast = k === stops.length - 1;
			if (isFirst !== isLast) {
				// Passages du tracé près de l'arrêt : suites de segments à peine plus éloignés que le plus proche.
				const threshold = bestOffset + STOP_PASS_TOLERANCE_M;
				const passes: { from: number; to: number }[] = [];
				for (let j = 0; j < this.length - 1; j++) {
					if (offsets[j]! > threshold) continue;
					const lastPass = passes.at(-1);
					if (lastPass !== undefined && lastPass.to === j - 1) lastPass.to = j;
					else passes.push({ from: j, to: j });
				}

				const pass = isFirst ? passes[0]! : passes.at(-1)!;
				chosenSegment = pass.from;
				for (let j = pass.from; j <= pass.to; j++) {
					if (offsets[j]! < offsets[chosenSegment]!) chosenSegment = j;
				}
			}

			minDistance = alongs[chosenSegment]!;
			distances.push(minDistance);
		}

		return distances;
	}

	findPointIndex(distanceTraveled: number) {
		let low = 0;
		let high = this.length - 1;

		while (low <= high) {
			const mid = (low + high) >>> 1;
			const midDist = this.getPointDistanceTraveled(mid);
			if (midDist === undefined || Number.isNaN(midDist)) {
				return undefined;
			}

			if (midDist < distanceTraveled) {
				low = mid + 1;
			} else if (midDist > distanceTraveled) {
				high = mid - 1;
			} else {
				return mid;
			}
		}

		return Math.max(0, high);
	}

	/**
	 * Projette une distance curviligne sur le tracé : interpolation linéaire entre les deux
	 * points de shape qui l'encadrent, et cap du segment ainsi obtenu.
	 */
	interpolateAt(distanceTraveled: number): { latitude: number; longitude: number; bearing: number } | undefined {
		const pointIndex = this.findPointIndex(distanceTraveled);
		if (pointIndex === undefined) return;

		const nextPointIndex = Math.min(pointIndex + 1, this.length - 1);

		const currentDistance = this.getPointDistanceTraveled(pointIndex);
		const nextDistance = this.getPointDistanceTraveled(nextPointIndex);
		if (
			currentDistance === undefined ||
			nextDistance === undefined ||
			Number.isNaN(currentDistance) ||
			Number.isNaN(nextDistance)
		) {
			return;
		}

		const currentLatitude = this.getPointLatitude(pointIndex);
		const currentLongitude = this.getPointLongitude(pointIndex);
		const nextLatitude = this.getPointLatitude(nextPointIndex);
		const nextLongitude = this.getPointLongitude(nextPointIndex);

		const pointRatio =
			nextDistance === currentDistance ? 0 : (distanceTraveled - currentDistance) / (nextDistance - currentDistance);

		// Au dernier point, aucun segment ne suit : le cap est celui du segment qui y mène.
		const bearingFromIndex = nextPointIndex === pointIndex ? Math.max(0, pointIndex - 1) : pointIndex;

		return {
			latitude: currentLatitude + (nextLatitude - currentLatitude) * pointRatio,
			longitude: currentLongitude + (nextLongitude - currentLongitude) * pointRatio,
			bearing: getDirection(
				this.getPointLongitude(bearingFromIndex),
				this.getPointLatitude(bearingFromIndex),
				nextLongitude,
				nextLatitude,
			),
		};
	}

	/**
	 * Point du tracé où stationne un véhicule à l'arrêt : celui de la distance curviligne de l'arrêt,
	 * à défaut la projection de l'arrêt sur le tracé.
	 *
	 * La distance curviligne est préférée parce qu'elle respecte l'ordre de desserte : là où le tracé
	 * repasse près de l'arrêt (boucle, terminus en raquette), la projection pourrait retenir l'autre
	 * passage. Elle n'est écartée que lorsqu'elle désigne un point éloigné de l'arrêt — distances
	 * relatives à un autre tracé, comme celles d'une déviation dont les arrêts n'ont pu être appariés.
	 *
	 * Retourne undefined pour un tracé vide.
	 */
	locateStop(stop: { latitude: number; longitude: number }, distanceTraveled: number | undefined) {
		if (distanceTraveled !== undefined) {
			const point = this.interpolateAt(distanceTraveled);
			if (
				point !== undefined &&
				getDistance(stop.latitude, stop.longitude, point.latitude, point.longitude) <= STOP_LOCATION_TOLERANCE_M
			) {
				return { ...point, distanceTraveled };
			}
		}

		const projection = this.projectPosition(stop.latitude, stop.longitude);
		if (projection === undefined) return;

		return {
			latitude: projection.latitude,
			longitude: projection.longitude,
			bearing: projection.bearing,
			distanceTraveled: projection.distanceTraveled,
		};
	}

	/**
	 * Projette une position sur le tracé : le point du tracé le plus proche d'elle, cherché sur les
	 * segments et non parmi les seuls sommets, et sa distance en mètres. Le cap et la distance
	 * curviligne sont ceux du tracé en ce point.
	 *
	 * Retourne undefined pour un tracé vide.
	 */
	projectPosition(latitude: number, longitude: number) {
		if (this.length === 0) return;
		if (this.length === 1) {
			const pointLatitude = this.getPointLatitude(0);
			const pointLongitude = this.getPointLongitude(0);
			return {
				latitude: pointLatitude,
				longitude: pointLongitude,
				distance: getDistance(latitude, longitude, pointLatitude, pointLongitude),
				bearing: undefined,
				distanceTraveled: this.getPointDistanceTraveled(0),
			};
		}

		// Projection équirectangulaire locale : la longitude est corrigée par cos(lat) pour que les
		// écarts restent comparables sur les deux axes autour de la position mesurée.
		const cosLat = Math.cos((latitude * Math.PI) / 180);
		const px = longitude * cosLat;
		const py = latitude;

		// Le segment le plus proche est choisi sur les écarts planaires, qui suffisent à les classer à
		// cette échelle ; la distance n'est mesurée qu'une fois, sur le vainqueur. Cette méthode est
		// appelée pour chaque point d'un tracé entier : un haversine par segment coûterait cent fois plus.
		let closestOffsetSquared = Number.POSITIVE_INFINITY;
		let closestLatitude = latitude;
		let closestLongitude = longitude;
		let closestSegmentIndex = 0;
		let closestRatio = 0;

		for (let i = 0; i < this.length - 1; i++) {
			const aLat = this.getPointLatitude(i);
			const aLon = this.getPointLongitude(i);
			const bLat = this.getPointLatitude(i + 1);
			const bLon = this.getPointLongitude(i + 1);

			const ax = aLon * cosLat;
			const ay = aLat;
			const dx = bLon * cosLat - ax;
			const dy = bLat - ay;
			const segmentLengthSquared = dx * dx + dy * dy;

			let t = segmentLengthSquared === 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / segmentLengthSquared;
			t = Math.max(0, Math.min(1, t));

			const offsetX = px - (ax + t * dx);
			const offsetY = py - (ay + t * dy);
			const offsetSquared = offsetX * offsetX + offsetY * offsetY;

			if (offsetSquared < closestOffsetSquared) {
				closestOffsetSquared = offsetSquared;
				closestLatitude = aLat + t * (bLat - aLat);
				closestLongitude = aLon + t * (bLon - aLon);
				closestSegmentIndex = i;
				closestRatio = t;
			}
		}

		const fromDistance = this.getPointDistanceTraveled(closestSegmentIndex);
		const toDistance = this.getPointDistanceTraveled(closestSegmentIndex + 1);

		return {
			latitude: closestLatitude,
			longitude: closestLongitude,
			distance: getDistance(latitude, longitude, closestLatitude, closestLongitude),
			bearing: getDirection(
				this.getPointLongitude(closestSegmentIndex),
				this.getPointLatitude(closestSegmentIndex),
				this.getPointLongitude(closestSegmentIndex + 1),
				this.getPointLatitude(closestSegmentIndex + 1),
			),
			// Absente lorsque le tracé n'a pas de distances curvilignes exploitables.
			distanceTraveled:
				fromDistance !== undefined && toDistance !== undefined && !Number.isNaN(fromDistance + toDistance)
					? fromDistance + closestRatio * (toDistance - fromDistance)
					: undefined,
		};
	}

	/** Distance en mètres entre la position donnée et le tracé. */
	distanceToPosition(latitude: number, longitude: number) {
		return this.projectPosition(latitude, longitude)?.distance ?? Number.POSITIVE_INFINITY;
	}

	/**
	 * Extrait la portion de tracé comprise entre deux positions, chacune ramenée au point du tracé
	 * qui lui est le plus proche.
	 *
	 * Le découpage est purement géométrique : `shape_dist_traveled` est absent de nombreux GTFS, et
	 * les distances curvilignes n'y sont alors pas exploitables.
	 *
	 * Retourne un tableau vide si les deux positions se projettent sur le même point, ou dans
	 * l'ordre inverse de celui du tracé.
	 */
	sliceBetweenPositions(from: { latitude: number; longitude: number }, to: { latitude: number; longitude: number }) {
		const fromIndex = this.findClosestPointIndex(from.latitude, from.longitude);
		const toIndex = this.findClosestPointIndex(to.latitude, to.longitude);
		if (toIndex <= fromIndex) return [];

		const points: [number, number][] = [];
		for (let i = fromIndex; i <= toIndex; i++) {
			points.push(this.getPoint(i));
		}
		return points;
	}

	/**
	 * Portion du tracé comprise entre deux distances curvilignes, sous la forme d'un nouveau tracé.
	 *
	 * Les distances des points sont reprises telles quelles, sans être ramenées à zéro : elles
	 * restent comparables à celles des arrêts et des positions calculées sur le tracé d'origine.
	 *
	 * @returns le tracé lui-même lorsque la portion le couvre déjà entièrement, ou qu'elle se
	 * réduirait à moins de deux points.
	 */
	sliceBetweenDistances(fromDistance: number, toDistance: number, id = this.id): Shape {
		let fromIndex = 0;
		while (fromIndex < this.length - 1 && (this.getPointDistanceTraveled(fromIndex) ?? 0) < fromDistance) {
			fromIndex += 1;
		}

		let toIndex = this.length - 1;
		while (toIndex > fromIndex && (this.getPointDistanceTraveled(toIndex) ?? 0) > toDistance) {
			toIndex -= 1;
		}

		if (fromIndex === 0 && toIndex === this.length - 1) return this;
		if (toIndex - fromIndex < 1) return this;

		return new Shape(
			id,
			this.points.slice(fromIndex * 3, (toIndex + 1) * 3),
			this.recalculatedDistances,
			this.approximateCoordinates,
		);
	}

	/** Les points du tracé, dans l'ordre, sans leurs distances curvilignes. */
	getPoints(): [number, number][] {
		const points: [number, number][] = new Array(this.length);
		for (let i = 0; i < this.length; i++) {
			points[i] = this.getPoint(i);
		}
		return points;
	}

	toPathJson(): string {
		const points = new Array<string>(this.length);
		for (let i = 0; i < this.length; i++) {
			const latitude = Math.round(this.getPointLatitude(i) * 1000000) / 1000000;
			const longitude = Math.round(this.getPointLongitude(i) * 1000000) / 1000000;
			const distanceTraveled = this.getPointDistanceTraveled(i);
			const distance = distanceTraveled ? toJsonNumber(Math.round(distanceTraveled * 10) / 10) : "null";
			points[i] = `[${toJsonNumber(latitude)},${toJsonNumber(longitude)},${distance}]`;
		}
		return `{"p":[${points.join(",")}]}`;
	}
}
