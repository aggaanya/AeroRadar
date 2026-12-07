# AeroRadar environment setup

This guide covers the Java build, Spring Boot context, simulation, streaming tests and local Chromium runtime.

## Technology stack

| Component | Project version or setting |
| --- | --- |
| Java | Release 21 for application and test compilation. Verification JDK is Oracle Java 25.0.4 LTS. |
| Maven | System Maven 3.9.16 |
| Spring Boot | 3.5.0 with Spring Web, embedded Tomcat and Spring WebSocket |
| Test runner | JUnit Jupiter 5.12.2 through Maven Surefire 3.5.3 |
| Browser tests | Playwright Java 1.52.0 with Chromium 136.0.7103.25 and its headless shell |
| Development environment | Windows 11 and IntelliJ IDEA |

## Configure Java and Maven

1. Install JDK 21 or the verified JDK 25.0.4. Set `JAVA_HOME` to the installation directory and add its `bin` directory and the Maven `bin` directory to `PATH`.
2. Open a new PowerShell window in the folder that contains `pom.xml`. Confirm that Maven uses the intended JDK.

   ```powershell
   $env:JAVA_HOME
   java -version
   mvn -version
   ```

3. In IntelliJ IDEA, open `pom.xml` as a Maven project. Set the project SDK and Maven runner JRE to the intended JDK. The POM sets the compilation release to 21.
4. Resolve dependencies and install the Playwright browsers with system Maven.

   ```powershell
   mvn dependency:resolve
   mvn exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.classpathScope=test" "-Dexec.args=install chromium"
   ```

The Chromium installer prepares the browser, Chromium headless shell and platform helpers such as FFmpeg and Winldd on Windows. Initial Maven and browser downloads require network access. The smoke tests use local resources once the dependencies and browsers are available.

## Run the smoke tests

```powershell
mvn "-Dtest=PlaywrightSmokeTest" test
mvn "-Dtest=AeroRadarApplicationTests" test
mvn clean test
```

`PlaywrightSmokeTest` uses the installed headless Chromium with automatic browser downloads disabled. It loads inline HTML, checks the title and visible heading, and evaluates JavaScript in the page. The browser context closes its page, and try-with-resources closes the context, browser, and Playwright in reverse order.

`AeroRadarApplicationTests` verifies that the Spring application context loads.

Run the five Phase 2 backend test classes independently with `mvn "-Dtest=Aircraft*Test,SimulationConfigurationTest" test`.

## Start and stop the application

```powershell
mvn spring-boot:run
```

Wait for the `Tomcat started` and `Started AeroRadarApplication` log lines. The server binds to `127.0.0.1` on an OS-assigned port by default. Read the port from the log and open `http://127.0.0.1:<port>/` in the browser. For direct streaming checks, connect a local WebSocket client to `/ws/radar`. Press **Ctrl+C** in the same console to initiate shutdown and wait for the process to exit.

## Troubleshooting

| Symptom | Action |
| --- | --- |
| Maven uses a different JDK or reports an unsupported release | Check `mvn -version` and `JAVA_HOME` in a fresh terminal. Point `JAVA_HOME` to the JDK installation root. |
| `mvnw.cmd` fails with a Guice initialization error | Run the commands with system `mvn` 3.9.16. |
| Playwright cannot find Chromium | Run the Chromium installation command with the same Windows account and `PLAYWRIGHT_BROWSERS_PATH` setting as the tests. A redirected `LOCALAPPDATA` can change the default browser cache location. |
| `Unable to establish loopback connection` or `Permission denied: connect` | Run local server checks from a Windows session that permits loopback connections. |
| Startup fails on a manually selected port | Remove the `server.port` override to use an OS-assigned port, or choose a free port. |
| A dependency or plugin download fails | Check Maven Central access and any required Maven proxy or mirror settings. |

## Phase 2 regression baseline

The Phase 2 clean build passed 66 tests on December 7, 2026, with zero failures, errors or skipped tests. The application and tests compiled with release 21. See the [test plan](TEST_CASES.md) for the simulation coverage.

## Phase 1 cleanup verification

On December 7, 2026, `mvn clean test` passed after the cleanup with JDK 25.0.4, Maven 3.9.16, and Java release 21 compilation.

| Test class | Tests | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| `AeroRadarApplicationTests` | 1 | 0 | 0 | 0 |
| `PlaywrightSmokeTest` | 1 | 0 | 0 | 0 |
| **Total** | **2** | **0** | **0** | **0** |

Mockito and Byte Buddy still emit Java 25 warnings about dynamic agent loading and limited class-data sharing. The context test passes with the existing configuration. See the Surefire text and XML reports in `target/surefire-reports` after running the suite.

## Historical Phase 0 verification

The original Phase 0 run included a temporary REST Assured health check. Q1 cleanup removed that test, its endpoint configuration, and its dependency. The commands and counts below record the original run.

Verified on December 7, 2026 with JDK 25.0.4 and system Maven 3.9.16. The clean build compiled the application and tests with `javac --release 21`. The resolved test classpath included Spring Web, Spring WebSocket, JUnit Jupiter, Playwright, and REST Assured.

| Command | Tests | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| `mvn "-Dtest=PlaywrightSmokeTest" test` | 1 | 0 | 0 | 0 |
| `mvn "-Dtest=RestAssuredSmokeTest" test` | 1 | 0 | 0 | 0 |
| `mvn clean test` | 3 | 0 | 0 | 0 |

A repeat Playwright run with `DEBUG=pw:browser` passed. The Chromium process exited with code 0, and Playwright reported that it finished cleaning up the temporary directories.

`mvn spring-boot:run` started Tomcat on an OS-assigned loopback port because port `8080` was occupied. The standalone app returned HTTP 404 for `/test/health`, confirming the endpoint is scoped to the REST smoke test. Spring Boot logged `Graceful shutdown complete`, and Maven exited with code 0.
