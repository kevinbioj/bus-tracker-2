function updateCutoutSide() {
	const { angle } = screen.orientation;
	if (angle === 90) {
		document.documentElement.dataset.cutoutSide = "left";
	} else if (angle === 270) {
		document.documentElement.dataset.cutoutSide = "right";
	} else {
		delete document.documentElement.dataset.cutoutSide;
	}
}

if ("orientation" in screen) {
	updateCutoutSide();
	screen.orientation.addEventListener("change", updateCutoutSide);
}
