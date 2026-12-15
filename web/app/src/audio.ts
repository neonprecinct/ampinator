import type { WebPlayer } from "phosphor-core";

const TONE = "tone:test";

export class Engine {
  readonly ctx: AudioContext;
  private readonly preamp: GainNode;
  private readonly bands: BiquadFilterNode[] = [];
  private readonly panner: StereoPannerNode;
  private readonly volume: GainNode;
  readonly analyser: AnalyserNode;
  private tap: AudioWorkletNode | null = null;
  private source: AudioBufferSourceNode | null = null;
  private speaker: HTMLAudioElement | null = null;
  private speakerOn = false;
  private speakerUnlocked = false;
  private speakerUrl = "";
  private urls = new Map<string, string>();
  private buffers = new Map<string, AudioBuffer>();
  private sizes = new Map<string, number>();
  private pcm: Float32Array[] = [];
  private startedAt = 0;
  private offset = 0;
  private uri = "";
  playing = false;
  kbpsLabel = "";
  khzLabel = "";

  constructor(private readonly player: WebPlayer) {
    this.ctx = new AudioContext();
    this.preamp = this.ctx.createGain();
    let node: AudioNode = this.preamp;
    for (let i = 0; i < 10; i++) {
      const band = this.ctx.createBiquadFilter();
      band.type = "peaking";
      band.frequency.value = this.player.bandHz(i);
      band.Q.value = 1.41;
      node.connect(band);
      this.bands.push(band);
      node = band;
    }
    this.panner = this.ctx.createStereoPanner();
    this.volume = this.ctx.createGain();
    this.analyser = this.ctx.createAnalyser();
    this.analyser.fftSize = 2048;
    this.analyser.minDecibels = -90;
    this.analyser.maxDecibels = -10;
    this.analyser.smoothingTimeConstant = 0.75;
    node.connect(this.panner);
    this.panner.connect(this.volume);
    this.volume.connect(this.analyser);
    this.applyKnobs();
    this.ctx.addEventListener("statechange", () => {
      if (this.ctx.state === "suspended" && this.playing) this.handOff();
    });
  }

  async unlock(): Promise<void> {
    if (this.ctx.state !== "running") await this.ctx.resume();
    if (!this.tap) {
      try {
        await this.ctx.audioWorklet.addModule(`${import.meta.env.BASE_URL}pcm-tap.js`);
      } catch (err) {
        console.warn("pcm tap unavailable", err);
        return;
      }
      this.tap = new AudioWorkletNode(this.ctx, "pcm-tap");
      this.volume.connect(this.tap);
      this.tap.port.onmessage = (event: MessageEvent<Float32Array>) => {
        this.pcm.push(event.data);
        if (this.pcm.length > 32) this.pcm.splice(0, this.pcm.length - 32);
      };
    }
  }

  drainPcm(): Float32Array {
    let count = 0;
    for (const chunk of this.pcm) count += chunk.length;
    const out = new Float32Array(count);
    let offset = 0;
    for (const chunk of this.pcm) {
      out.set(chunk, offset);
      offset += chunk.length;
    }
    this.pcm = [];
    return out;
  }

  bars(): string {
    const bins = new Uint8Array(this.analyser.frequencyBinCount);
    this.analyser.getByteFrequencyData(bins);
    const levels: number[] = [];
    const used = Math.max(8, Math.floor(bins.length * 0.5));
    for (let i = 0; i < 19; i++) {
      const start = Math.floor((i / 19) ** 1.35 * used);
      const end = Math.max(start + 1, Math.floor(((i + 1) / 19) ** 1.35 * used));
      let sum = 0;
      let n = 0;
      for (let k = start; k < end && k < bins.length; k++) {
        sum += bins[k];
        n++;
      }
      const avg = n ? sum / n : 0;
      levels.push(Math.max(0, Math.min(16, Math.round((avg / 200) * 16))));
    }
    return levels.join(",");
  }

  wave(): string {
    const bins = new Uint8Array(this.analyser.fftSize);
    this.analyser.getByteTimeDomainData(bins);
    const samples: number[] = [];
    for (let i = 0; i < 76; i++) {
      const sample = bins[Math.floor((i * bins.length) / 76)] ?? 128;
      samples.push(sample - 128);
    }
    return samples.join(",");
  }

    remember(uri: string, buffer: AudioBuffer) {
    this.buffers.set(uri, buffer);
    const index = this.indexOf(uri);
    if (index >= 0) this.player.learnDuration(index, Math.round(buffer.duration * 1000));
  }

