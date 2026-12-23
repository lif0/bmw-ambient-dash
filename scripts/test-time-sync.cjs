// Run with Node and Playwright after building the APK. Set CHROMIUM to use a local browser.
const assert = require("node:assert/strict");
const { execFileSync } = require("node:child_process");
const { chromium } = require("playwright");
const path = require("node:path");

async function checkSwipes(page) {
  const cdp = await page.context().newCDPSession(page);
  const touch = (type, x, y) => cdp.send("Input.dispatchTouchEvent", {
    type, touchPoints: type === "touchEnd" || type === "touchCancel" ? [] : [{ x, y }],
  });
  async function swipe(x, start, end, cancel = false) {
    await touch("touchStart", x, start);
    await touch("touchMove", x, (start + end) / 2);
    await touch("touchMove", x, end);
    await touch(cancel ? "touchCancel" : "touchEnd");
    await page.waitForTimeout(300);
  }
  for (const x of [320, 960]) {
    await swipe(x, 40, 350);
    await swipe(x, 70, 400);
    await swipe(x, 220, 250);
    await swipe(x, 220, 360, true);
  }
  const selections = () => page.evaluate(() => window.changes);
  assert.deepEqual(await selections(), []);
  assert.equal(await page.evaluate(() => window.closedCount), 1);
  await swipe(320, 320, 140);
  await swipe(960, 160, 340);
  assert.deepEqual(await selections(), [["timeDeck", 2], ["dateDeck", 0]]);
  await page.touchscreen.tap(960, 240);
  assert.equal(await page.evaluate(() => window.closedCount), 2);
}

