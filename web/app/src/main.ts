import "./style.css";
import { WebPlayer, type PlayerFrame, type RgbaImage, type Spot } from "phosphor-core";
import { Engine } from "./audio";
import { list, paint } from "./draw";
import { idbGet, idbSet, songsFromList, titleFromName, unzip, walkDirectory, type Song } from "./files";
import { LibraryView, type SkinCard } from "./library";
import { Milk } from "./projectm";

const player = new WebPlayer();
const engine = new Engine(player);
const skinCanvas = document.querySelector("#skin") as HTMLCanvasElement;
const host = document.querySelector("#vis-host") as HTMLElement;
const vis = document.querySelector("#vis") as HTMLCanvasElement;
const handles = document.querySelector("#handles") as HTMLElement;
const menu = document.querySelector("#menu") as HTMLElement;
const libraryEl = document.querySelector("#library") as HTMLElement;
const fullscreen = document.querySelector("#fullscreen") as HTMLElement;
const fileInput = document.querySelector("#file-input") as HTMLInputElement;
const folderInput = document.querySelector("#folder-input") as HTMLInputElement;
const milk = new Milk(vis);
const library = new LibraryView(libraryEl);

const songs = new Map<string, Song>();
const skinBytes = new Map<string, { title: string; bytes: Uint8Array }>();
let presets: { name: string; text: string }[] = [];
let presetIndex = 0;
let eqPresetIndex = 0;
let activeSkin = "AMPINATOR";
let menuOpen = false;
let slider: Spot | null = null;
let dragFrom = -1;
let full = false;
let visSized = false;

const debug: Record<string, unknown> = {};
window.__phosphor = debug;

library.onClose = () => library.close();
library.onOpenFolder = () => void openFolder();
library.onImport = () => {
  fileInput.accept = ".wsz";
  fileInput.click();
};
library.onSkin = (card) => {
  const stored = skinBytes.get(card.name);
  if (!stored) return;
  applySkin(stored.bytes, stored.title);
  library.active = card.title;
  library.setSkins(library.skins, card.title);
};
library.onSong = (song) => void enqueue([song], true);

fileInput.addEventListener("change", () => {
  if (fileInput.files) void takeFiles(fileInput.files);
  fileInput.value = "";
});
folderInput.addEventListener("change", () => {
  if (folderInput.files) void takeFiles(folderInput.files);
  folderInput.value = "";
});

window.addEventListener("dragover", (event) => event.preventDefault());
window.addEventListener("drop", (event) => {
  event.preventDefault();
  if (event.dataTransfer?.files.length) void takeFiles(event.dataTransfer.files);
});
window.addEventListener("resize", () => {
  draw();
  void ensureVis();
});
window.addEventListener("orientationchange", () => {
  draw();
  void ensureVis();
});
window.addEventListener("keydown", (event) => {
  if (event.key === "Escape" && full) toggleFull();
  if (event.target instanceof HTMLInputElement) return;
  if (event.key === " ") {
    event.preventDefault();
    void togglePlay();
  }
});

skinCanvas.addEventListener("pointerdown", (event) => {
  const spot = hit(event);
  if (!spot.control) {
    closeMenu();
    return;
  }
  if (spot.control === "MENU") {
    toggleMenu(spot);
    return;
  }
  closeMenu();
  if (spot.control === "VISUALIZER" && !landscape()) {
    void toggleFull();
    return;
  }
  if (isSlider(spot.control)) {
    slider = spot;
    skinCanvas.setPointerCapture(event.pointerId);
    moveSlider(spot, event);
    return;
  }
  player.setPressed(spot.control, spot.extra);
  draw();
});
skinCanvas.addEventListener("pointermove", (event) => {
  if (!slider) return;
  moveSlider(slider, event);
});
skinCanvas.addEventListener("pointerup", (event) => {
  const spot = hit(event);
  if (slider) {
    slider = null;
    player.clearPressed();
    engine.applyKnobs();
    draw();
    return;
  }
  player.clearPressed();
  if (spot.control) void activate(spot);
  draw();
});
skinCanvas.addEventListener("wheel", (event) => {
  event.preventDefault();
  const box = skinCanvas.getBoundingClientRect();
  player.wheel(event.deltaY, box.width, box.height, landscape());
  draw();
}, { passive: false });

