import "./style.css";
import { WebPlayer, type PlayerFrame, type RgbaImage, type Spot } from "phosphor-core";
import { Engine } from "./audio";
import { list, paint } from "./draw";
import { extOf, idbGet, idbPutNow, idbSet, peekDurationMs, readId3, songsFromList, titleFromName, unzip, walkDirectory, type Song } from "./files";
import { LibraryView, type SkinCard } from "./library";
import { Milk } from "./projectm";

const player = new WebPlayer();
const engine = new Engine(player);
const skinCanvas = document.querySelector("#skin") as HTMLCanvasElement;
const host = document.querySelector("#vis-host") as HTMLElement;
const vis = document.querySelector("#vis") as HTMLCanvasElement;
const handles = document.querySelector("#handles") as HTMLElement;
const menu = document.querySelector("#menu") as HTMLElement;
const flyout = document.querySelector("#flyout") as HTMLElement;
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
let eqPresetName = "";
let activeSkinKey = "phosphor.wsz";
let restoring = false;
const bundledSkinKeys = new Set<string>();
const bundledPresetNames = new Set<string>();
let activeSkin = "AMPINATOR";
let menuOpen = false;
let slider: Spot | null = null;
let dragFrom = -1;
let full = false;
let visSized = false;

const debug: Record<string, unknown> = {};
window.__phosphor = debug;

library.onClose = () => {
  library.close();
  noteChrome();
};
library.onOpenFolder = () => void openFolder();
library.onAddFiles = () => void openFiles();
library.onImport = () => {
  fileInput.accept = ".wsz";
  fileInput.click();
};
library.onImportPreset = () => {
  fileInput.accept = ".milk";
  fileInput.click();
};
library.onSkin = (card) => {
  const stored = skinBytes.get(card.name);
  if (!stored) return;
  applySkin(stored.bytes, stored.title, card.name);
  library.active = card.title;
  library.setSkins(library.skins, card.title);
};
library.onSong = (song) => void enqueue([song], true);
library.onPlaySongs = (list) => void enqueue(list, true);
library.onAddSongs = (list) => void enqueue(list, false);
library.onPreset = (name) => {
  const index = presets.findIndex((preset) => preset.name === name);
  if (index >= 0) loadPreset(index);
};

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
window.addEventListener("contextmenu", (event) => {
  const box = (full ? fullscreen : host).getBoundingClientRect();
  const overVis = full || (!host.hidden && event.clientX >= box.left && event.clientX <= box.right && event.clientY >= box.top && event.clientY <= box.bottom);
  const onWell = event.target === skinCanvas && hit(event).control === "VISUALIZER";
  if (!overVis && !onWell) return;
  event.preventDefault();
  closeMenu();
  openVisPresetMenu(event.clientX, event.clientY);
});
window.addEventListener("keydown", (event) => {
  if (event.key === "Escape") {
    event.preventDefault();
    dismissLayer();
    return;
  }
  if (event.target instanceof HTMLInputElement) return;
  if (event.key === " ") {
    event.preventDefault();
    void togglePlay();
  }
});

skinCanvas.addEventListener("pointerdown", (event) => {
  if (event.button !== 0) return;
  closeFlyout();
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
  if (event.button !== 0) return;
  const spot = hit(event);
  if (slider) {
    slider = null;
    player.clearPressed();
    engine.applyKnobs();
    draw();
    return;
  }
  player.clearPressed();
  if (spot.control === "VISUALIZER" && spot.bottom - spot.top < 80) {
    debug.analyzer = player.cycleAnalyzer();
    draw();
    return;
  }
  if (spot.control === "CLUTTER_V") {
    debug.analyzer = player.cycleAnalyzer();
    draw();
    return;
  }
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
    rememberPlaylist(true);
  };
  window.addEventListener("pointermove", move);
  window.addEventListener("pointerup", up);
});
fullscreen.addEventListener("pointerdown", () => {
  if (full) toggleFull();
});

void boot();

interface Settings {
  volume: number;
  balance: number;
  eqOn: boolean;
  bands: number[];
  shuffle: boolean;
  repeat: string;
  eqPreset: string;
  visPreset: string;
  skinKey: string;
}

let saveTimer = 0;
let saveChain: Promise<void> = Promise.resolve();
let readyToSave = false;

