# Browser evidence

All images are PNG screenshots from Chromium against the real loopback dashboard. The first five numbered files come from `WebSocketInterceptionTest.demonstratesCompleteAeroRadarAssignment`. The test writes fresh captures to `target/assignment-evidence`.

| Image | What it shows |
| --- | --- |
| [01-delayed-loading](01-delayed-loading.png) | Six genuine gray loading markers after the delayed snapshot. |
| [02-pixel-confirmation](02-pixel-confirmation.png) | The first active core and trusted timed confirmation, with the gold tracking ring. |
| [03-recovered-tracking](03-recovered-tracking.png) | Confirmed aircraft after a resized and scrolled Canvas and a fresh recovery probe. |
| [04-structured-rejection](04-structured-rejection.png) | Error-red AR-01, the retained altitude and accepted sequence, and the structured event log. |
| [05-restored-track](05-restored-track.png) | Normal active track after valid sequence 14. |
| [Pixel detection](pixel-detection.png) | The delayed first active core captured at 2× DPR. |
| [Precision tracking](precision-tracking.png) | The original timed tracking trial with an active confirmed aircraft. |
| [Tracking recovery](tracking-recovery.png) | The focused resize and scroll recovery scenario. |
| [Mathematical rejection](mathematical-rejection.png) | The focused fractional fault after real Fibonacci delay. |
| [Standalone hover](standalone-hover.png) | The standalone live dashboard responding to real mouse hover. |

The earlier standalone captures show the [initial snapshot](../screenshots/01-loading.png), [six active aircraft](../screenshots/02-active.png), [tracking](../screenshots/03-tracking.png), [annotation drag](../screenshots/04-annotation-drag.png) and [responsive layout](../screenshots/05-responsive.png).

```powershell
mvn "-Dtest=WebSocketInterceptionTest#demonstratesCompleteAeroRadarAssignment" test
```

See the [final report](../FINAL_TEST_REPORT.md) for measured event timings and the [test plan](../TEST_CASES.md) for focused coverage.