handles.addEventListener("pointerdown", (event) => {
  const handle = (event.target as HTMLElement).closest(".handle") as HTMLElement | null;
  if (!handle) return;
  event.preventDefault();
  dragFrom = Number(handle.dataset.index);
  const move = (ev: PointerEvent) => {
    const under = document.elementFromPoint(ev.clientX, ev.clientY);
    const target = under?.closest(".handle") as HTMLElement | null;
    if (!target) return;
    const to = Number(target.dataset.index);
    if (Number.isNaN(to) || to === dragFrom) return;
    player.move(dragFrom, to);
    dragFrom = to;
    draw();
  };
  const up = () => {
    dragFrom = -1;
    window.removeEventListener("pointermove", move);
    window.removeEventListener("pointerup", up);
  };
  window.addEventListener("pointermove", move);
  window.addEventListener("pointerup", up);
});
fullscreen.addEventListener("pointerdown", () => {
  if (full) toggleFull();
});

void boot();
requestAnimationFrame(tick);

async function boot() {
  try {
    const base = import.meta.env.BASE_URL;
    const catalog = await fetch(`${base}catalog.json`).then((res) => res.json()) as { skins: string[]; presets: string[] };
    const phosphor = await fetch(`${base}skins/phosphor.wsz`).then((res) => res.arrayBuffer());
    applySkin(new Uint8Array(phosphor), "Ampinator", "phosphor.wsz");
    const cards: SkinCard[] = [];
    for (const name of catalog.skins) {
      const bytes = name === "phosphor.wsz" ? new Uint8Array(phosphor) : new Uint8Array(await fetch(`${base}skins/${encodeURIComponent(name)}`).then((res) => res.arrayBuffer()));
      const title = skinTitle(name);
      skinBytes.set(name, { title, bytes });
      cards.push({ name, title, image: preview(bytes, title), bundled: true });
    }
    library.setSkins(cards, "AMPINATOR");
    presets = [];
    for (const name of catalog.presets) {
      const text = await fetch(`${base}presets/${encodeURIComponent(name)}`).then((res) => res.text());
      presets.push({ name, text });
    }
    const tunnel = presets.findIndex((preset) => preset.name.toLowerCase().includes("tunnel"));
    presetIndex = tunnel >= 0 ? tunnel : 0;
    if (presets[presetIndex]) milk.load(presets[presetIndex].text);
    draw();
    await ensureVis();
    await restoreFolder();
    if (import.meta.env.PROD && "serviceWorker" in navigator) {
      await navigator.serviceWorker.register(`${base}sw.js`);
    }
    debug.ready = true;
  } catch (err) {
    showError(err instanceof Error ? err.message : "Ampinator failed to start");
  }
}

function tick() {
  if (engine.playing) {
    player.notePosition(engine.positionMs());
    const levels = engine.bars();
    player.setBars(levels);
    debug.bars = levels;
    debug.kbps = engine.kbpsLabel;
    debug.khz = engine.khzLabel;
    syncSession();
  }
  const pcm = engine.drainPcm();
  if (pcm.length) milk.pcm(pcm);
  milk.render();
  if (engine.playing || !visSized) draw();
  debug.audio = engine.playing ? engine.ctx.state : "idle";
  debug.preset = presets[presetIndex]?.name ?? "";
  debug.milk = milk.alive();
  debug.milkError = milk.error;
  requestAnimationFrame(tick);
}

function draw() {
  const box = skinCanvas.getBoundingClientRect();
  const frame = player.frame(Math.round(box.width), Math.round(box.height), landscape());
  paint(skinCanvas, frame);
  placeVis(frame);
  placeHandles(frame);
}

function placeVis(frame: PlayerFrame) {
  if (full || !frame.hasInterior) {
    host.hidden = true;
    return;
  }
  host.hidden = false;
  host.style.left = `${frame.interiorLeft}px`;
  host.style.top = `${frame.interiorTop}px`;
  host.style.width = `${Math.max(1, frame.interiorRight - frame.interiorLeft)}px`;
  host.style.height = `${Math.max(1, frame.interiorBottom - frame.interiorTop)}px`;
}

