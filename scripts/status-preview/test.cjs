const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const path = require("node:path");
const out = path.resolve(__dirname, "../../build/previews/status");
(async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM});
  try {
    const page = await browser.newPage({viewport:{width:1440,height:850}});
    const errors = [];
    page.on("pageerror", e => { errors.push(e.message); console.error(e.message); });
    page.setDefaultTimeout(3500);
    await page.goto(process.argv[2] || "file://" + out + "/index.html");
    const panel = page.frameLocator("iframe");
    const select = name => page.getByRole("button", {name,exact:true}).click();
    const text = id => panel.locator(id).textContent();
    await panel.locator("#instruments").waitFor();
    await page.waitForTimeout(1100);
    assert.ok(+await text("#speed .reading") > 39);
    const active = id => panel.locator("#" + id + " [data-part].open").evaluateAll(nodes =>
      nodes.map(n => Number(n.dataset.part)).sort((a,b)=>a-b));
    const checkMask = async expected => {
      for (const id of ["carSignal","carBody"]) assert.deepEqual(await active(id), expected);
    };
    const checkColour = async danger => {
      for (const id of ["carSignal","carBody"]) {
        assert.equal(await panel.locator("#"+id).evaluate(node=>node.classList.contains("danger")),danger);
      }
    };
    assert.equal(await panel.locator(".signals > div").count(),4);
    await checkMask([]);
    await checkColour(false);
    await select("D");
    assert.equal(await text("#rpm .reading"),"0,65");
    await select("Водитель");
    await checkMask([16]);
    await checkColour(true);
    await page.waitForTimeout(510);
    await page.screenshot({path:out+"/instruments.png"});
    await select("Состояние");
    await page.waitForTimeout(400);
    await panel.locator("#status").waitFor();
    assert.equal(await panel.locator(".screen-dots i.active").count(), 1);
    assert.equal(await panel.locator("#status [id^=wheel], #sDoors").count(),0);
    assert.doesNotMatch(await text("#status"),/км\/ч|Двери и багажник закрыты/);
    await checkMask([16]);
    await page.locator("#display").screenshot({path:out+"/door.png"});
    await select("P");
    await checkColour(false);
    await select("Багажник");
    await select("Сзади справа");
    await checkMask([4,16,128]);
    await page.waitForTimeout(510);
    await page.screenshot({path:out+"/preview.png"});
    await select("Пропал сигнал");
    await page.waitForTimeout(750);
    for (const id of ["#sBattery","#sOil","#sFuel"]) {
      assert.equal(await panel.locator(id+".held").count(),1);
    }
    assert.equal(await text("#sBattery"),"14,5 В");
    assert.equal(await text("#sOil"),"90 °C");
    assert.equal(await text("#sFuel"),"46 л");
    await page.locator("#display").screenshot({path:out+"/held.png"});
    for (const name of ["Пассажир","Сзади слева","Капот"]) await select(name);
    await checkMask([4,8,16,32,64,128]);
    await select("R");
    await checkColour(true);
    await page.waitForTimeout(530);
    assert.equal(await panel.locator("#carBody [data-part='4']").evaluate(n=>getComputedStyle(n).fill),"rgb(255, 65, 60)");
    await page.locator("#display").screenshot({path:out+"/reverse.png"});
    await select("N");
    await checkColour(false);
    await select("D");
    await checkColour(true);
    await checkMask([4,8,16,32,64,128]);
    await select("Приборы");
    await page.waitForTimeout(360);
    await page.locator("#display").screenshot({path:out+"/held-panel.png"});
    await select("Поездка");
    await checkMask([]);
    await checkColour(false);
    assert.equal(await panel.locator(".held").count(),0);
    await select("Состояние");
    await page.waitForTimeout(360);
    await page.locator("#display").screenshot({path:out+"/status.png"});
    await page.reload();
    await panel.locator("#status").waitFor();
    const swipe = async (direction) => {
      const {x,y,width,height} = await page.locator("iframe").boundingBox();
      await page.mouse.move(x+width*(.5-direction*.27),y+height*.9);
      await page.mouse.down();
      await page.mouse.move(x+width*(.5+direction*.27),y+height*.9,{steps:5});
      await page.mouse.up();
      await page.waitForTimeout(320);
    };
    for (const [direction, name] of [[1,"instruments"],[1,"widgets"],[-1,"instruments"],[-1,"status"],[-1,"status"]]) {
      await swipe(direction);
      assert.equal(await panel.locator("#"+name).isVisible(),true,name);
    }
    await select("Парковка");
    await select("Приборы");
    assert.equal(await text("#speed .reading"),"0");
    await page.setViewportSize({width:390,height:844});
    await select("Состояние");
    await page.waitForTimeout(340);
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth <= innerWidth));
    await page.setViewportSize({width:1440,height:850});
    for (const [demo,car] of [["door","carBody"],["icon","carSignal"]]) {
      await page.goto(page.url().split("?")[0]+"?demo="+demo);
      const leaf = panel.locator("#"+car+" .leaf[data-part='16']");
      await leaf.waitFor();
      const angle = () => leaf.evaluate(n=>new DOMMatrix(getComputedStyle(n).transform).b);
      assert.equal(await angle(),0);
      await panel.locator("#"+car+" .leaf.open").waitFor();
      await page.waitForTimeout(510);
      assert.ok(await angle()>.79);
      await checkColour(true);
      await select("Водитель");
      await page.waitForTimeout(520);
      assert.equal(await angle(),0);
    }
    assert.deepEqual(errors,[]);
    console.log("PASS: browser demo, all states, navigation, persistence and mobile width");
  } finally {await browser.close();}
})().catch(err=>{console.error(err);process.exitCode=1;});
