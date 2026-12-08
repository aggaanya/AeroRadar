# Six-minute demo

## 0:00–0:45 · Project and dashboard

Say that AeroRadar tests a fictional radar end to end. Show the loopback URL and the six-aircraft screen. Start the standalone instance beforehand with the following command and open the URL once Tomcat is listening.

```powershell
mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=9090"
```

## 0:45–1:30 · Real stream and manual tracking

Show the browser Network WebSocket messages for `/ws/radar`. Hover a marker, move its label, release, and click separately. Point out the gold ring, persisted Track details and confirmation event.

## 1:30–2:30 · Delay and Canvas pixels

Run the complete walkthrough.

```powershell
mvn "-Dtest=WebSocketInterceptionTest#demonstratesCompleteAeroRadarAssignment" test
```

While it runs, show the [seven-frame delay table](FIBONACCI_DELAY.md) and the evidence of the [gray snapshot](evidence/01-delayed-loading.png). Explain that each frame owns an independent deadline and that the detector observes the real pixel core and maps its centroid to a viewport point.

## 2:30–3:30 · Precision input

Open the [timed confirmation](evidence/02-pixel-confirmation.png) and the [browser event trace](PRECISION_MOUSE_AUTOMATION.md). Show that observed drag displacement is +15 CSS px on X and zero on Y. Subtract the pixel-validation time from the separate trusted click time and compare with the inclusive 30–100 ms range.

## 3:30–4:30 · Recovery

Show the resize and scroll fault and open [the recovery evidence](evidence/03-recovered-tracking.png). Explain the CLOSED → OPEN → HALF_OPEN → CLOSED transitions and why a newer paint proves the grid mapping has changed.

## 4:30–5:30 · Mathematical rejection

Show the [actual mutation](MATHEMATICAL_CORRUPTION_TESTING.md) and [structured error screenshot](evidence/04-structured-rejection.png). Explain that transport sequence 8 is consumed, while the last accepted aircraft stays at sequence 2 with its previous state. Show [the restored track](evidence/05-restored-track.png) after valid sequence 14.

## 5:30–6:00 · Results

Show the [final report](FINAL_TEST_REPORT.md) and the [requirement-to-test mapping](REQUIREMENTS_TRACEABILITY.md). Mention the observed scheduling sensitivity and explicit timing failure. Stop the standalone application with Ctrl+C.
