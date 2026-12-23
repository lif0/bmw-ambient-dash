// Inject demo signals only into the local copy of the app's dashboard.
const fs = require("node:fs");
const path = require("node:path");
const file = name => fs.readFileSync(path.join(__dirname, name), "utf8");
const out = path.resolve(__dirname, "../../build/previews/status");
fs.mkdirSync(out, {recursive:true});
let dashboard = file("../../prototype/takt.html");
if (!dashboard.includes("    <script>")) throw new Error("Missing dashboard script");
dashboard = dashboard.replace("    <script>", () => "<script>\n" + file("demo.js") + "\n</script>\n    <script>");
const html = file("preview.html").replace("__DASHBOARD__", () => JSON.stringify(dashboard).replaceAll("<", "\\u003c"));
fs.writeFileSync(path.join(out, "index.html"), html);
console.log(out + "/index.html");