function remember() {
  if (restoring || !readyToSave) return;
  window.clearTimeout(saveTimer);
  saveTimer = window.setTimeout(() => {
    saveChain = saveChain.then(() => saveSettings()).catch(() => undefined);
  }, 250);
}

function rememberNow() {
  if (restoring || !readyToSave) return;
  window.clearTimeout(saveTimer);
  saveChain = saveChain.then(() => saveSettings()).catch(() => undefined);
}

async function saveSettings() {
  const bands: number[] = [];
  for (let i = 0; i < 11; i++) bands.push(player.eqSlider(i));
  const settings: Settings = {
    volume: player.volume(),
    balance: player.balance(),
    eqOn: player.eqEnabled(),
    bands,
    shuffle: player.shuffleOn(),
    repeat: player.repeatMode(),
    eqPreset: eqPresetName,
    visPreset: presets[presetIndex]?.name ?? "",
    skinKey: activeSkinKey,
  };
  await idbSet("settings", settings);
}

async function persistImports() {
  const skins = [...skinBytes.entries()]
    .filter(([key]) => !bundledSkinKeys.has(key))
    .map(([key, stored]) => ({
      key,
      title: stored.title,
      bytes: stored.bytes.buffer.slice(stored.bytes.byteOffset, stored.bytes.byteOffset + stored.bytes.byteLength),
    }));
  await idbSet("importedSkins", skins);
  await idbSet("importedPresets", presets.filter((preset) => !bundledPresetNames.has(preset.name)));
}

async function restoreSaved() {
  window.clearTimeout(saveTimer);
  restoring = true;
  try {
    const importedSkins = await idbGet<{ key: string; title: string; bytes: ArrayBuffer }[]>("importedSkins") ?? [];
    for (const skin of importedSkins) {
      skinBytes.set(skin.key, { title: skin.title, bytes: new Uint8Array(skin.bytes) });
    }
    const importedPresets = await idbGet<{ name: string; text: string }[]>("importedPresets") ?? [];
    for (const preset of importedPresets) {
      if (!presets.some((item) => item.name === preset.name)) presets.push(preset);
    }
    rebuildSkinCards();
    const settings = await idbGet<Settings>("settings");
    if (!settings) return;
    if (settings.skinKey && skinBytes.has(settings.skinKey)) {
      const stored = skinBytes.get(settings.skinKey)!;
      applySkin(stored.bytes, stored.title, settings.skinKey);
      library.setSkins(library.skins, stored.title);
    }
    const vis = presets.findIndex((preset) => preset.name === settings.visPreset);
    if (vis >= 0) {
      presetIndex = vis;
      milk.load(presets[vis].text);
    }
    if (settings.bands) {
      for (let i = 0; i < settings.bands.length && i < 11; i++) player.setEqSlider(i, settings.bands[i]);
    }
    player.setEqEnabled(!!settings.eqOn);
    if (typeof settings.volume === "number") player.setVolume(settings.volume);
    if (typeof settings.balance === "number") player.setBalance(settings.balance);
    if (player.shuffleOn() !== !!settings.shuffle) player.toggleShuffle();
    for (let i = 0; i < 4 && player.repeatMode() !== settings.repeat; i++) player.cycleRepeat();
    if (settings.eqPreset && player.applyPreset(settings.eqPreset)) {
      eqPresetName = settings.eqPreset;
      const names = list(player.presetNames());
      const index = names.indexOf(settings.eqPreset);
      if (index >= 0) eqPresetIndex = index;
    }
    engine.applyKnobs();
  } finally {
    restoring = false;
  }
}
requestAnimationFrame(tick);

