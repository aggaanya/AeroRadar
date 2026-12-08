# Deploy AeroRadar on Vercel and Render

A single GitHub repository contains the Spring Boot backend and the canonical HTML, CSS, and JavaScript. Vercel publishes the static dashboard. The browser requests configuration over HTTPS and opens WSS directly to Render. Render terminates public TLS and forwards traffic to the Spring Boot HTTP port.

```mermaid
flowchart LR
    Git["One GitHub repository"] --> Vercel["Vercel static build"]
    Git --> Render["Render Java 21 container"]
    Vercel -->|"HTML, CSS and JS"| Browser["Browser"]
    Browser -->|"HTTPS /api/radar/config and WSS /ws/radar"| Render
```

## Live production deployment

| Service | URL |
| --- | --- |
| Vercel frontend | [Radar dashboard](https://aeroradarfront.vercel.app) |
| Render backend | [Spring Boot service](https://aeroradar.onrender.com) |
| Backend health check | [Health endpoint](https://aeroradar.onrender.com/health) |
| Radar configuration API | [Configuration endpoint](https://aeroradar.onrender.com/api/radar/config) |

| Platform | Environment variable | Production value |
| --- | --- | --- |
| Vercel | `RADAR_BACKEND_URL` | `https://aeroradar.onrender.com` |
| Render | `FRONTEND_ORIGIN` | `https://aeroradarfront.vercel.app` |
| Render | `SPRING_PROFILES_ACTIVE` | `production` |

Use production origin URLs without trailing slashes. The dashboard loads its configuration from Render over HTTPS and opens the aircraft stream at `wss://aeroradar.onrender.com/ws/radar`.

The live smoke check returned HTTP 200 for the dashboard, backend, health check, and configuration API. The accepted WSS connection returned a snapshot of six aircraft. The checklist below covers further browser interaction checks.

## Repository layout

| Path | Purpose |
| --- | --- |
| `src/main/resources/static/` | Canonical browser assets, also available from Spring Boot for local development |
| `src/main/java/` | Simulation, read-only WebSocket endpoint, and deployment-specific HTTP and origin policy |
| `src/main/resources/application-production.yaml` | Production binding, reverse-proxy headers, and graceful shutdown |
| `src/test/` | Assignment automation, origin checks, and separate-origin Chromium verification |
| `scripts/build-vercel.mjs`, `vercel.json` | Copy the canonical assets to `target/vercel` and generate the public endpoint module |
| `Dockerfile`, `.dockerignore`, `render.yaml` | Java 21 image and optional Render Blueprint |

## Phase 12 audit and local verification

The pre-change suite passed 120 tests. The frontend previously derived both API and WebSocket destinations from its page origin. The backend bound to loopback and restricted WebSocket handshakes to it. The deployment adds separate production settings for both boundaries and retains the default loopback workflow.

| Q1 check | Evidence |
| --- | --- |
| Synchronization and target detection | The automation uses paint and deadline conditions, without fixed Playwright waits. The detector samples Canvas RGBA pixels on animation frames. Geometry maps pixel centroids into viewport coordinates. |
| Fibonacci delivery | The per-connection delay policy still caps at 8 seconds. The real Chromium assignment demonstration uses the original route and delay queue. |
| Trusted input and timing | The final clean suite confirmed all eight 15 px trials in 38.5–55.1 ms. The live integrated demonstration measured 47.7 ms for initial confirmation and 44.1 ms for the recovery probe. |
| Independent stale and repaint handling | One new test ages a detected sample without resizing and verifies successful recovery using a newer paint. The separate repaint-lag assertion reports that a newer paint is required while the paint is withheld. |
| Mathematical corruption | The assignment suite continues to mutate intercepted WebSocket frames, check structured rejection, preserve accepted values, and process a subsequent valid update. |

The final Maven suite passed 124 tests with zero failures, errors, or skips in 1 minute 51 seconds. The standalone assignment test passed in 36.293 seconds of Maven time. An earlier focused attempt rejected an expired pixel sample. I moved the demonstration's pointer setup before detection and kept all freshness and timing assertions.

The production tests used two separate local origins and a temporary certificate. They verified exact-origin REST and WebSocket behavior, six aircraft, movement, hover, drag, tracking and reconnection. The packaged JAR honored its environment-supplied port, bound to all interfaces, exposed health and configuration, and shut down with zero sessions. The Node build copied 12 canonical assets byte-for-byte, generated a deterministic endpoint module, and rejected an insecure HTTP origin. The Docker build and smoke test passed with Temurin 21, UID 10001, an overridden internal port, healthy HTTP endpoints, and graceful shutdown with zero sessions. The first build hit an interrupted base-image transfer and succeeded after pulling that image directly. Use the public verification checklist for changes to the live deployment.

## Local development

Run the supplied Maven commands in PowerShell. The default profile binds to loopback. Open the port printed in the Tomcat log.

```powershell
mvn spring-boot:run
mvn clean test
mvn "-Dtest=WebSocketInterceptionTest#demonstratesCompleteAeroRadarAssignment" test
mvn "-Dtest=ProductionDeploymentTest" test
```

The checked-in `js/runtime-config.js` selects the page's own origin. Both the configuration API and radar stream use the same Spring Boot instance. The existing configuration document and loopback assignment commands work with the default profile.

## Prepare the GitHub repository

Create an empty GitHub repository under your account and choose its visibility. Review the local branch and set `origin` once. Substitute your actual GitHub owner and repository name.

```powershell
git status --short --branch
git remote -v
git remote add origin https://github.com/YOUR_GITHUB_OWNER/AeroRadar.git
git push -u origin main
```

If `origin` already exists and points to the intended repository, skip `git remote add`. If you intend to change an existing remote, use `git remote set-url origin https://github.com/YOUR_GITHUB_OWNER/AeroRadar.git` before the push.

## Deployment order

1. Push the verified commit to the single GitHub repository.
2. Create a Render Docker Web Service from that repository or apply the optional root Blueprint. Set its authorized origin to the intended Vercel production URL. If Vercel has not assigned the domain yet, use the reserved placeholder `https://pending.example.invalid` to start Render while keeping the browser allowlist closed.
3. Wait for Render to report healthy, then copy the actual `https://...onrender.com` service origin. Verify its public `/health` endpoint.
4. Import the same GitHub repository in Vercel. Configure the static build and set `RADAR_BACKEND_URL` to the Render origin before building.
5. Copy the stable Vercel production origin from Project → Domains. Replace Render's `FRONTEND_ORIGIN` with that exact value and deploy the new environment settings. Load the production URL after Render is healthy.
6. Run the production verification checklist below. Keep the frontend and backend URLs with the submission so reviewers can reproduce the deployed demo.

## Render dashboard settings

| Setting | Value |
| --- | --- |
| Service type | Web Service |
| Source | Existing GitHub repository, branch `main` |
| Runtime | Docker |
| Root directory | Repository root, leave the optional field blank |
| Dockerfile path | `./Dockerfile` |
| Docker build context | `.` |
| Docker command | Leave blank to use the image entrypoint |
| Instance type | Free |
| Health check path | `/health` |
| Auto-deploy | Off for manual releases, also set in the Blueprint |
| `FRONTEND_ORIGIN` | `https://aeroradarfront.vercel.app` |
| `PORT` | Render supplies `10000` by default. Spring reads the supplied value. |
| `SPRING_PROFILES_ACTIVE` | `production` is set in the image. Keep that profile active. |

The build stage downloads Maven dependencies and creates the executable JAR with Java 21. The runtime stage copies only that JAR into a Java 21 runtime image and starts it as UID and GID 10001. The production profile binds to `0.0.0.0`, supports native reverse-proxy headers, and exposes `GET /health`. Browser automation and browser installations stay out of the runtime image. [Render Web Services](https://render.com/docs/web-services) · [Health Checks](https://render.com/docs/health-checks)

## Vercel dashboard settings

| Setting | Value |
| --- | --- |
| Git repository and branch | Same repository, production branch `main` |
| Framework preset | Other |
| Root directory | `.` |
| Node.js version | 24.x |
| Install command | Empty, explicitly skipped by `vercel.json` |
| Build command | `node scripts/build-vercel.mjs` |
| Output directory | `target/vercel` |
| `RADAR_BACKEND_URL` | Production environment, `https://aeroradar.onrender.com` |

Vercel provides the setting to Node during the build. The script copies the canonical assets and writes one public origin to `target/vercel/js/runtime-config.js`. Keep credentials out of this value. An origin change requires a new frontend build. The dashboard derives WSS from the same HTTPS origin. [Vercel build settings](https://vercel.com/docs/builds/configure-a-build) · [Environment variables](https://vercel.com/docs/environment-variables) · [Render WebSockets](https://render.com/docs/websocket)

To check the generated files locally, use the production origin. The build writes it into the static artifact.

```powershell
$env:RADAR_BACKEND_URL = "https://aeroradar.onrender.com"
node scripts/build-vercel.mjs
Get-Content target/vercel/js/runtime-config.js
Remove-Item Env:RADAR_BACKEND_URL
```

## Origin policy

Production CORS allows GET requests to `/api/radar/config` from the exact configured HTTPS frontend origin with credentials disabled. The WebSocket handshake separately requires exactly that Origin header. It rejects missing or unexpected origins. Specify scheme, host, and an explicit non-default port if needed. Leave off the trailing slash, path, query, and fragment. Preview URLs are distinct origins and require their own deployment configuration if used. Keep the stable production URL in the production allowlist.

## Local container smoke test

```powershell
docker build --tag aeroradar:local .
docker run --rm -p 127.0.0.1:10000:10000 -e FRONTEND_ORIGIN=https://pending.example.invalid aeroradar:local
```

In a second terminal, request `http://127.0.0.1:10000/health` and `http://127.0.0.1:10000/api/radar/config`. Stop the container with Ctrl+C and check the shutdown log. The single permitted origin is intended for the separately hosted dashboard. Use the default Spring profile for local same-origin dashboard work.

## Public verification checklist

- Request the public Render `/health` and check for HTTP 200 with `{"status":"UP"}`.
- Open the stable Vercel production URL. In the Network panel, look for `https://<render-service>/api/radar/config` and `wss://<render-service>/ws/radar`. Check HTTP 200 and WebSocket upgrade 101.
- Check that six gray aircraft become green, positions update, hover shows details, dragging moves an annotation, and a separate click confirms tracking.
- Interrupt the stream and restore it. Check for a new snapshot and subsequent movement. Inspect the browser console and Render logs.
- Send a request with an unrelated Origin and verify an HTTP 403 from the configuration endpoint. Confirm an unrelated browser origin cannot upgrade to WebSocket.
- Record the public URLs, test date, and successful results after completing the checks. The local certificate-based integration tests establish HTTPS and WSS behavior in the test environment.

## Free-tier limits and troubleshooting

Render Free web services can sleep after 15 minutes without inbound traffic. After inactivity, a cold start may take 50 seconds or longer. Open the Render health URL before a scheduled demo and reload the Vercel page once the backend responds. Render also applies workspace quotas to instance time, bandwidth, and builds. Vercel Hobby is intended for personal, non-commercial projects and has usage limits. Check your account's applicable terms and usage before publishing. [Render Free limits](https://render.com/docs/free) · [Vercel Hobby](https://vercel.com/docs/plans/hobby)

| Symptom | Check |
| --- | --- |
| Render startup or health probe fails | Check the Docker build and that the active production profile received a valid `FRONTEND_ORIGIN`. Confirm the application bound to Render's `PORT`. |
| Vercel build fails on the endpoint setting | Use the complete canonical HTTPS origin, including scheme, without a trailing slash or path. Set it for Production and redeploy. |
| Dashboard displays configuration unavailable | Check for a sleeping Render service, an incorrect generated origin, or an origin mismatch. Compare the browser's address bar origin, Render's setting, and the actual configuration request URL. |
| REST works but the WebSocket upgrade fails | Confirm the request goes directly to Render over WSS and sends the exact allowed Origin. Check for Render lifecycle events or exhausted browser reconnection attempts. |
| A preview or alternate custom domain fails | Open the configured production domain. Update the exact allowed origin and redeploy Render if the stable domain changes. |

## Rollback

1. Record the current Git commit, frontend deployment, backend deployment, and both origin settings.
2. On Render, roll back to the last known compatible deployment, or manually deploy the selected prior commit if the rollback is unavailable. Confirm health and verify its current origin settings.
3. On Vercel, promote the previous compatible deployment to production or redeploy its commit with the matching Render backend origin. Confirm which alias is active.
4. Repeat the public verification checklist and record the rollback outcome. A backend restart resets the in-memory simulation and clients reconnect for a fresh snapshot.
