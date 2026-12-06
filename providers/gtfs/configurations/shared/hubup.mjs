export const detachHubupServiceTrips = (vehicle) => {
	if (/(?:DM|MISC|\d{6})-.+/.test(vehicle.trip?.routeId)) {
		vehicle.trip = undefined;
	}

	return vehicle;
};