async function boot() {
  try {
    const base = import.meta.env.BASE_URL;
    if (import.meta.env.PROD && "serviceWorker" in navigator) {
      await navigator.serviceWorker.register(`${base}sw.js`);
      await navigator.serviceWorker.ready;
    }
    await milk.prepare();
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
    bundledSkinKeys.clear();
    for (const name of catalog.skins) bundledSkinKeys.add(name);
    library.setSkins(cards, "AMPINATOR");
    presets = [];
    bundledPresetNames.clear();
    for (const name of catalog.presets) {
      const text = await fetch(`${base}presets/${encodeURIComponent(name)}`).then((res) => res.text());
      presets.push({ name, text });
      bundledPresetNames.add(name);
    }
    const tunnel = presets.findIndex((preset) => preset.name.toLowerCase().includes("tunnel"));
    presetIndex = tunnel >= 0 ? tunnel : 0;
    if (presets[presetIndex]) milk.load(presets[presetIndex].text);
    await restoreSaved();
    readyToSave = true;
    library.setPresets(presetItems());
    draw();
    await ensureVis();
    try {
      await restoreListening();
    } catch (err) {
      debug.freeSong = err instanceof Error ? err.message : "free song failed";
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
    player.setWave(engine.wave());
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
  debug.analyzer = player.analyzerMode();
  debug.milk = milk.alive();
  debug.milkError = milk.error;
  const wantWake = engine.playing && document.visibilityState === "visible";
  if (wantWake !== wakeWanted) void syncWake();
  requestAnimationFrame(tick);
}

let wakeSentinel: WakeLockSentinel | null = null;
let wakeWanted = false;

async function syncWake() {
  wakeWanted = engine.playing && document.visibilityState === "visible";
  if (!("wakeLock" in navigator)) {
    debug.wake = "unsupported";
    return;
  }
  if (!wakeWanted) {
    const held = wakeSentinel;
    wakeSentinel = null;
    if (held) {
      try { await held.release(); } catch { /* already released */ }
    }
    debug.wake = "off";
    return;
  }
  if (wakeSentinel) return;
  try {
    const sentinel = await navigator.wakeLock.request("screen");
    if (!engine.playing || document.visibilityState !== "visible") {
      await sentinel.release();
      return;
    }
    wakeSentinel = sentinel;
    sentinel.addEventListener("release", () => {
      if (wakeSentinel === sentinel) wakeSentinel = null;
    });
    debug.wake = "held";
  } catch (err) {
    debug.wake = err instanceof Error ? err.name : "blocked";
  }
}

document.addEventListener("visibilitychange", () => {
  void syncWake();
  if (document.visibilityState === "hidden") engine.handOff();
  else engine.handBack();
});
document.addEventListener("freeze", () => engine.handOff());
document.addEventListener("resume", () => engine.handBack());
window.addEventListener("pointerdown", () => {
  if (engine.playing && !wakeSentinel) void syncWake();
});

let lastFrame: PlayerFrame | null = null;
let pointerX = 0;
let pointerY = 0;
let swipeArmed = false;

window.addEventListener("pointerdown", (event) => {
  if (event.button !== 0) return;
  pointerX = event.clientX;
  pointerY = event.clientY;
  swipeArmed = false;
}, true);
window.addEventListener("pointermove", (event) => {
  if (landscape() || full || slider) return;
  const dx = event.clientX - pointerX;
  const dy = event.clientY - pointerY;
  if (!swipeArmed && Math.abs(dx) > 36 && Math.abs(dx) > Math.abs(dy) && pointInPlaylist(pointerX, pointerY)) swipeArmed = true;
}, true);
window.addEventListener("pointerup", (event) => {
  if (!swipeArmed) return;
  swipeArmed = false;
  if (event.clientX - pointerX > 48 && !full) {
    event.preventDefault();
    event.stopPropagation();
    void toggleFull();
  }
}, true);

function pointInPlaylist(clientX: number, clientY: number): boolean {
  if (!lastFrame) return false;
  const box = skinCanvas.getBoundingClientRect();
  const x = clientX - box.left;
  const y = clientY - box.top;
  for (const win of list(lastFrame.windows)) {
    if (win.id !== "PLAYLIST") continue;
    return x >= win.x && y >= win.y && x < win.x + win.w && y < win.y + win.h;
  }
  return false;
}

function draw() {
  const box = skinCanvas.getBoundingClientRect();
  const frame = player.frame(Math.round(box.width), Math.round(box.height), landscape());
  lastFrame = frame;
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

function hit(event: { clientX: number; clientY: number }): Spot {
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
  remember();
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
      openEqPresets(spot);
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
  library.setCurrent(track.uri);
  syncSession();
  rememberPlaylist(true);
  draw();
}

async function testTone() {
  await engine.unlock();
  engine.makeTone();
  const index = player.addTrack(engine.toneUri(), "Test tone", "Ampinator", "Generated", 4000);
  await startIndex(index, true);
}

async function takeFiles(list: FileList | File[], playNow = true) {
  const found = await songsFromList(list);
  for (const file of found.skins) {
    const bytes = new Uint8Array(await file.arrayBuffer());
    applySkin(bytes, skinTitle(file.name), file.name);
  }
  for (const file of found.milks) {
    if (!presets.some((preset) => preset.name === file.name)) presets.push({ name: file.name, text: await file.text() });
    presetIndex = presets.findIndex((preset) => preset.name === file.name);
    if (presetIndex < 0) presetIndex = 0;
    milk.load(presets[presetIndex].text);
    library.setPresets(presetItems());
  }
  if (found.skins.length || found.milks.length) await persistImports();
  if (found.songs.length) await enqueue(found.songs, playNow && player.status() !== "PLAYING");
  rebuildSkinCards();
  draw();
}

async function enqueue(list: Song[], playNow: boolean) {
  let first = -1;
  for (const song of list) {
    songs.set(song.uri, song);
    let index = trackIndex(song.uri);
    if (index < 0) index = player.addTrack(song.uri, song.title, song.artist, song.album, song.durationMs || 0);
    if (first < 0) first = index;
  }
  library.setSongs([...songs.values()]);
  draw();
  rememberPlaylist(true);
  void fillDetails(list);
  if (playNow && first >= 0) await startIndex(first, false);
  void hydrate(list);
}

const FREE_URI = "ampinator:take-a-leap";

interface SavedTrack {
  uri: string;
  title: string;
  artist: string;
  album: string;
  folder: string;
  durationMs: number;
  blob?: Blob;
}

interface SavedPlaylist {
  tracks: SavedTrack[];
  current: number;
}

function asPlaylist(raw: unknown): SavedPlaylist | undefined {
  if (raw == null) return undefined;
  if (Array.isArray(raw)) {
    const tracks = raw.filter((item): item is string => typeof item === "string").map((uri) => ({
      uri,
      title: "",
      artist: "",
      album: "",
      folder: "",
      durationMs: 0,
    }));
    return { tracks, current: tracks.length ? 0 : -1 };
  }
  if (typeof raw !== "object" || !Array.isArray((raw as SavedPlaylist).tracks)) return undefined;
  const saved = raw as SavedPlaylist;
  return { tracks: saved.tracks, current: typeof saved.current === "number" ? saved.current : 0 };
}

async function loadFreeSong(): Promise<Song> {
  const base = import.meta.env.BASE_URL;
  const response = await fetch(`${base}music/take-a-leap.mp3`);
  if (!response.ok) throw new Error("free song missing");
  const file = new File([await response.arrayBuffer()], "Take a Leap.mp3", { type: "audio/mpeg" });
  const song: Song = {
    uri: FREE_URI,
    title: "Take a Leap",
    artist: "manpage",
    album: "Free song",
    folder: "Suno",
    file,
    durationMs: 0,
  };
  songs.set(song.uri, song);
  library.setSongs([...songs.values()]);
  return song;
}

async function filesWeCanReread(): Promise<Map<string, File>> {
  const found = new Map<string, File>();
  const handles = await idbGet<FileSystemFileHandle[]>("fileHandles") ?? [];
  for (const handle of handles) {
    try {
      const perm = await handle.queryPermission?.({ mode: "read" });
      if (perm && perm !== "granted") continue;
      const file = await handle.getFile();
      found.set(file.name, file);
    } catch {
      /* permission or handle is gone */
    }
  }
  const dir = await idbGet<FileSystemDirectoryHandle>("dir");
  if (!dir?.queryPermission) return found;
  try {
    const perm = await dir.queryPermission({ mode: "read" });
    if (perm !== "granted") return found;
    for (const file of await walkDirectory(dir)) found.set(file.webkitRelativePath || file.name, file);
  } catch {
    /* folder permission is not granted yet */
  }
  return found;
}

function showStopped(index: number) {
  const at = index >= 0 && index < player.trackCount() ? index : 0;
  if (player.trackCount() === 0) return;
  player.playAt(at);
  player.stop();
  const track = player.track(at);
  if (track.uri) library.setCurrent(track.uri);
}

async function restoreListening() {
  const free = await loadFreeSong();
  const saved = asPlaylist(await idbGet<unknown>("playlist"));
  if (!saved) {
    player.addTrack(free.uri, free.title, free.artist, free.album, 0);
    rememberPlaylist();
    const started = await tryAutoplay(trackIndex(free.uri));
    void fillDetails([free]);
    void hydrate([free]);
    debug.autoplay = started ? "playing" : "blocked";
    if (!started) armFirstGesture(trackIndex(free.uri));
    publishPlaylist();
    return;
  }
  const readable = await filesWeCanReread();
  const restored: Song[] = [];
  const missing: string[] = [];
  for (const track of saved.tracks) {
    if (!track?.uri || track.uri === engine.toneUri()) continue;
    if (track.uri === FREE_URI) {
      restored.push(free);
      continue;
    }
    const blob = track.blob;
    const backed = blob && blob.size > 0 ? blob : readable.get(track.uri);
    if (!backed) {
      missing.push(track.title || track.uri);
      continue;
    }
    const name = track.uri.split("/").pop() || "audio";
    const file = backed instanceof File ? backed : new File([backed], name, { type: backed.type || "audio/mpeg" });
    restored.push({
      uri: track.uri,
      title: track.title || titleFromName(name),
      artist: track.artist || "",
      album: track.album || "",
      folder: track.folder || "",
      file,
      durationMs: track.durationMs || 0,
    });
  }
  for (const song of restored) {
    songs.set(song.uri, song);
    if (trackIndex(song.uri) < 0) player.addTrack(song.uri, song.title, song.artist, song.album, song.durationMs || 0);
  }
  library.setSongs([...songs.values()]);
  const currentUri = saved.tracks[saved.current]?.uri ?? "";
  if (player.trackCount() > 0) showStopped(trackIndex(currentUri));
  void fillDetails(restored);
  void hydrate(restored.some((song) => song.uri === free.uri) ? restored : [free, ...restored]);
  debug.autoplay = "kept";
  debug.unrestored = missing;
  holdSaved = missing.length > 0;
  publishPlaylist();
}

async function tryAutoplay(index: number): Promise<boolean> {
  if (index < 0) return false;
  if (engine.ctx.state !== "running") {
    const resume = engine.ctx.resume().then(() => undefined).catch(() => undefined);
    await Promise.race([resume, new Promise((resolve) => window.setTimeout(resolve, 300))]);
  }
  if (engine.ctx.state !== "running") return false;
  await startIndex(index, false);
  return engine.playing;
}

function armFirstGesture(index: number) {
  const start = () => {
    window.removeEventListener("pointerdown", start, true);
    window.removeEventListener("keydown", start, true);
    void startIndex(index, false).then(() => {
      debug.autoplay = "gesture";
      publishPlaylist();
    });
  };
  window.addEventListener("pointerdown", start, true);
  window.addEventListener("keydown", start, true);
}

function publishPlaylist() {
  const titles: string[] = [];
  for (let i = 0; i < player.trackCount(); i++) titles.push(player.track(i).title);
  debug.playlist = titles;
  debug.current = player.currentIndex();
  debug.status = player.status();
}

function snapshotPlaylist(): SavedPlaylist {
  const tracks: SavedTrack[] = [];
  for (let i = 0; i < player.trackCount(); i++) {
    const track = player.track(i);
    if (!track.uri || track.uri === engine.toneUri()) continue;
    const song = songs.get(track.uri);
    const item: SavedTrack = {
      uri: track.uri,
      title: song?.title || track.title,
      artist: song?.artist || track.artist,
      album: song?.album || track.album,
      folder: song?.folder || "",
      durationMs: track.durationMs || song?.durationMs || 0,
    };
    if (track.uri !== FREE_URI && song?.file) item.blob = song.file;
    tracks.push(item);
  }
  const current = player.currentIndex();
  return { tracks, current: current >= 0 ? current : tracks.length ? 0 : -1 };
}

function withoutAudio(saved: SavedPlaylist): SavedPlaylist {
  return { current: saved.current, tracks: saved.tracks.map((track) => ({ ...track, blob: undefined })) };
}

let holdSaved = false;

function rememberPlaylist(fromUser = false) {
  if (fromUser) holdSaved = false;
  if (restoring || !readyToSave || holdSaved) return;
  const saved = snapshotPlaylist();
  idbPutNow("playlist", saved, () => {
    idbPutNow("playlist", withoutAudio(saved));
    debug.playlistStored = "names-only";
  });
  publishPlaylist();
}

window.addEventListener("pagehide", () => rememberPlaylist());
document.addEventListener("visibilitychange", () => {
  if (document.visibilityState === "hidden") rememberPlaylist();
});

async function fillDetails(list: Song[]) {
  for (const song of list) {
    if (extOf(song.file.name) === "mp3" || extOf(song.uri) === "mp3") {
      const head = new Uint8Array(await song.file.slice(0, 128 * 1024).arrayBuffer());
      const tags = readId3(head);
      if (tags.title) song.title = tags.title;
      if (tags.artist) song.artist = tags.artist;
      if (tags.album) song.album = tags.album;
    }
    const index = trackIndex(song.uri);
    const known = index >= 0 ? player.track(index).durationMs : 0;
    if (known) song.durationMs = known;
    else {
      const ms = await peekDurationMs(song.file);
      if (ms) {
        song.durationMs = ms;
        if (index >= 0) player.learnDuration(index, ms);
      }
    }
    library.setSongs([...songs.values()]);
    draw();
  }
}

async function hydrate(list: Song[]) {
  for (const song of list) {
    const index = trackIndex(song.uri);
    if (!engine.has(song.uri)) {
      try {
        await engine.decode(song.uri, await song.file.arrayBuffer());
      } catch {
        if (index >= 0) player.markUnplayable(index);
      }
    }
    const decoded = engine.durationMs(song.uri);
    if (index >= 0) song.durationMs = player.track(index).durationMs || decoded || song.durationMs;
    else if (decoded) song.durationMs = decoded;
    library.setSongs([...songs.values()]);
    draw();
  }
}

function trackIndex(uri: string): number {
  for (let i = 0; i < player.trackCount(); i++) if (player.track(i).uri === uri) return i;
  return -1;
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

async function openFiles() {
  const picker = (window as Window & {
    showOpenFilePicker?: (options?: { multiple?: boolean }) => Promise<FileSystemFileHandle[]>;
  }).showOpenFilePicker;
  if (picker) {
    try {
      const handles = await picker({ multiple: true });
      const existing = await idbGet<FileSystemFileHandle[]>("fileHandles") ?? [];
      await idbSet("fileHandles", [...existing, ...handles]);
      const files: File[] = [];
      for (const handle of handles) files.push(await handle.getFile());
      await takeFiles(files);
    } catch {
      /* picker dismissed */
    }
    return;
  }
  fileInput.accept = "audio/*,.wsz,.milk,.m3u";
  fileInput.click();
}

function applySkin(bytes: Uint8Array, title: string, key = title) {
  const files = unzip(bytes);
  player.beginFiles();
  for (const file of files) player.addFile(file.name, file.data);
  const warnings = player.finishSkin(title, true);
  activeSkin = title;
  activeSkinKey = key;
  if (warnings) debug.skinWarnings = warnings;
  else debug.skinWarnings = "";
  skinBytes.set(key, { title, bytes });
  library.active = title;
  rememberNow();
  if (bundledSkinKeys.size > 0 && !bundledSkinKeys.has(key)) void persistImports();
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
    cards.push({ name, title: stored.title, image: preview(stored.bytes, stored.title), bundled: bundledSkinKeys.has(name) });
  }
  library.setSkins(cards, activeSkin);
}

function loadPreset(index: number) {
  if (!presets.length) return;
  presetIndex = (index + presets.length) % presets.length;
  milk.load(presets[presetIndex].text);
  library.setPresets(presetItems());
  rememberNow();
  if (menuOpen) renderMenu();
}

function presetItems() {
  return presets.map((preset, index) => ({ name: preset.name, current: index === presetIndex }));
}

function openEqPresets(spot: Spot) {
  const names = list(player.presetNames());
  showFlyout(spot.left, spot.bottom + 4, names.map((name) => ({
    label: name,
    on: name === eqPresetName,
    run: () => applyEqPreset(name),
  })));
}

function applyEqPreset(name: string) {
  const names = list(player.presetNames());
  const index = names.indexOf(name);
  if (index < 0) return;
  eqPresetIndex = index;
  eqPresetName = name;
  player.applyPreset(name);
  engine.applyKnobs();
  rememberNow();
  draw();
}

function openVisPresetMenu(x: number, y: number) {
  showFlyout(x, y, presets.map((preset, index) => ({
    label: preset.name,
    on: index === presetIndex,
    run: () => loadPreset(index),
  })));
}

let layers = 0;
let ignoreHistory = 0;
let fromHistory = false;

function layerCount(): number {
  let count = 0;
  if (full) count++;
  if (!libraryEl.hidden) count++;
  if (!menu.hidden) count++;
  if (!flyout.hidden) count++;
  return count;
}

function noteChrome() {
  if (fromHistory) return;
  const now = layerCount();
  if (now === layers) return;
  if (now > layers) {
    const add = now - layers;
    layers = now;
    for (let i = 0; i < add; i++) history.pushState({ ampLayer: layers }, "");
    return;
  }
  const drop = layers - now;
  layers = now;
  ignoreHistory += drop;
  history.go(-drop);
}

function closeTop(): boolean {
  fromHistory = true;
  try {
    if (!flyout.hidden) {
      closeFlyout();
      return true;
    }
    if (!menu.hidden) {
      closeMenu();
      return true;
    }
    if (!libraryEl.hidden) {
      library.close();
      return true;
    }
    if (full) {
      void toggleFull();
      return true;
    }
    return false;
  } finally {
    fromHistory = false;
  }
}

function androidChrome(): boolean {
  return /Android/i.test(navigator.userAgent) && /Chrome|CriOS/i.test(navigator.userAgent);
}

function armBackStack() {
  if (!androidChrome() || layerCount() > 0) return;
  const state = history.state as { ampHold?: boolean; ampLayer?: number } | null;
  if (state?.ampHold || state?.ampLayer) return;
  for (let i = 0; i < 16; i++) history.pushState({ ampHold: true }, "");
}

function dismissLayer() {
  if (!libraryEl.hidden && flyout.hidden && menu.hidden && !full && library.stepBack()) return;
  if (layerCount() === 0) return;
  if (layers > 0) history.back();
  else closeTop();
}

window.addEventListener("popstate", () => {
  if (ignoreHistory > 0) {
    ignoreHistory--;
    return;
  }
  if (!libraryEl.hidden && flyout.hidden && menu.hidden && !full && library.stepBack()) {
    history.pushState({ ampLayer: layers }, "");
    return;
  }
  if (closeTop()) layers = layerCount();
});

window.addEventListener("pointerdown", () => {
  armBackStack();
  void engine.unlockSpeaker();
}, true);
window.addEventListener("touchstart", () => armBackStack(), { capture: true, passive: true });
window.addEventListener("keydown", () => armBackStack(), true);

function showFlyout(x: number, y: number, items: { label: string; on: boolean; run: () => void }[]) {
  flyout.hidden = false;
  flyout.style.left = `${Math.max(8, Math.min(x, window.innerWidth - 280))}px`;
  flyout.style.top = `${Math.max(8, Math.min(y, window.innerHeight - 220))}px`;
  flyout.replaceChildren();
  for (const item of items) {
    const el = document.createElement("button");
    el.type = "button";
    el.className = item.on ? "on" : "";
    el.textContent = (item.on ? "● " : "") + item.label;
    el.addEventListener("click", (event) => {
      event.stopPropagation();
      item.run();
      closeFlyout();
    });
    flyout.append(el);
  }
  noteChrome();
}

function closeFlyout() {
  flyout.hidden = true;
  flyout.replaceChildren();
  noteChrome();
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
  closeFlyout();
  noteChrome();
}

function editPlaylist(change: () => void) {
  change();
  if (player.status() !== "PLAYING") engine.stop();
  rememberPlaylist(true);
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
  noteChrome();
}

function renderMenu() {
  const rows: [string, () => void][] = [
    ["OPEN FILES", () => { fileInput.accept = "audio/*,.wsz,.milk,.m3u"; fileInput.click(); }],
    ["OPEN FOLDER", () => void openFolder()],
    ["LIBRARY", () => {
      library.open();
      noteChrome();
    }],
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
  noteChrome();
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
  const playing = player.status() === "PLAYING";
  navigator.mediaSession.playbackState = playing ? "playing" : "paused";
  const duration = player.durationMs() / 1000;
  const position = Math.max(0, engine.positionMs() / 1000);
  if (playing && duration > 0 && "setPositionState" in navigator.mediaSession) {
    try {
      navigator.mediaSession.setPositionState({
        duration,
        playbackRate: 1,
        position: Math.min(position, Math.max(0, duration - 0.1)),
      });
    } catch {
      /* position is ahead of the duration the session has */
    }
  }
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
