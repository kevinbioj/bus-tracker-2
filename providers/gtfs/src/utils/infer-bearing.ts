import type { Shape } from "../model/shape.js";
import { getDirection } from "./get-direction.js";
import { getDistance } from "./get-distance.js";

export const MAX_SHAPE_OFFSET_M = 50;
export const MIN_MOVEMENT_M = 20;

export type BearingTrack = { latitude: number; longitude: number; bearing: number | undefined };

type Position = { latitude: number; longitude: number };

export function advanceBearingTrack(previous: BearingTrack | undefined, position: Position): BearingTrack {
	if (previous === undefined) return { latitude: position.latitude, longitude: position.longitude, bearing: undefined };

	const movement = getDistance(previous.latitude, previous.longitude, position.latitude, position.longitude);
	if (movement < MIN_MOVEMENT_M) return previous;

	return {
		latitude: position.latitude,
		longitude: position.longitude,
		bearing: getDirection(previous.longitude, previous.latitude, position.longitude, position.latitude),
	};
}

export function inferBearing(position: Position, shape: Shape | undefined, track: BearingTrack | undefined) {
	if (shape !== undefined) {
		const projection = shape.projectPosition(position.latitude, position.longitude);
		if (projection?.bearing !== undefined && projection.distance <= MAX_SHAPE_OFFSET_M) return projection.bearing;
	}

	return track?.bearing;
}
