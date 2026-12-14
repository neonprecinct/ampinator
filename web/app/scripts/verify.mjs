import puppeteer from "puppeteer-core";

const url = process.argv[2] ?? "http://127.0.0.1:4173/";
const out = process.argv[3] ?? "/opt/cursor/artifacts";

const browser = await puppeteer.launch({
  executablePath: "/usr/bin/google-chrome",
  headless: true,
  args: [
    "--no-sandbox",
    "--disable-dev-shm-usage",
    "--use-gl=angle",
    "--use-angle=swiftshader",
    "--enable-webgl",
    "--ignore-gpu-blocklist",
    "--autoplay-policy=no-user-gesture-required",
  ],
});

const page = await browser.newPage();
page.on("pageerror", (err) => console.log("PAGEERROR", err.message));
page.on("console", (msg) => {
  if (msg.type() === "error") console.log("CONSOLE", msg.text());
});

async function ink(selector) {
  return page.evaluate((sel) => {
    const canvas = document.querySelector(sel);
    if (!canvas) return { missing: true };
    const probe = document.createElement("canvas");
    probe.width = 48;
    probe.height = 48;
    const ctx = probe.getContext("2d");
    ctx.drawImage(canvas, 0, 0, 48, 48);
    const data = ctx.getImageData(0, 0, 48, 48).data;
    const colors = new Set();
    let sum = 0;
    for (let i = 0; i < data.length; i += 4) {
      colors.add(`${data[i]},${data[i + 1]},${data[i + 2]}`);
      sum += data[i] + data[i + 1] + data[i + 2];
    }
    return { sum, colors: colors.size, w: canvas.width, h: canvas.height };
  }, selector);
}

await page.setViewport({ width: 1280, height: 800, deviceScaleFactor: 1 });
await page.goto(url, { waitUntil: "networkidle0", timeout: 60000 });
await page.waitForFunction(() => window.__phosphor && window.__phosphor.ready, { timeout: 30000 });
const skin = await ink("#skin");
console.log("skin", skin);
if (!skin.colors || skin.colors < 8) throw new Error("skin canvas looks blank");

await page.mouse.click(22, 16);
await page.waitForSelector("#menu button");
const buttons = await page.$$eval("#menu button", (nodes) => nodes.map((n) => n.textContent));
console.log("menu", buttons);
const tone = buttons.findIndex((text) => text.includes("TEST TONE"));
const toneButton = (await page.$$("#menu button"))[tone];
await toneButton.click();
await page.waitForFunction(() => window.__phosphor && window.__phosphor.audio === "running", { timeout: 15000 });
await new Promise((r) => setTimeout(r, 2500));
const vis = await ink("#vis");
const state = await page.evaluate(() => window.__phosphor);
console.log("vis", vis);
console.log("state", state);
if (!state.milk) throw new Error(`projectM did not start: ${state.milkError || "unknown"}`);
if (!vis.colors || vis.colors < 4 || vis.sum < 500) throw new Error("visualizer frame looks empty");

await page.screenshot({ path: `${out}/phosphor-web-desktop-live.png` });

await page.setViewport({ width: 390, height: 844, deviceScaleFactor: 2 });
await new Promise((r) => setTimeout(r, 600));
await page.screenshot({ path: `${out}/phosphor-web-phone.png` });

await page.mouse.click(16, 14);
await page.waitForSelector("#menu button");
const labels = await page.$$eval("#menu button", (nodes) => nodes.map((n) => n.textContent));
const libraryIndex = labels.findIndex((text) => text === "LIBRARY");
await (await page.$$("#menu button"))[libraryIndex].click();
await page.waitForSelector(".card");
await new Promise((r) => setTimeout(r, 400));
await page.screenshot({ path: `${out}/phosphor-web-library.png` });
const cards = await page.$$eval(".card .name", (nodes) => nodes.map((n) => n.textContent));
console.log("cards", cards.length, cards.slice(0, 4));
if (cards.length < 8) throw new Error("library is missing skin cards");

await browser.close();
console.log("verified");
