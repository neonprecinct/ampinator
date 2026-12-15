declare module "phosphor-core" {
  export class RgbaImage {
    width: number;
    height: number;
    rgba: Int8Array;
  }
  export class WindowFrame {
    id: string;
    skinW: number;
    skinH: number;
    x: number;
    y: number;
    w: number;
    h: number;
    rgba: Int8Array;
  }
  export class Spot {
    control: string;
    extra: number;
    left: number;
    top: number;
    right: number;
    bottom: number;
  }
  export class PlayerFrame {
    windows: WindowFrame[];
    spots: Spot[];
    interiorLeft: number;
    interiorTop: number;
    interiorRight: number;
    interiorBottom: number;
    hasInterior: boolean;
  }
  export class TrackView {
    index: number;
    uri: string;
    title: string;
    artist: string;
    album: string;
    durationMs: number;
    current: boolean;
    selected: boolean;
    playable: boolean;
  }
  export class WebPlayer {
    beginFiles(): void;
    addFile(name: string, data: Int8Array): void;
    finishSkin(title: string, activate: boolean): string;
    previewMain(title: string): RgbaImage;
    frame(width: number, height: number, landscape: boolean): PlayerFrame;
    hit(x: number, y: number, width: number, height: number, landscape: boolean): Spot;
    addTrack(uri: string, title: string, artist: string, album: string, durationMs: number): number;
    playAt(index: number): void;
    play(): void;
    pause(): void;
    stop(): void;
    next(): void;
    previous(): void;
    onEnded(): void;
    seekTo(ms: number): void;
    notePosition(ms: number): void;
    learnDuration(index: number, ms: number): void;
    markUnplayable(index: number): void;
    move(from: number, to: number): void;
    selectAll(): void;
    selectNone(): void;
    invertSelection(): void;
    removeSelected(): void;
    cropPlaylist(): void;
    clearPlaylist(): void;
    removeDuplicates(): void;
    sortByTitle(): void;
    trackCount(): number;
    track(index: number): TrackView;
    currentIndex(): number;
    positionMs(): number;
    durationMs(): number;
    status(): string;
    shuffleOn(): boolean;
    toggleShuffle(): boolean;
    repeatMode(): string;
    cycleRepeat(): string;
    volume(): number;
    setVolume(value: number): void;
    balance(): number;
    setBalance(value: number): void;
    eqEnabled(): boolean;
    setEqEnabled(on: boolean): void;
    toggleEq(): void;
    eqSlider(index: number): number;
    setEqSlider(index: number, value: number): void;
    presetNames(): string[];
    applyPreset(name: string): boolean;
    bandHz(index: number): number;
    sliderDb(slider: number): number;
    setBars(packed: string): void;
    setWave(packed: string): void;
    cycleAnalyzer(): string;
    analyzerMode(): string;
    setFormat(sampleRate: number, channelCount: number, byteLength: number, durationMs: number): void;
    setPressed(name: string, extra: number): void;
    clearPressed(): void;
    toggleEqWindow(): void;
    togglePlaylistWindow(): void;
    toggleShadeMain(): void;
    toggleShadeEq(): void;
    wheel(dy: number, width: number, height: number, landscape: boolean): void;
    scrollBy(rows: number, width: number, height: number, landscape: boolean): void;
    displayTitle(): string;
    displayArtist(): string;
    displayAlbum(): string;
  }
}