async function checkInstruments(page) {
  const cdp = await page.context().newCDPSession(page);
  const swipe = async (x, y, end, cancel = false) => {
    for (const [type, position] of [["touchStart", x], ["touchMove", (x + end) / 2], ["touchMove", end]]) {
      await cdp.send("Input.dispatchTouchEvent", { type, touchPoints: [{ x: position, y }] });
    }
    await cdp.send("Input.dispatchTouchEvent", { type: cancel ? "touchCancel" : "touchEnd", touchPoints: [] });
    await page.waitForTimeout(330);
  };
  await page.evaluate(() => {
    window.changes = [];
    window.BMWScreen.vehicleData = () => JSON.stringify(window.sample || {});
  });
  await swipe(1100, 250, 260);
  await swipe(1100, 415, 1050);
  await swipe(1100, 415, 260, true);
  assert.deepEqual(await page.evaluate(() => window.changes), []);
  await swipe(1100, 415, 260);
  assert.equal(await page.locator("#widgets").isVisible(), false);
  assert.equal(await page.locator("#speed .reading").textContent(), "—");
  assert.equal(await page.locator("#feedStatus").textContent(), "");
  await page.evaluate(() => {
    window.sample = {
      gear: "D", gauges: {speed: 85, rpm: 2150, fuel: "27", range: "218km", temperature: "-2.5℃"},
      age: 0, switches: {brake: false, belt: true, lights: true},
    };
  });
  await page.waitForFunction(() => document.querySelector("#speed .reading").textContent === "85");
  assert.equal(await page.locator("#rpm .reading").textContent(), "2,2");
  assert.equal(await page.locator("#rpm .unit").textContent(), "1/min x 1000");
  assert.deepEqual(await page.locator("#rpm .redline").allTextContents(), ["7", "8"]);
  assert.equal(await page.locator("#redZone").isVisible(), true);
  assert.equal(await page.locator("#fuel").textContent(), "27 л");
  assert.ok(Math.abs(+await page.locator("#fuelLevel").getAttribute("width") - 138 * 27 / 85) < .01);
  assert.equal(await page.locator("#economy").count(), 0);
  const selectedGear = page.locator("#rpm g:has(rect[style*='visible']) text");
  assert.equal(await selectedGear.textContent(), "D");
  assert.equal(await page.locator("#temperature").textContent(), "-2,5 °C");
  assert.equal(await page.locator("#brake").getAttribute("data-state"), "off");
  assert.equal(await page.locator("#belt").getAttribute("data-state"), "on");
  assert.equal(await page.locator("#lights .rays").isVisible(), true);
  assert.equal((await page.locator(".signals").innerText()).trim(), "");
  await page.waitForTimeout(200);
  await page.screenshot({path: "build/panel-test.png"});
  // The GT6 may send only the gear change, retaining its last speed sample.
  await page.evaluate(() => { window.sample.gauges.speed = 2; });
  await page.waitForFunction(() => document.querySelector("#speed .reading").textContent === "2");
  await page.evaluate(() => { window.sample.gear = "P"; });
  await page.waitForFunction(() => document.querySelector("#speed .reading").textContent === "0");
  assert.equal(await selectedGear.textContent(), "P");
  assert.equal(await page.locator("#speed .pointer").evaluate(el => el.style.transform), "rotate(-130deg)");
  await page.evaluate(() => { window.sample.gear = "D"; });
  await page.waitForFunction(() => document.querySelector("#speed .reading").textContent === "2");
  assert.equal(await selectedGear.textContent(), "D");
  await page.evaluate(() => {
    window.sample.gauges.speed = 1;
    window.sample.gear = "P";
    window.sample.switches = {brake: true, belt: false, lights: false};
  });
  await page.waitForFunction(() => document.querySelector("#speed .reading").textContent === "0");
  assert.equal(await selectedGear.textContent(), "P");
  assert.equal(await page.locator("#brake").getAttribute("data-state"), "on");
  assert.equal(await page.locator("#brake").evaluate(el => getComputedStyle(el).color), "rgb(140, 226, 164)");
  assert.ok((await page.locator("#brake svg").boundingBox()).width < 30);
  assert.equal(await page.locator("#belt .loose").isVisible(), true);
  assert.equal(await page.locator("#lights .rays").isVisible(), false);
  await page.evaluate(() => { window.sample.age = 46; window.sample.doorOpen = true; });
  await page.waitForFunction(() => document.querySelector("#rpm .caption").textContent === "46 с назад");
  assert.equal(await page.locator("#rpm .reading").textContent(), "2,2");
  assert.equal(await page.locator("#feedStatus").textContent(), "");
  assert.equal(await page.locator("#carSignal").getAttribute("aria-label"), "Открыта дверь");
  assert.equal(await page.locator("#carSignal.unspecified").count(), 1);
  await page.evaluate(() => { window.sample.age = 150; });
  await page.waitForFunction(() => document.querySelector("#rpm .caption").textContent === "2 мин назад");
  assert.equal(await page.locator("#speed .reading").textContent(), "0");
  await page.evaluate(() => { window.sample = { ...window.sample, age: 0, gauges: { ...window.sample.gauges, rpm: 830 }, doorOpen: false }; });
  await page.waitForFunction(() => document.querySelector("#rpm .reading").textContent === "0,83");
  for (const gear of ["R", "N", null]) {
    await page.evaluate(value => { window.sample.gear = value; }, gear);
    await page.waitForFunction(value =>
      (document.querySelector("#rpm g:has(rect[style*='visible']) text")?.textContent ?? null) === value, gear);
    assert.equal(await page.locator("#speed .reading").textContent(), "1");
  }
  assert.equal(await page.locator("#rpm").getAttribute("class"), "gauge");
  for (const [rpm, expected] of [
    [0, "0,00"], [601, "0,60"], [644, "0,64"], [645, "0,65"], [649, "0,65"], [650, "0,65"],
    [655, "0,66"], [699, "0,70"], [994, "0,99"], [995, "1,0"], [999, "1,0"], [1000, "1,0"],
    [1049, "1,0"], [1050, "1,1"], [1149, "1,1"], [2150, "2,2"], [8000, "8,0"],
  ]) {
    const reading = await page.evaluate(value => {
      displayVehicle({ ...window.sample, gauges: { ...window.sample.gauges, rpm: value } });
      return document.querySelector("#rpm .reading").textContent;
    }, rpm);
    assert.equal(reading, expected, "rpm = " + rpm);
  }
  assert.equal(await page.locator("#feedStatus").textContent(), "");
  assert.equal(await page.locator("#range").textContent(), "218 км");
  await swipe(240, 415, 1050);
  assert.deepEqual(await page.evaluate(() => window.changes), [["screen", 1], ["screen", 0]]);
  assert.equal(await page.evaluate(() => window.closedCount), 2);
  assert.equal(await page.locator("#elapsed").isVisible(), true);
  await page.evaluate(() => {
    sessionStorage.setItem("browser", "true");
    localStorage.setItem("takt-preview-v1", JSON.stringify({timeDeck: 1, dateDeck: 0, screen: 1}));
  });
  await page.reload();
  assert.equal(await page.locator("#instruments").isVisible(), true);
  await swipe(240, 415, 1050);
  await page.screenshot({path: "build/clock-test.png"});
  assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem("takt-preview-v1")).screen), 1);
  await page.waitForFunction(() => JSON.parse(localStorage.getItem("takt-preview-v1")).screen === 0);
}