  has(uri: string): boolean {
    return this.buffers.has(uri);
  }

  makeTone(): AudioBuffer {
    const rate = this.ctx.sampleRate;
    const seconds = 4;
    const buffer = this.ctx.createBuffer(2, Math.floor(rate * seconds), rate);
    const beats = [0, 0.5, 1, 1.5, 2, 2.5, 3, 3.5];
    const notes = [220, 277.18, 329.63, 440, 329.63, 277.18, 220, 329.63];
    for (let channel = 0; channel < 2; channel++) {
      const data = buffer.getChannelData(channel);
      for (let i = 0; i < beats.length; i++) {
        const start = Math.floor(beats[i] * rate);
        const freq = notes[i] * (channel === 0 ? 1 : 1.004);
        for (let n = 0; n < rate * 0.42 && start + n < data.length; n++) {
          const t = n / rate;
          const env = Math.sin(Math.min(1, t / 0.42) * Math.PI) * Math.exp(-2.4 * t);
          data[start + n] += Math.sin(2 * Math.PI * freq * t) * 0.22 * env;
        }
      }
    }
    this.buffers.set(TONE, buffer);
    for (let channel = 0; channel < 2; channel++) {
      const data = buffer.getChannelData(channel);
      for (let n = 0; n < data.length; n++) {
        const t = n / rate;
        data[n] += Math.sin(2 * Math.PI * (channel === 0 ? 110 : 165) * t) * 0.08;
      }
    }
    this.sizes.set(TONE, Math.round(buffer.duration * buffer.sampleRate * buffer.numberOfChannels * 2));
    return buffer;
  }

  toneUri(): string {
    return TONE;
  }

  durationMs(uri: string): number {
    const buffer = this.buffers.get(uri);
    return buffer ? Math.round(buffer.duration * 1000) : 0;
  }

  async decode(uri: string, bytes: ArrayBuffer): Promise<void> {
    const stored = bytes.slice(0);
    const previous = this.urls.get(uri);
    if (previous) URL.revokeObjectURL(previous);
    this.urls.set(uri, URL.createObjectURL(new Blob([stored])));
    const buffer = await this.ctx.decodeAudioData(stored.slice(0));
    this.buffers.set(uri, buffer);
    this.sizes.set(uri, bytes.byteLength);
    this.publishFormat(uri, buffer);
    this.player.learnDuration(this.indexOf(uri), Math.round(buffer.duration * 1000));
  }

  /** Start the element during a tap so Android can keep it after the screen locks. */
  async unlockSpeaker(): Promise<void> {
    if (!this.playing) return;
    this.followOnElement();
  }

  /**
   * The element is already playing. Raising its volume does not need a new
   * play() call, which Chrome would reject once the screen is locking.
   */
  handOff(): void {
    if (!this.playing) return;
    const audio = this.speaker;
    if (!audio || !this.urls.get(this.uri)) return;
    this.speakerOn = true;
    audio.muted = false;
    audio.volume = this.userVolume();
    this.volume.gain.value = 0;
    if (audio.paused) void audio.play().catch(() => undefined);
  }

  handBack(): void {
    if (!this.speakerOn || !this.speaker) return;
    this.offset = this.speaker.currentTime || this.offset;
    this.speaker.volume = 0;
    this.speakerOn = false;
    this.applyKnobs();
    if (this.playing) this.playCurrent(this.uri === TONE);
  }

  private publishFormat(uri: string, buffer: AudioBuffer) {
    const stored = this.sizes.get(uri);
    const byteLength = stored && stored > 0
      ? stored
      : Math.round(buffer.duration * buffer.sampleRate * buffer.numberOfChannels * 2);
    const durationMs = Math.round(buffer.duration * 1000);
    this.player.setFormat(buffer.sampleRate, buffer.numberOfChannels, byteLength, durationMs);
    const khz = Math.round(buffer.sampleRate / 1000);
    const kbps = Math.max(1, Math.round((byteLength * 8) / durationMs));
    this.khzLabel = khz > 0 ? String(khz) : "";
    this.kbpsLabel = String(kbps).slice(0, 3);
  }

