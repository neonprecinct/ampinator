import { unzipSync } from "fflate";

const AUDIO = new Set(["mp3", "flac", "ogg", "opus", "wav", "aac", "m4a", "mp4", "m4b"]);

export function extOf(name: string): string {
  const base = name.split("/").pop() ?? name;
  const dot = base.lastIndexOf(".");
  if (dot <= 0) return "";
  return base.slice(dot + 1).toLowerCase();
}

export function isAudio(name: string): boolean {
  return AUDIO.has(extOf(name));
}

export function unzip(bytes: Uint8Array): { name: string; data: Int8Array }[] {
  const files = unzipSync(bytes);
  return Object.entries(files).map(([name, data]) => ({
    name,
    data: new Int8Array(data.buffer, data.byteOffset, data.byteLength),
  }));
}

export interface Tags {
  title: string;
  artist: string;
  album: string;
}

export function readId3(data: Uint8Array): Partial<Tags> {
  if (data.length < 10 || data[0] !== 0x49 || data[1] !== 0x44 || data[2] !== 0x33) return {};
  const version = data[3];
  const tagSize = synchsafe(data, 6);
  let offset = 10;
  if (data[5] & 0x40 && offset + 4 < data.length) offset += synchsafe(data, offset);
  const end = Math.min(data.length, 10 + tagSize);
  const out: Partial<Tags> = {};
  while (offset + 10 < end) {
    const id = String.fromCharCode(data[offset], data[offset + 1], data[offset + 2], data[offset + 3]);
    if (id.charCodeAt(0) === 0) break;
    const frameSize = version >= 4
      ? synchsafe(data, offset + 4)
      : ((data[offset + 4] << 24) | (data[offset + 5] << 16) | (data[offset + 6] << 8) | data[offset + 7]) >>> 0;
    const start = offset + 10;
    if (frameSize <= 0 || start + frameSize > data.length) break;
    if (id === "TIT2" || id === "TPE1" || id === "TALB") {
      const text = decodeText(data.subarray(start, start + frameSize));
      if (id === "TIT2") out.title = text;
      if (id === "TPE1") out.artist = text;
      if (id === "TALB") out.album = text;
    }
    offset = start + frameSize;
  }
  return out;
}

function synchsafe(data: Uint8Array, offset: number): number {
  return ((data[offset] & 0x7f) << 21) | ((data[offset + 1] & 0x7f) << 14) |
    ((data[offset + 2] & 0x7f) << 7) | (data[offset + 3] & 0x7f);
}

function decodeText(frame: Uint8Array): string {
  if (frame.length === 0) return "";
  const enc = frame[0];
  const body = frame.subarray(1);
  try {
    if (enc === 0) return new TextDecoder("iso-8859-1").decode(body).replace(/\0+$/, "");
    if (enc === 1) return new TextDecoder("utf-16").decode(body).replace(/\0+$/, "");
    if (enc === 2) return new TextDecoder("utf-16be").decode(body).replace(/\0+$/, "");
    return new TextDecoder("utf-8").decode(body).replace(/\0+$/, "");
  } catch {
    return "";
  }
}

export function titleFromName(name: string): string {
  const base = (name.split("/").pop() ?? name).replace(/\.[^.]+$/, "");
  return base.replace(/[_]+/g, " ").trim() || "Untitled";
}

let sharedDb: Promise<IDBDatabase> | null = null;
let openDb: IDBDatabase | null = null;

function db(): Promise<IDBDatabase> {
  if (openDb) return Promise.resolve(openDb);
  if (!sharedDb) {
    sharedDb = new Promise((resolve, reject) => {
      const req = indexedDB.open("phosphor", 1);
      req.onupgradeneeded = () => {
        if (!req.result.objectStoreNames.contains("kv")) req.result.createObjectStore("kv");
      };
      req.onerror = () => {
        sharedDb = null;
        reject(req.error);
      };
      req.onsuccess = () => {
        openDb = req.result;
        openDb.onversionchange = () => {
          openDb?.close();
          openDb = null;
          sharedDb = null;
        };
        resolve(openDb);
      };
    });
  }
  return sharedDb;
}