function placeHandles(frame: PlayerFrame) {
  const tracks = list(frame.spots).filter((spot) => spot.control === "PL_TRACK");
  while (handles.children.length < tracks.length) {
    const el = document.createElement("div");
    el.className = "handle";
    el.title = "Drag to reorder";
    handles.append(el);
  }
  while (handles.children.length > tracks.length) handles.lastElementChild?.remove();
  tracks.forEach((spot, index) => {
    const el = handles.children[index] as HTMLElement;
    el.style.left = `${spot.left}px`;
    el.style.top = `${spot.top}px`;
    el.style.width = "18px";
    el.style.height = `${Math.max(12, spot.bottom - spot.top)}px`;
    el.dataset.index = String(spot.extra);
  });
}

function backingSize(el: HTMLElement): { w: number; h: number } | null {
  const rect = el.getBoundingClientRect();
  if (rect.width < 16 || rect.height < 16) return null;
  const dpr = window.devicePixelRatio || 1;
  return {
    w: Math.max(16, Math.round(rect.width * dpr)),
    h: Math.max(16, Math.round(rect.height * dpr)),
  };
}

async function ensureVis() {
  const el = full ? fullscreen : host;
  const size = backingSize(el);
  if (!size) return;
  const ok = await milk.start(size.w, size.h);
  visSized = ok;
  if (!ok && milk.error) showError(milk.error);
  debug.vis = {
    css: { w: Math.round(el.getBoundingClientRect().width), h: Math.round(el.getBoundingClientRect().height) },
    buffer: { w: vis.width, h: vis.height },
    dpr: window.devicePixelRatio || 1,
    ok,
  };
}

function landscape(): boolean {
  return window.innerWidth > window.innerHeight;
}

function hit(event: PointerEvent): Spot {
  const box = skinCanvas.getBoundingClientRect();
  return player.hit(event.clientX - box.left, event.clientY - box.top, box.width, box.height, landscape());
}

function isSlider(control: string): boolean {
  return control === "SEEK" || control === "VOLUME" || control === "BALANCE" || control === "EQ_PREAMP" || control === "EQ_BAND" || control === "PL_SCROLL";
}

function moveSlider(spot: Spot, event: PointerEvent) {
  const box = skinCanvas.getBoundingClientRect();
  const x = event.clientX - box.left;
  const y = event.clientY - box.top;
  player.setPressed(spot.control, spot.extra);
  if (spot.control === "PL_SCROLL") {
    const delta = y < (spot.top + spot.bottom) / 2 ? -1 : 1;
    player.scrollBy(delta, box.width, box.height, landscape());
  } else if (spot.control === "SEEK") {
    const fraction = clamp((x - spot.left) / Math.max(1, spot.right - spot.left), 0, 1);
    const ms = Math.round(fraction * player.durationMs());
    player.seekTo(ms);
    engine.seek(ms);
  } else if (spot.control === "VOLUME") {
    player.setVolume(Math.round(clamp((x - spot.left) / Math.max(1, spot.right - spot.left), 0, 1) * 100));
  } else if (spot.control === "BALANCE") {
    player.setBalance(Math.round(clamp((x - spot.left) / Math.max(1, spot.right - spot.left), 0, 1) * 200 - 100));
  } else if (spot.control === "EQ_PREAMP") {
    player.setEqSlider(0, vertical(spot, y));
  } else if (spot.control === "EQ_BAND") {
    player.setEqSlider(spot.extra + 1, vertical(spot, y));
  }
  engine.applyKnobs();
  draw();
}

