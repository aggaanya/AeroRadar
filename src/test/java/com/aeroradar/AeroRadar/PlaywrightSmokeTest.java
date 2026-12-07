package com.aeroradar.AeroRadar;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PlaywrightSmokeTest {

    @Test
    void rendersLocalHtmlAndExecutesJavaScriptInChromium() {
        Playwright.CreateOptions options = new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1"));
        try (Playwright playwright = Playwright.create(options);
             Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
             BrowserContext context = browser.newContext()) {
            Page page = context.newPage();
            page.setContent("""
                    <!doctype html>
                    <html lang="en">
                    <head><title>AeroRadar</title></head>
                    <body><h1>AeroRadar Test</h1></body>
                    </html>
                    """);

            assertThat(page).hasTitle("AeroRadar");
            Locator heading = page.locator("h1");
            assertThat(heading).isVisible();
            assertThat(heading).containsText("AeroRadar Test");

            Object headingText = page.evaluate("() => document.querySelector('h1').textContent");
            assertEquals("AeroRadar Test", headingText);
        }

        System.out.println("Playwright smoke test passed: headless Chromium rendered local HTML and executed JavaScript.");
    }
}
