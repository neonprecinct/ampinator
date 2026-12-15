type ProjectMModule = {
  _pm_init: (w: number, h: number) => number;
  _pm_load: (ptr: number) => number;
  _pm_pcm: (ptr: number, count: number) => void;
  _pm_render: () => void;
  _malloc: (size: number) => number;
  _free: (ptr: number) => void;
  HEAPU8: Uint8Array;
  HEAPF32: Float32Array;
  canvas: HTMLCanvasElement;
};

type Factory = (options: {
  canvas: HTMLCanvasElement;
  locateFile: (path: string) => string;
}) => Promise<ProjectMModule>;

export class Milk {
  private module: ProjectMModule | null = null;
  private ready = false;
  text = "";
  error = "";

  constructor(private readonly canvas: HTMLCanvasElement) {}

  async prepare(): Promise<void> {
    const base = import.meta.env.BASE_URL;
    try {
      const wasm = await fetch(`${base}projectm/projectm.wasm`);
      if (!wasm.ok) throw new Error("projectM wasm unavailable");
      await wasm.arrayBuffer();
      await import("./generated/projectm.js");
    } catch (err) {
      this.error = err instanceof Error ? err.message : "projectM failed to load";
    }
  }

  async start(width: number, height: number): Promise<boolean> {
    const w = Math.max(16, width | 0);
    const h = Math.max(16, height | 0);
    if (this.ready && this.module) {
      this.module._pm_init(w, h);
      return true;
    }
    try {
      const imported = await import("./generated/projectm.js") as { default: Factory };
      this.module = await imported.default({
        canvas: this.canvas,
        locateFile: (path) => `${import.meta.env.BASE_URL}projectm/${path}`,
        webglContextAttributes: { preserveDrawingBuffer: true, alpha: false, antialias: false },
      });
      const ok = this.module._pm_init(w, h);
      this.ready = ok === 1;
      if (!this.ready) this.error = "projectM did not start";
      else if (this.text) this.load(this.text);
      return this.ready;
    } catch (err) {
      this.error = err instanceof Error ? err.message : "projectM failed to load";
      return false;
    }
  }

  load(text: string): boolean {
    this.text = text;
    if (!this.module || !this.ready) return false;
    const bytes = new TextEncoder().encode(text);
    const ptr = this.module._malloc(bytes.length + 1);
    this.module.HEAPU8.set(bytes, ptr);
    this.module.HEAPU8[ptr + bytes.length] = 0;
    const ok = this.module._pm_load(ptr);
    this.module._free(ptr);
    return ok === 1;
  }

  pcm(samples: Float32Array) {
    if (!this.module || !this.ready || samples.length === 0) return;
    const count = Math.min(samples.length, 576);
    const ptr = this.module._malloc(count * 4);
    this.module.HEAPF32.set(samples.subarray(0, count), ptr >> 2);
    this.module._pm_pcm(ptr, count);
    this.module._free(ptr);
  }

  render() {
    if (!this.module || !this.ready) return;
    this.module._pm_render();
  }

  alive(): boolean {
    return this.ready;
  }
}
