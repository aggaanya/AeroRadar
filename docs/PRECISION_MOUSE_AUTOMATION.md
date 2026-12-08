# Precision mouse automation

The controller revalidates an active Canvas core and stores the fresh viewport center and browser timestamp. Playwright moves the physical browser pointer to that center, presses the left button, moves exactly 15 CSS pixels right, and releases. It then checks the candidate again and uses a separate browser click. The label moves independently of the streamed aircraft state. The test uses the annotation offset and allows up to 1 CSS pixel for browser coordinate quantization. Every successful trial below recorded offsets of exactly +15 and 0 CSS pixels.

The authoritative interval is browser `performance.now()` at the trusted confirmation diagnostic minus the first successful pre-hover pixel validation. Before the separate click, an animation-frame deadline gate enforces the 30 ms minimum. Tests reject times above 100 ms and preserve failed attempts with their evidence. The clock starts after reading the pixels. No Java timing value is subtracted from a browser time.

## Real event trace from the first trial

| Event | Browser time (ms) |
| --- | ---: |
| Fresh pixel validation | 2360.8 |
| Trusted hover | 2380.0 |
| Trusted drag down | 2390.5 |
| Trusted displacement to +15 px | 2412.2 |
| Trusted release and annotation movement | 2423.4 |
| Separate trusted click down | 2434.2 |
| Trusted confirmation diagnostic | 2434.5 |

The eight-trial clean run recorded 73.7, 46.9, 57.0, 43.5, 53.4, 46.2, 47.3 and 59.7 ms. Eight of eight passed with zero timing or interaction failures. The minimum was 43.5 ms, median 50.35 ms and maximum 73.7 ms. A focused run captured a cold-input timing violation at 121.2 ms. The other seven attempts measured 48.8, 35.7, 37.0, 33.4, 40.5, 43.4 and 35.9 ms. The failed trace showed 33.7 ms from validation to hover, and 95.7 ms to drag release. The test then initialized the pointer at a neutral viewport point before fresh validation and reran all eight trials with the same strict acceptance. The follow-up focused run recorded 74.1, 42.2, 65.3, 42.8, 45.6, 40.2, 47.6 and 70.1 ms.

The follow-up clean run measured 43.0, 40.3, 47.2, 56.2, 40.2, 39.3, 60.0 and 39.2 ms. All 16 post-change attempts met the strict window. The combined minimum, median and maximum were 39.2, 44.3 and 74.1 ms.

The first run during development recorded a valid 89.9 ms click, then stopped on an assertion that expected an unpadded heading. The full run after correcting the expectation checked delayed delivery, resized layouts, persistent selection after leaving the Canvas, and a later update for the confirmed aircraft.

[Chromium tracking screenshot from the timed delayed trial](evidence/precision-tracking.png)