export async function idbSet(key: string, value: unknown): Promise<void> {
  const database = await db();
  await new Promise<void>((resolve, reject) => {
    const tx = database.transaction("kv", "readwrite");
    tx.objectStore("kv").put(value, key);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
    tx.onabort = () => reject(tx.error);
  });
}

export function idbPutNow(key: string, value: unknown, onAbort?: () => void): void {
  if (!openDb) {
    void idbSet(key, value).catch(() => onAbort?.());
    return;
  }
  const tx = openDb.transaction("kv", "readwrite");
  tx.objectStore("kv").put(value, key);
  tx.onabort = () => onAbort?.();
}

export async function idbGet<T>(key: string): Promise<T | undefined> {
  const database = await db();
  return new Promise<T | undefined>((resolve, reject) => {
    const tx = database.transaction("kv", "readonly");
    const req = tx.objectStore("kv").get(key);
    req.onsuccess = () => resolve(req.result as T | undefined);
    req.onerror = () => reject(req.error);
  });
}

export interface Song {
  uri: string;
  title: string;
  artist: string;
  album: string;
  folder: string;
  file: File;
  durationMs: number;
}

export async function peekDurationMs(file: File): Promise<number> {
  if (extOf(file.name) !== "wav") return 0;
  const head = new Uint8Array(await file.slice(0, 4096).arrayBuffer());
  if (head.length < 44) return 0;
  const id = (offset: number, size: number) => String.fromCharCode(...head.subarray(offset, offset + size));
  if (id(0, 4) !== "RIFF" || id(8, 4) !== "WAVE") return 0;
  const u32 = (offset: number) => head[offset] | (head[offset + 1] << 8) | (head[offset + 2] << 16) | (head[offset + 3] << 24);
  let offset = 12;
  let byteRate = 0;
  let dataSize = 0;
  while (offset + 8 <= head.length) {
    const chunk = id(offset, 4);
    const size = u32(offset + 4);
    if (chunk === "fmt " && offset + 20 <= head.length) byteRate = u32(offset + 16);
    if (chunk === "data") {
      dataSize = size;
      break;
    }
    offset += 8 + size + (size % 2);
  }
  if (byteRate <= 0 || dataSize <= 0) return 0;
  return Math.round((dataSize / byteRate) * 1000);
}

export async function songsFromList(list: FileList | File[]): Promise<{ songs: Song[]; skins: File[]; milks: File[] }> {
  const songs: Song[] = [];
  const skins: File[] = [];
  const milks: File[] = [];
  for (const file of Array.from(list)) {
    const path = file.webkitRelativePath || file.name;
    const ext = extOf(path);
    if (ext === "wsz") skins.push(file);
    else if (ext === "milk") milks.push(file);
    else if (isAudio(path)) {
      const folder = path.includes("/") ? path.split("/").slice(0, -1).join("/") : "";
      songs.push({
        uri: path,
        title: titleFromName(path),
        artist: "",
        album: "",
        folder,
        file,
        durationMs: 0,
      });
    }
  }
  return { songs, skins, milks };
}

export async function walkDirectory(dir: FileSystemDirectoryHandle, prefix = ""): Promise<File[]> {
  const out: File[] = [];
  for await (const handle of dir.values()) {
    const path = prefix ? `${prefix}/${handle.name}` : handle.name;
    if (handle.kind === "file") {
      const file = await (handle as FileSystemFileHandle).getFile();
      const named = new File([file], handle.name, { type: file.type, lastModified: file.lastModified });
      Object.defineProperty(named, "webkitRelativePath", { value: path });
      out.push(named);
    } else if (handle.kind === "directory") {
      out.push(...await walkDirectory(handle as FileSystemDirectoryHandle, path));
    }
  }
  return out;
}
