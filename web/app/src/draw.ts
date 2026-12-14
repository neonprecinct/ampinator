import type { PlayerFrame, RgbaImage, WindowFrame } from "phosphor-core";

export function list<T>(value: ArrayLike<T>): T[] {
  return Array.prototype.slice.call(value) as T[];
}

export function paint(canvas: HTMLCanvasElement, frame: PlayerFrame) {
  const ctx = canvas.getContext("2d");
  if (!ctx) return;
  const dpr = window.devicePixelRatio || 1;
  const cssW = canvas.clientWidth;
  const cssH = canvas.clientHeight;
  const bw = Math.max(1, Math.round(cssW * dpr));
  const bh = Math.max(1, Math.round(cssH * dpr));
  if (canvas.width !== bw || canvas.height !== bh) {
    canvas.width = bw;
    canvas.height = bh;
  }
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.imageSmoothingEnabled = false;
  ctx.fillStyle = "#000";
  ctx.fillRect(0, 0, cssW, cssH);
  for (const win of list(frame.windows)) blit(ctx, win);
}

function blit(ctx: CanvasRenderingContext2D, win: WindowFrame) {
  if (win.skinW <= 0 || win.skinH <= 0) return;
  const off = document.createElement("canvas");
  off.width = win.skinW;
  off.height = win.skinH;
  const octx = off.getContext("2d");
  if (!octx) return;
  octx.putImageData(imageData(win.rgba, win.skinW, win.skinH), 0, 0);
  ctx.drawImage(off, win.x, win.y, win.w, win.h);
}

export function imageData(rgba: Int8Array, width: number, height: number): ImageData {
  const bytes = new Uint8ClampedArray(rgba.byteLength);
  bytes.set(new Uint8Array(rgba.buffer, rgba.byteOffset, rgba.byteLength));
  return new ImageData(bytes, width, height);
}

export function drawThumb(canvas: HTMLCanvasElement, image: RgbaImage) {
  canvas.width = image.width;
  canvas.height = image.height;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;
  ctx.putImageData(imageData(image.rgba, image.width, image.height), 0, 0);
}