async function checkSpeed(browser, html) {
  const page = await browser.newPage({viewport: {width: 1920, height: 720}});
  await page.clock.install();
  await page.setContent(html.toString());
  await page.clock.pauseAt(new Date(Date.now() + 2000));
  await page.evaluate(() => {
    window.BMWScreen = {vehicleData: () => JSON.stringify(window.sample), leavePanel() {}, hijriDate() {}};
    showScreen(1, false);
  });
  const push = (speed, gear = "D", age = 0) => page.evaluate(([speed, gear, age]) => {
    window.sample = {gauges: {speed, rpm: 1500}, gear, age};
    refreshVehicle();
  }, [speed, gear, age]);
  const reading = () => page.locator("#speed .reading").textContent();
  await push(45);
  assert.equal(await reading(), "45");
  await push(48);
  for (const expected of ["46", "47", "48"]) {
    await page.clock.runFor(90);
    assert.equal(await reading(), expected);
  }
  await push(45);
  await page.clock.runFor(65);
  assert.equal(await reading(), "47");
  await push(48);
  await page.clock.runFor(50);
  await push(48, "P");
  assert.equal(await reading(), "0");
  await page.clock.runFor(300);
  assert.equal(await reading(), "0");
  await push(3);
  await push(0);
  assert.equal(await reading(), "0");
  await push(60);
  await push(63, "D", 3);
  assert.equal(await reading(), "63");
  assert.equal(await page.locator("#speed .caption").textContent(), "3 с назад");
  await push(62);
  await push(65);
  await push(null);
  await page.clock.runFor(300);
  assert.equal(await reading(), "—");
  await push(60);
  await push(63);
  await page.evaluate(() => showScreen(0, false));
  await page.clock.runFor(400);
  await page.evaluate(() => showScreen(1, false));
  assert.equal(await reading(), "63");
  const live = (speed, precise, gear = "D") => page.evaluate(([speed, precise, gear]) => {
    window.sample = {gauges: {speed, rpm: 1500}, gear, liveSpeed: precise, age: 0};
    refreshVehicle();
  }, [speed, precise, gear]);
  // Paired samples from the GT6 drive. Keep the fractional pointer position.
  await live(63, 61.697);
  await page.clock.runFor(104);
  assert.equal(await reading(), "62");
  for (const [speed,precise,expected] of [[60,60.152,"60"],[60,58.71,"59"],[60,57.989,"58"]]) {
    await live(speed,precise);
    await page.clock.runFor(110);
    assert.equal(await reading(),expected);
  }
  await live(60, undefined);
  await page.clock.runFor(260);
  assert.equal(await reading(),"60");
  await live(60, 120);
  await page.clock.runFor(100);
  assert.equal(await reading(),"60");
  await live(60, 59);
  await live(60, 59, "P");
  await page.clock.runFor(260);
  assert.equal(await reading(), "0");
  await live(0, 2.06);
  assert.equal(await reading(), "0");
  await page.close();
  console.log("PASS: speed interpolation, reversal, P, stop, expiry, invalid data and panel exit");
}

async function test() {
  const apk = path.resolve(__dirname, "../build", process.argv[2] || "BMW-Screen.apk");
  const html = execFileSync("python3", [
    "-c", "import sys, zipfile; sys.stdout.buffer.write(zipfile.ZipFile(sys.argv[1]).read('assets/takt.html'))", apk,
  ]);
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM });
  try {
    await checkSpeed(browser, html);
    const page = await browser.newPage({
      viewport: { width: 1280, height: 480 }, timezoneId: "UTC", hasTouch: true,
    });
    const errors = [];
    page.on("pageerror", error => errors.push(error.message));
    const origin = "https://appassets.androidplatform.net/";
    await page.route(origin, route => route.fulfill({ contentType: "text/html", body: html }));
    await page.addInitScript(() => {
      if (sessionStorage.getItem("browser")) return;
      window.waiting = true;
      window.closedCount = 0;
      window.changes = [];
      window.BMWScreen = {
        waitingForTime: () => window.waiting,
        close: () => window.closedCount++,
        hijriDate: () => null,
        readWidget: (id, legacy) => legacy >= 0 ? legacy : id === "screen" ? 0 : 1,
        selectWidget: (id, index) => window.changes.push([id, index]),
      };
    });
    await page.clock.setFixedTime(new Date("2026-09-12T07:56:41Z"));
    await page.goto(origin);
    await page.locator("#timeSync").waitFor();
    assert.equal(await page.locator("#widgets").isVisible(), true);
    assert.equal(await page.locator("#digitalTime").innerText(), "10:56");
    assert.equal(await page.locator("#days [aria-current=date]").innerText(), "12");
    assert.doesNotMatch(await page.locator("body").innerText(), /интернет/i);
    await page.touchscreen.tap(320, 220);
    assert.equal(await page.evaluate(() => window.closedCount), 1);
    await page.clock.setFixedTime(new Date("2026-12-21T10:46:09Z"));
    await page.evaluate(() => { window.waiting = false; });
    await page.locator("#timeSync").waitFor({ state: "hidden", timeout: 2500 });
    assert.equal(await page.locator("#digitalTime").innerText(), "13:46");
    assert.equal(await page.locator("#days [aria-current=date]").innerText(), "21");
    assert.equal(await page.locator("#digitalTime").isVisible(), true);
    await checkSwipes(page);
    await checkInstruments(page);
    await page.clock.setFixedTime(new Date("2026-12-21T10:47:00Z"));
    await page.waitForFunction(() => document.getElementById("digitalTime").textContent === "13:47");
    assert.deepEqual(errors, []);
    console.log("PASS: time, calendar, gestures, panel data and expiry, screen selection and browser storage");
  } finally {
    await browser.close();
  }
}

test().catch(error => { console.error(error); process.exitCode = 1; });
