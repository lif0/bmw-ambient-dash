// Build an offline preview from the actual APK, with sample data only in the preview.
const { chromium } = require("playwright");
const { execFileSync } = require("node:child_process");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "..");
const out = path.join(root, "build/previews");
fs.mkdirSync(out, { recursive: true });
const html = execFileSync("python3", ["-c",
    "import sys,zipfile;sys.stdout.buffer.write(zipfile.ZipFile(sys.argv[1]).read('assets/takt.html'))",
    path.join(root,"build/BMW-Screen.apk")], {encoding:"utf8"});
const fixture = `<script>
window.example = { gauges: { speed:0, rpm:649, range:"218km", fuel:"27", temperature:"6.5℃" },
  gear:"P", age:0, switches:{brake:true,belt:true,lights:true},oilC:57,coolantC:60 };
window.BMWScreen = { readWidget:(key,val)=>key==="screen"?1:val, selectWidget(){}, close(){},
  hijriDate(){return null}, vehicleData:()=>JSON.stringify(window.example),
  leavePanel(){window.didLeave=true} };
</script>`;
assert.ok(!html.includes("window.example"));
assert.equal(html, fs.readFileSync(path.join(root,"prototype/takt.html"),"utf8"));
const file = path.join(out, "BMW-Screen.html");
fs.writeFileSync(file, html.replace("    <script>", fixture+"\n    <script>"));
(async () => {
    const browser = await chromium.launch({executablePath:process.env.CHROMIUM});
    try {
        const page = await browser.newPage({viewport:{width:1920,height:720}});
        const errors = [];
        page.on("pageerror", e => errors.push(e.message));
        await page.goto("file://"+file);
        await page.evaluate(()=>document.fonts.ready);
        await page.waitForSelector("#oilTemp",{timeout:3000});
        const temps = () => page.locator("#oilTemp, #coolantTemp").allTextContents();
        assert.deepEqual(await temps(),["57 °C","60 °C"]);
        for (const [width, height] of [[1920,720],[1280,480],[390,844]]) {
            await page.setViewportSize({width,height});
            const rows = await page.locator(".readings > div").evaluateAll(nodes =>
                nodes.map(n=>n.firstElementChild.getBoundingClientRect().right < n.lastElementChild.getBoundingClientRect().left));
            assert.deepEqual(rows,[true,true,true,true]);
            if (width === 1920) await page.screenshot({path:path.join(out,"BMW-Screen.png")});
        }
        await page.setViewportSize({width:1920,height:720});
        await page.evaluate(() => {
            Object.assign(window.example, {doorMask:20,batteryMv:14460,distanceKm:173319});
            showScreen(2,false);
        });
        const status = id => page.locator("#"+id).textContent();
        assert.equal(await status("sBattery"),"14,5 В");
        assert.equal(await status("sDistance"),"173 319 км");
        assert.equal(await status("sFuel"),"27 л");
        assert.equal(await status("sOil"),"57 °C");
        assert.equal(await page.locator("#sLevel,#sLeft,#wheel0,#wheelAge,#sDoors").count(),0);
        assert.equal(await page.locator("#carSignal .open,#carBody .open").count(),4);
        assert.equal(await page.locator(".danger").count(),0);
        await page.evaluate(()=>{window.example.gear="R";refreshVehicle()});
        assert.equal(await page.locator("#carSignal.danger,#carBody.danger").count(),2);
        await page.waitForTimeout(540);
        await page.screenshot({path:path.join(out,"status-apk.png")});
        await page.evaluate(() => {
            Object.assign(window.example,{doorMask:null,batteryMv:null,distanceKm:null,oilC:null,age:10});
            refreshVehicle();
        });
        assert.equal(await status("sDistance"),"—");
        assert.equal(await page.locator("#carSignal .open,#carBody .open,.danger").count(),0);
        assert.equal(await status("sBattery"),"14,5 В");
        assert.equal(await status("sOil"),"57 °C");
        assert.equal(await status("sFuel"),"27 л");
        assert.equal(await page.locator("#sBattery.held,#sOil.held,#sFuel.held,#fuel.held,#oilTemp.held").count(),5);
        await page.evaluate(()=>{window.example = {}; refreshVehicle();});
        assert.equal(await status("sFuel"),"27 л");
        assert.equal(await status("sOil"),"57 °C");
        assert.equal(await page.locator("#speed .reading").textContent(),"—");
        await page.evaluate(()=>showScreen(1,false));
        await page.evaluate(()=>{window.example.oilC=0; window.example.coolantC=null;});
        await page.waitForTimeout(300);
        assert.deepEqual(await temps(),["0 °C","60 °C"]);
        assert.equal(await page.locator("#oilTemp.held").count(),0);
        await page.evaluate(()=>{window.example.oilC=206; window.example.coolantC=-5;});
        await page.waitForTimeout(300);
        assert.deepEqual(await temps(),["0 °C","-5 °C"]);
        assert.equal(await page.locator("#oilTemp.held").count(),1);
        await page.evaluate(()=>{
            Object.assign(window.example,{batteryMv:12600,oilC:86,age:0,gauges:{fuel:"0"}});
            refreshVehicle();
        });
        assert.equal(await status("sBattery"),"12,6 В");
        assert.equal(await status("sFuel"),"0 л");
        assert.equal(await status("sOil"),"86 °C");
        assert.equal(await page.locator("#sBattery.held,#sOil.held,#sFuel.held").count(),0);
        await page.evaluate(()=>showScreen(0,false));
        assert.equal(await page.evaluate(()=>window.didLeave),true);
        assert.deepEqual(await temps(),["—","—"]);
        assert.deepEqual(errors,[]);
        console.log("PASS: temperature display, unavailable values, clearing on exit, three sizes");
    } finally {await browser.close();}
})().catch(err=>{console.error(err);process.exitCode=1;});
