// Check only the isolated web design. No APK, device or live readings are needed.
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const out = path.resolve(__dirname, "../build/previews");
const root = path.join(out, "instruments");
const inner = fs.readFileSync(path.join(root, "dashboard.html"), "utf8");
const wrapper = fs.readFileSync(path.join(root, "index.html"), "utf8");
const portable = path.join(out, "BMW-Screen-preview.html");
const escaped = inner.replaceAll("&", "&amp;").replaceAll('"', "&quot;").replaceAll("<", "&lt;");
fs.writeFileSync(portable, wrapper.replace('src="dashboard.html"', () => 'srcdoc="' + escaped + '"'));
(async () => {
  const browser = await chromium.launch({executablePath: process.env.CHROMIUM});
  try {
    const page = await browser.newPage({viewport: {width: 1440, height: 900}});
    const errors = [];
    page.on("pageerror", e => errors.push(e.message));
    await page.goto("http://127.0.0.1:8787/");
    const panel = page.frameLocator("iframe");
    const reading = id => panel.locator("#" + id + " .reading").textContent();
    assert.equal(await reading("speed"), "0");
    assert.equal(await reading("rpm"), "0,6");
    assert.deepEqual(await panel.locator("#rpm .scale").allTextContents(), ["0","1","2","3","4","5","6","7","8"]);
    assert.deepEqual(await panel.locator("#rpm .redline").allTextContents(), ["7", "8"]);
    assert.equal(await panel.locator("#rpm #redZone").isVisible(), true);
    assert.equal(await panel.locator("#speed .redline").count(), 0);
    assert.equal(await page.locator("#rpm").getAttribute("max"), "8000");
    assert.equal(await panel.locator("#fuel").textContent(), "24 л");
    assert.equal(await panel.locator("#speed .caption").textContent(), "");
    assert.ok(Math.abs(+await panel.locator("#fuelLevel").getAttribute("width") - 138*24/85) < .01);
    await page.screenshot({path: path.join(out, "web-review.png")});
    const choose = name => page.getByRole("button", {name, exact:true}).click();
    for(const gear of ["R","N","D"]){
      await choose(gear);
      assert.equal(await reading("speed"), "1");
      assert.equal(await panel.locator("#rpm g:has(rect[style*='visible']) text").textContent(), gear);
    }
    await page.locator("#speed").fill("99");
    await page.locator("#rpm").fill("2450");
    assert.equal(await reading("speed"), "99");
    assert.equal(await reading("rpm"), "2,5");
    await page.locator("#rpm").fill("7000");
    assert.equal(await reading("rpm"), "7,0");
    assert.equal(await panel.locator("#rpm .pointer").evaluate(el=>el.style.transform), "rotate(97.5deg)");
    await page.locator("#rpm").fill("8000");
    assert.equal(await reading("rpm"), "8,0");
    assert.equal(await panel.locator("#rpm #redZone").isVisible(), true);
    assert.equal(await panel.locator("#rpm .pointer").evaluate(el=>el.style.transform), "rotate(130deg)");
    await choose("P");
    assert.equal(await reading("speed"), "0");
    for(const litres of [0,85]){
      await page.locator("#fuel").fill(String(litres));
      assert.equal(await panel.locator("#fuel").textContent(), litres+" л");
      assert.equal(+await panel.locator("#fuelLevel").getAttribute("width"), litres ? 138 : 0);
    }
    await page.locator("#drive").click();
    await page.waitForTimeout(1250);
    assert.ok(Number(await reading("speed"))>0);
    await page.locator("#drive").click();
    await page.setViewportSize({width:390,height:844});
    await page.goto("file://" + portable);
    await page.waitForTimeout(200);
    assert.equal(await reading("rpm"), "0,6");
    await page.screenshot({path:path.join(out,"mobile-review.png")});
    await choose("D");
    assert.equal(await reading("speed"), "1");
    await page.setViewportSize({width:1920,height:720});
    await page.goto("http://127.0.0.1:8787/dashboard.html");
    await page.evaluate(()=>document.fonts.ready);
    await page.screenshot({path:path.join(out,"panel-review.png")});
    const reference = await browser.newPage();
    await reference.goto("file://" + path.resolve(__dirname, "../prototype/takt.html"));
    await reference.evaluate(() => { showScreen(1, false); return document.fonts.ready; });
    for (const [width, height] of [[1920,720], [1280,480]]) {
      for (const p of [page, reference]) await p.setViewportSize({width,height});
      for (const id of ["brake","belt","lights"]) {
        const bounds = p => p.locator("#" + id + " svg").boundingBox();
        const original = await bounds(reference), preview = await bounds(page);
        console.log(width, id, original.y, preview.y);
        for (const key of ["x","y","width","height"]) assert.ok(Math.abs(original[key]-preview[key]) < 1);
      }
    }
    assert.deepEqual(errors,[]);
    console.log("PASS: P/R/N/D, speed, RPM, fuel, demo, standalone HTML and browser rendering");
  } finally {await browser.close()}
})().catch(err=>{console.error(err);process.exitCode=1});