async function activate(spot: Spot) {
  switch (spot.control) {
    case "PLAY":
      await togglePlay();
      break;
    case "PAUSE":
      engine.pause();
      player.pause();
      break;
    case "STOP":
      engine.stop();
      player.stop();
      break;
    case "NEXT":
      await step(1);
      break;
    case "PREV":
      await step(-1);
      break;
    case "EJECT":
      fileInput.accept = "audio/*,.wsz,.milk,.m3u";
      fileInput.click();
      break;
    case "SHUFFLE":
      player.toggleShuffle();
      break;
    case "REPEAT":
      player.cycleRepeat();
      break;
    case "EQ_TOGGLE":
      player.toggleEqWindow();
      break;
    case "PL_TOGGLE":
      player.togglePlaylistWindow();
      break;
    case "EQ_ON":
      player.toggleEq();
      engine.applyKnobs();
      break;
    case "EQ_PRESETS":
      cyclePresetEq();
      break;
    case "CLOSE":
      if (spot.extra === 0) {
        engine.stop();
        player.stop();
      }
      break;
    case "EQ_CLOSE":
      player.toggleEqWindow();
      break;
    case "SHADE":
      player.toggleShadeMain();
      break;
    case "EQ_SHADE":
      player.toggleShadeEq();
      break;
    case "PL_TRACK":
      await startIndex(spot.extra, false);
      break;
    case "PL_ADD":
      openButtonMenu(spot, [
        ["ADD FILE", () => { fileInput.accept = "audio/*"; fileInput.click(); }],
        ["ADD FOLDER", () => void openFolder()],
      ]);
      break;
    case "PL_REM":
      openButtonMenu(spot, [
        ["REMOVE ALL", () => editPlaylist(() => player.clearPlaylist())],
        ["CROP", () => editPlaylist(() => player.cropPlaylist())],
        ["REMOVE SELECTED", () => editPlaylist(() => player.removeSelected())],
        ["REMOVE DUPLICATES", () => editPlaylist(() => player.removeDuplicates())],
      ]);
      break;
    case "PL_SEL":
      openButtonMenu(spot, [
        ["INVERT", () => editPlaylist(() => player.invertSelection())],
        ["SELECT NONE", () => editPlaylist(() => player.selectNone())],
        ["SELECT ALL", () => editPlaylist(() => player.selectAll())],
      ]);
      break;
    case "PL_MISC":
      openButtonMenu(spot, [
        ["SORT BY TITLE", () => editPlaylist(() => player.sortByTitle())],
        ["FILE INFO", () => showFileInfo(spot)],
      ]);
      break;
    case "PL_LIST":
      openButtonMenu(spot, [
        ["NEW LIST", () => editPlaylist(() => player.clearPlaylist())],
        ["SAVE LIST", () => savePlaylist()],
        ["LOAD LIST", () => { fileInput.accept = "audio/*,.m3u"; fileInput.click(); }],
      ]);
      break;
    default:
      break;
  }
  syncSession();
}

async function togglePlay() {
  await engine.unlock();
  if (player.status() === "PLAYING") {
    engine.pause();
    player.pause();
  } else if (player.trackCount() === 0) {
    await testTone();
  } else {
    player.play();
    const uri = player.track(player.currentIndex()).uri;
    engine.playCurrent(uri === engine.toneUri());
  }
  engine.applyKnobs();
  syncSession();
  draw();
}

async function step(dir: number) {
  if (dir > 0) player.next();
  else player.previous();
  await startIndex(player.currentIndex(), false);
}

async function startIndex(index: number, loop: boolean) {
  if (index < 0) return;
  const track = player.track(index);
  if (!engine.has(track.uri)) {
    const song = songs.get(track.uri);
    if (song) {
      try {
        await engine.decode(track.uri, await song.file.arrayBuffer());
      } catch {
        player.markUnplayable(index);
        return;
      }
    }
  }
  engine.offset = 0;
  player.playAt(index);
  await engine.unlock();
  engine.playCurrent(loop || track.uri === engine.toneUri());
  engine.applyKnobs();
  syncSession();
  draw();
}

async function testTone() {
  await engine.unlock();
  engine.makeTone();
  const index = player.addTrack(engine.toneUri(), "Test tone", "Ampinator", "Generated", 4000);
  await startIndex(index, true);
}