  playCurrent(loop = false) {
    const index = this.player.currentIndex();
    const track = this.player.track(index);
    if (track.index < 0) return;
    const buffer = this.buffers.get(track.uri);
    if (!buffer) return;
    this.publishFormat(track.uri, buffer);
    this.stopSource();
    const source = this.ctx.createBufferSource();
    source.buffer = buffer;
    source.loop = loop;
    source.connect(this.preamp);
    source.connect(this.analyser);
    const offset = Math.min(this.offset, Math.max(0, buffer.duration - 0.05));
    source.start(0, offset);
    this.startedAt = this.ctx.currentTime - offset;
    this.source = source;
    this.uri = track.uri;
    this.playing = true;
    source.onended = () => {
      if (this.speakerOn || this.source !== source || source.loop) return;
      this.playing = false;
      this.offset = 0;
      this.player.onEnded();
      if (this.player.status() === "PLAYING") this.playCurrent(false);
    };
    this.followOnElement();
  }

  private userVolume(): number {
    return Math.max(0, Math.min(1, this.player.volume() / 100));
  }

  /** Keep an audio element in the playing state for the whole song, not only after hide. */
  private followOnElement() {
    const url = this.urls.get(this.uri);
    if (!url) return;
    const audio = this.ensureSpeaker();
    audio.loop = this.uri === TONE;
    const start = () => {
      if (this.uri !== trackUri) return;
      if (Number.isFinite(audio.duration) && audio.duration > 0) {
        const at = Math.min(this.speakerOn ? audio.currentTime : this.positionSec(), Math.max(0, audio.duration - 0.05));
        if (Math.abs(audio.currentTime - at) > 0.4) audio.currentTime = at;
      }
      audio.muted = false;
      audio.volume = this.userVolume();
      void audio.play().then(() => {
        this.speakerUnlocked = true;
      }).catch(() => undefined);
    };
    const trackUri = this.uri;
    if (this.speakerUrl !== url) {
      this.speakerUrl = url;
      audio.src = url;
      audio.addEventListener("loadedmetadata", start, { once: true });
    } else start();
  }

  pause() {
    if (!this.playing && !this.speakerOn) return;
    this.offset = this.positionSec();
    if (this.speaker) this.speaker.pause();
    this.speakerOn = false;
    this.stopSource();
    this.playing = false;
  }

  stop() {
    this.offset = 0;
    if (this.speaker) this.speaker.pause();
    this.speakerOn = false;
    this.stopSource();
    this.playing = false;
  }

  seek(ms: number) {
    this.offset = Math.max(0, ms / 1000);
    if (this.playing) this.playCurrent(this.uri === TONE);
  }

  positionMs(): number {
    return Math.round(this.positionSec() * 1000);
  }

  applyKnobs() {
    const on = this.player.eqEnabled();
    const pre = on ? this.player.sliderDb(this.player.eqSlider(0)) : 0;
    this.preamp.gain.value = Math.pow(10, pre / 20);
    for (let i = 0; i < this.bands.length; i++) {
      this.bands[i].gain.value = on ? this.player.sliderDb(this.player.eqSlider(i + 1)) : 0;
    }
    this.panner.pan.value = this.player.balance() / 100;
    // The audio element is what Android keeps playing. The Web Audio graph stays
    // silent so the song is not heard twice.
    this.volume.gain.value = 0;
    if (this.speaker) this.speaker.volume = this.userVolume();
  }

  private positionSec(): number {
    if (this.speakerOn && this.speaker) return Math.max(0, this.speaker.currentTime || 0);
    if (!this.playing) return this.offset;
    return Math.max(0, this.ctx.currentTime - this.startedAt);
  }

  private ensureSpeaker(): HTMLAudioElement {
    if (this.speaker) return this.speaker;
    const audio = document.createElement("audio");
    audio.preload = "auto";
    audio.setAttribute("playsinline", "");
    audio.style.display = "none";
    document.body.append(audio);
    audio.addEventListener("ended", () => {
      if (!this.speakerOn) return;
      this.speakerOn = false;
      this.playing = false;
      this.offset = 0;
      this.player.onEnded();
      if (this.player.status() === "PLAYING") this.playCurrent(this.uri === TONE);
    });
    this.speaker = audio;
    return audio;
  }

  private stopSource() {
    if (!this.source) return;
    const source = this.source;
    this.source = null;
    source.onended = null;
    try {
      source.stop();
    } catch {
      /* already stopped */
    }
    source.disconnect();
  }

  private indexOf(uri: string): number {
    for (let i = 0; i < this.player.trackCount(); i++) {
      if (this.player.track(i).uri === uri) return i;
    }
    return -1;
  }
}

