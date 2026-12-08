# Precision mouse automation

The controller revalidates an active Canvas core and stores the fresh viewport center and browser timestamp. Playwright moves the browser pointer to that center. The held-button press, 15 CSS-pixel move, and release go through Playwright’s Chromium input session. Chromium dispatches the same trusted mouse events without Playwright’s HTML drag-and-drop detection overhead. It then checks the candidate again and uses a separate browser click. The label moves independently of the streamed aircraft state. The test uses the annotation offset and allows up to 1 CSS pixel for browser coordinate quantization. Every successful trial below recorded offsets of exactly +15 and 0 CSS pixels.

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

During Phase 10 the delayed trial once measured 157.6 ms. The measured sequence spent 47.3 ms between pointer down and held movement. The installed Playwright Chromium driver inspects HTML drag-and-drop around a held `Mouse.move`, which the Canvas pointer controller does not need. Using Playwright’s Chromium input session for that gesture preserved native hit testing and trusted input. The next focused and clean runs passed all 16 trials with durations from 37.9 to 61.4 ms.

[Chromium tracking screenshot from the timed delayed trial](evidence/precision-tracking.png)