async function takeFiles(list: FileList | File[]) {
  const found = await songsFromList(list);
  for (const file of found.skins) {
    const bytes = new Uint8Array(await file.arrayBuffer());
    applySkin(bytes, skinTitle(file.name), file.name);
  }
  for (const file of found.milks) {
    const text = await file.text();
    presets.push({ name: file.name, text });
    presetIndex = presets.length - 1;
    milk.load(text);
  }
  if (found.songs.length) await enqueue(found.songs, player.status() !== "PLAYING");
  rebuildSkinCards();
  draw();
}

async function enqueue(list: Song[], playNow: boolean) {
  let first = -1;
  for (const song of list) {
    songs.set(song.uri, song);
    const index = player.addTrack(song.uri, song.title, song.artist, song.album, 0);
    if (first < 0) first = index;
    try {
      await engine.decode(song.uri, await song.file.arrayBuffer());
    } catch {
      player.markUnplayable(index);
    }
  }
  if (playNow && first >= 0) await startIndex(first, false);
  library.setSongs([...songs.values()]);
}

async function openFolder() {
  if (window.showDirectoryPicker) {
    const handle = await window.showDirectoryPicker({ mode: "read" });
    await idbSet("dir", handle);
    const files = await walkDirectory(handle);
    await takeFiles(files);
    return;
  }
  folderInput.click();
}

async function restoreFolder() {
  const handle = await idbGet<FileSystemDirectoryHandle>("dir");
  if (!handle?.queryPermission) return;
  const perm = await handle.queryPermission({ mode: "read" });
  if (perm !== "granted") return;
  const files = await walkDirectory(handle);
  await takeFiles(files);
}

function applySkin(bytes: Uint8Array, title: string, key = title) {
  const files = unzip(bytes);
  player.beginFiles();
  for (const file of files) player.addFile(file.name, file.data);
  const warnings = player.finishSkin(title, true);
  activeSkin = title;
  if (warnings) debug.skinWarnings = warnings;
  skinBytes.set(key, { title, bytes });
  draw();
}

function preview(bytes: Uint8Array, title: string): RgbaImage {
  const files = unzip(bytes);
  player.beginFiles();
  for (const file of files) player.addFile(file.name, file.data);
  const image = player.previewMain(title);
  player.beginFiles();
  return image;
}

function rebuildSkinCards() {
  const cards: SkinCard[] = [];
  for (const [name, stored] of skinBytes) {
    cards.push({ name, title: stored.title, image: preview(stored.bytes, stored.title), bundled: true });
  }
  library.setSkins(cards, activeSkin);
}

function loadPreset(index: number) {
  if (!presets.length) return;
  presetIndex = (index + presets.length) % presets.length;
  milk.load(presets[presetIndex].text);
  if (menuOpen) renderMenu();
}

function cyclePresetEq() {
  const names = list(player.presetNames());
  if (!names.length) return;
  eqPresetIndex = (eqPresetIndex + 1) % names.length;
  player.applyPreset(names[eqPresetIndex]);
  engine.applyKnobs();
}

function toggleMenu(anchor: Spot) {
  menuOpen = !menuOpen;
  if (!menuOpen) {
    menu.hidden = true;
    return;
  }
  menu.hidden = false;
  menu.style.left = `${Math.min(anchor.left, window.innerWidth - 280)}px`;
  menu.style.top = `${anchor.bottom + 4}px`;
  renderMenu();
}

function closeMenu() {
  menuOpen = false;
  menu.hidden = true;
}

function editPlaylist(change: () => void) {
  change();
  if (player.status() !== "PLAYING") engine.stop();
  draw();
}

function savePlaylist() {
  const lines = ["#EXTM3U"];
  for (let i = 0; i < player.trackCount(); i++) {
    const track = player.track(i);
    lines.push(`#EXTINF:${Math.round(track.durationMs / 1000)},${track.artist ? track.artist + " - " : ""}${track.title}`);
    lines.push(track.title);
  }
  const blob = new Blob([lines.join("\n") + "\n"], { type: "audio/x-mpegurl" });
  const link = document.createElement("a");
  link.href = URL.createObjectURL(blob);
  link.download = "playlist.m3u";
  link.click();
  URL.revokeObjectURL(link.href);
}

