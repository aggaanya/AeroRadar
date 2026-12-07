# Canvas pixel detection

The Playwright page loads a test-only sampler. The production renderer emits a paint event after drawing. The sampler reads the last painted Canvas on an animation frame with `getImageData()`. It matches the actual renderer's loading RGB (156, 163, 175) and active RGB (55, 229, 138) with a per-channel tolerance of 14 and alpha of at least 240. The renderer paints marker cores with a CSS radius of five pixels. Four-connected components use pixel-center centroids, area and diameter to reject specks, annotation strokes and merged cores. Grid lines, stale amber and error red are outside the color bands.

A newly green component must be near a disappeared gray core in the same stream and backing geometry. Nearby prior green components are excluded. More than one plausible match, excessive movement or changed geometry is a reason to wait for another valid transition. The association limit is 22 CSS pixels between sampled paints. Dense overlapping markers are an intentional failure case.

Backing-store centroids are divided by the measured backing-to-CSS ratios. Adding the current Canvas rectangle origin gives viewport coordinates, including scrolling. For logical coordinates the detector subtracts the fitted grid offsets and divides by the uniform fit scale. The detector reads fresh geometry and samples a small region again when asked to revalidate. It rejects stale or missing targets and backing-size changes. A viewport position must hit the visible Canvas surface.

## Chromium evidence

The test used a real delayed snapshot and update, a 2× device scale and a scrolled dashboard. The DOM and incoming message coordinates were used only for assertions after selecting a target from pixels. In a measured run the gray core's backing centroid was (254.50, 254.43) and the green core's was (263.75, 254.51). The green position mapped to logical (124.36, 120.03). The streamed reference was (124.40, 120.00). The green paint was sequence 2. Tests also scroll a further 30 CSS pixels, resize the Canvas, and verify stale, hidden and removed targets are rejected.

[Chromium screenshot of the delayed first active core](evidence/pixel-detection.png)