function showFileInfo(spot: Spot) {
  const track = player.track(player.currentIndex());
  const lines = track.index < 0
    ? ["NOTHING PLAYING"]
    : [track.title, track.artist || "UNKNOWN ARTIST", track.album || "UNKNOWN ALBUM"];
  openButtonMenu(spot, lines.map((line) => [line, () => undefined]));
}

function openButtonMenu(spot: Spot, rows: [string, () => void][]) {
  showMenu(spot.left, Math.max(8, spot.top - 28 - rows.length * 48), [...rows, ["CLOSE", () => undefined]]);
}

let menuReplaced = false;

function showMenu(left: number, top: number, rows: [string, () => void][]) {
  menuReplaced = true;
  menuOpen = true;
  menu.hidden = false;
  menu.style.left = `${Math.max(8, Math.min(left, window.innerWidth - 280))}px`;
  menu.style.top = `${Math.max(8, Math.min(top, window.innerHeight - 48))}px`;
  menu.replaceChildren();
  for (const [label, action] of rows) {
    const el = document.createElement("button");
    el.type = "button";
    el.textContent = label;
    el.addEventListener("click", (event) => {
      event.stopPropagation();
      menuReplaced = false;
      action();
      if (!menuReplaced) closeMenu();
      draw();
    });
    menu.append(el);
  }
}

function renderMenu() {
  const rows: [string, () => void][] = [
    ["OPEN FILES", () => { fileInput.accept = "audio/*,.wsz,.milk,.m3u"; fileInput.click(); }],
    ["OPEN FOLDER", () => void openFolder()],
    ["LIBRARY", () => library.open()],
    ["TEST TONE", () => void testTone()],
    ["PRESET " + (presets[presetIndex]?.name ?? "NONE"), () => loadPreset(presetIndex + 1)],
    ["PREVIOUS PRESET", () => loadPreset(presetIndex - 1)],
    ["REPEAT " + player.repeatMode(), () => { player.cycleRepeat(); renderMenu(); }],
    ["LICENSES", () => { location.href = `${import.meta.env.BASE_URL}licenses.txt`; }],
    ["CLOSE", () => undefined],
  ];
  const anchorTop = Number.parseFloat(menu.style.top || "8");
  const anchorLeft = Number.parseFloat(menu.style.left || "8");
  showMenu(anchorLeft, anchorTop, rows);
}

async function toggleFull() {
  full = !full;
  fullscreen.hidden = !full;
  if (full) fullscreen.appendChild(vis);
  else host.appendChild(vis);
  host.hidden = full;
  draw();
  await new Promise((resolve) => requestAnimationFrame(() => resolve(null)));
  await ensureVis();
  draw();
}

let sessionBound = false;

function syncSession() {
  if (!("mediaSession" in navigator)) return;
  if (!sessionBound) {
    sessionBound = true;
    navigator.mediaSession.setActionHandler("play", () => void togglePlay());
    navigator.mediaSession.setActionHandler("pause", () => void togglePlay());
    navigator.mediaSession.setActionHandler("nexttrack", () => void step(1));
    navigator.mediaSession.setActionHandler("previoustrack", () => void step(-1));
  }
  const track = player.track(player.currentIndex());
  navigator.mediaSession.metadata = new MediaMetadata({
    title: track.index < 0 ? "Ampinator" : track.title,
    artist: track.artist,
    album: track.album,
  });
  navigator.mediaSession.playbackState = player.status() === "PLAYING" ? "playing" : "paused";
}

function showError(message: string) {
  let el = document.querySelector(".error");
  if (!el) {
    el = document.createElement("div");
    el.className = "error";
    document.body.append(el);
  }
  el.textContent = message;
  debug.error = message;
}

function skinTitle(name: string): string {
  return titleFromName(name).replace(/-/g, " ").toUpperCase().replaceAll("PHOSPHOR", "AMPINATOR");
}

function vertical(spot: Spot, y: number): number {
  return Math.round(clamp(1 - (y - spot.top) / Math.max(1, spot.bottom - spot.top), 0, 1) * 100);
}

function clamp(value: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, value));
}
