import type { RgbaImage } from "phosphor-core";
import { drawThumb } from "./draw";
import type { Song } from "./files";

export interface SkinCard {
  name: string;
  title: string;
  image: RgbaImage;
  bundled: boolean;
}

export interface PresetItem {
  name: string;
  current: boolean;
}

type Tab = "skins" | "songs" | "albums" | "artists" | "folders" | "presets";
type SortKey = "title" | "artist" | "album" | "folder" | "time";

export class LibraryView {
  private tab: Tab = "songs";
  private songs: Song[] = [];
  skins: SkinCard[] = [];
  private presets: PresetItem[] = [];
  active = "AMPINATOR";
  private currentUri = "";
  private query = "";
  private sort: SortKey = "title";
  private openGroup = "";
  onSkin: (card: SkinCard) => void = () => {};
  onSong: (song: Song) => void = () => {};
  onPlaySongs: (songs: Song[]) => void = () => {};
  onAddSongs: (songs: Song[]) => void = () => {};
  onPreset: (name: string) => void = () => {};
  onAddFiles: () => void = () => {};
  onOpenFolder: () => void = () => {};
  onImport: () => void = () => {};
  onImportPreset: () => void = () => {};
  onClose: () => void = () => {};

  constructor(private readonly root: HTMLElement) {}

  setSongs(songs: Song[]) {
    this.songs = songs;
    if (!this.root.hidden) this.render();
  }

  setSkins(skins: SkinCard[], active: string) {
    this.skins = skins;
    this.active = active;
    if (!this.root.hidden) this.render();
  }

  setPresets(presets: PresetItem[]) {
    this.presets = presets;
    if (!this.root.hidden && this.tab === "presets") this.render();
  }

  setCurrent(uri: string) {
    this.currentUri = uri;
    if (!this.root.hidden) this.render();
  }

  open() {
    this.root.hidden = false;
    this.render();
  }

  close() {
    this.root.hidden = true;
  }

  /** Clear a search or a collapsed group. False means the library is at its top. */
  stepBack(): boolean {
    if (this.root.hidden) return false;
    if (this.query) {
      this.query = "";
      this.render();
      return true;
    }
    if (this.openGroup) {
      this.openGroup = "";
      this.render();
      return true;
    }
    return false;
  }

  private render() {
    const query = this.query;
    const sort = this.sort;
    const openGroup = this.openGroup;
    this.root.replaceChildren();
    const top = document.createElement("div");
    top.className = "top";
    const title = document.createElement("h1");
    title.textContent = "LIBRARY";
    const actions = document.createElement("div");
    actions.className = "actions";
    actions.append(
      button("ADD FILES", () => this.onAddFiles()),
      button("OPEN FOLDER", () => this.onOpenFolder()),
      button("IMPORT WSZ", () => this.onImport()),
      button("CLOSE", () => this.onClose()),
    );
    top.append(title, actions);

    const tabs = document.createElement("div");
    tabs.className = "tabs";
    const names: Tab[] = ["skins", "songs", "albums", "artists", "folders", "presets"];
    for (const name of names) {
      const tab = button(name, () => {
        this.tab = name;
        this.query = "";
        this.openGroup = "";
        this.render();
      });
      tab.classList.toggle("on", this.tab === name);
      tabs.append(tab);
    }
    this.root.append(top, tabs);

    if (this.tab === "skins") {
      const drop = document.createElement("div");
      drop.className = "drop";
      drop.textContent = "DROP AUDIO, A FOLDER, OR A .WSZ";
      this.root.append(drop, this.skinGrid());
    } else if (this.tab === "songs") {
      this.root.append(this.songTable(query, sort));
    } else if (this.tab === "presets") {
      this.root.append(this.presetList());
    } else {
      this.root.append(this.groupList(this.tab, query, openGroup));
    }

    const foot = document.createElement("div");
    foot.className = "foot";
    foot.textContent = footer(this.tab);
    this.root.append(foot);
    const field = this.root.querySelector("input");
    if (field instanceof HTMLInputElement && query) {
      field.focus();
      field.setSelectionRange(query.length, query.length);
    }
  }

  private skinGrid(): HTMLElement {
    const grid = document.createElement("div");
    grid.className = "grid";
    for (const card of this.skins) {
      const el = document.createElement("div");
      el.className = "card" + (card.title === this.active ? " on" : "");
      const canvas = document.createElement("canvas");
      drawThumb(canvas, card.image);
      const name = document.createElement("div");
      name.className = "name";
      name.textContent = card.title;
      el.append(canvas, name);
      el.addEventListener("click", () => this.onSkin(card));
      grid.append(el);
    }
    return grid;
  }

  private songTable(query: string, sort: SortKey): HTMLElement {
    const wrap = document.createElement("div");
    const tools = document.createElement("div");
    tools.className = "search-row";
    const input = document.createElement("input");
    input.type = "search";
    input.placeholder = "SEARCH SONGS, ARTISTS, ALBUMS";
    input.value = query;
    const label = document.createElement("label");
    label.className = "sort";
    label.textContent = "SORT";
    const select = document.createElement("select");
    for (const key of ["title", "artist", "album", "folder", "time"] as SortKey[]) {
      const option = document.createElement("option");
      option.value = key;
      option.textContent = key.toUpperCase();
      option.selected = key === sort;
      select.append(option);
    }
    select.addEventListener("change", () => {
      this.sort = select.value as SortKey;
      this.render();
    });
    label.append(select);
    tools.append(input, label);

    const table = document.createElement("table");
    table.className = "song-table";
    const head = document.createElement("tr");
    for (const name of ["#", "TITLE", "ARTIST", "ALBUM", "FOLDER", "TIME"]) {
      const cell = document.createElement("th");
      cell.textContent = name;
      head.append(cell);
    }
    const thead = document.createElement("thead");
    thead.append(head);
    const body = document.createElement("tbody");
    this.fillSongRows(body, sort);
    input.addEventListener("input", () => {
      this.query = input.value;
      this.fillSongRows(body, sort);
    });
    table.append(thead, body);
    wrap.append(tools, table);
    return wrap;
  }

  private groupList(tab: "albums" | "artists" | "folders", query: string, openGroup: string): HTMLElement {
    const wrap = document.createElement("div");
    const input = document.createElement("input");
    input.type = "search";
    input.className = "search-wide";
    input.placeholder = tab === "albums" ? "SEARCH ALBUMS" : tab === "artists" ? "SEARCH ARTISTS" : "SEARCH FOLDERS";
    input.value = query;
    const results = document.createElement("div");
    input.addEventListener("input", () => {
      this.query = input.value;
      this.fillGroups(results, tab, this.openGroup);
    });
    wrap.append(input, results);
    this.fillGroups(results, tab, openGroup);
    return wrap;
  }

  private fillGroups(results: HTMLElement, tab: "albums" | "artists" | "folders", openGroup: string) {
    results.replaceChildren();
    const needle = this.query.trim().toLowerCase();
    for (const group of this.groups(tab)) {
      const hay = `${group.title} ${group.subtitle}`.toLowerCase();
      if (needle && !hay.includes(needle) && !group.songs.some((song) => song.title.toLowerCase().includes(needle))) continue;
      const open = openGroup === group.key;
      const box = document.createElement("div");
      box.className = "group" + (open ? " open" : "");
      const head = document.createElement("div");
      head.className = "group-head";
      const main = document.createElement("button");
      main.type = "button";
      main.className = "group-main";
      const caret = document.createElement("span");
      caret.className = "caret";
      caret.textContent = open ? "▾" : "▸";
      const name = document.createElement("span");
      name.className = "group-name";
      name.textContent = group.title;
      if (group.subtitle) {
        const sub = document.createElement("span");
        sub.className = "dim";
        sub.textContent = " · " + group.subtitle;
        name.append(sub);
      }
      main.append(caret, name);
      main.addEventListener("click", () => {
        this.openGroup = open ? "" : group.key;
        this.render();
      });
      head.append(main);
      if (open) {
        head.append(
          button("PLAY " + group.noun, () => this.onPlaySongs(group.songs)),
          button("ADD TO PLAYLIST", () => this.onAddSongs(group.songs)),
        );
      }
      const count = document.createElement("span");
      count.className = "group-count";
      count.textContent = `${group.songs.length} ${group.songs.length === 1 ? "SONG" : "SONGS"}`;
      head.append(count);
      box.append(head);
      if (open) {
        const tracks = document.createElement("div");
        tracks.className = "group-tracks";
        group.songs.forEach((song, index) => {
          const row = document.createElement("button");
          row.type = "button";
          row.className = "track" + (song.uri === this.currentUri ? " on" : "");
          const left = document.createElement("span");
          left.textContent = `${index + 1}.  ${song.title}`;
          const time = document.createElement("span");
          time.textContent = formatTime(song.durationMs);
          row.append(left, time);
          row.addEventListener("click", () => this.onSong(song));
          tracks.append(row);
        });
        box.append(tracks);
      }
      results.append(box);
    }
  }

  private fillSongRows(body: HTMLElement, sort: SortKey) {
    body.replaceChildren();
    const rows = this.filteredSongs().sort((a, b) => compareSongs(a, b, sort));
    rows.forEach((song, index) => {
      const tr = document.createElement("tr");
      const playing = song.uri === this.currentUri;
      if (playing) tr.className = "on";
      tr.append(
        cell(String(index + 1)),
        cell((playing ? "▶ " : "") + song.title),
        cell(song.artist || ""),
        cell(song.album || ""),
        cell(song.folder || ""),
        cell(formatTime(song.durationMs)),
      );
      tr.addEventListener("click", () => this.onSong(song));
      body.append(tr);
    });
    if (!rows.length) {
      const tr = document.createElement("tr");
      const td = document.createElement("td");
      td.colSpan = 6;
      td.textContent = this.songs.length ? "NO MATCHES" : "ADD FILES OR OPEN A FOLDER";
      tr.append(td);
      body.append(tr);
    }
  }

  private presetList(): HTMLElement {
    const list = document.createElement("div");
    list.className = "preset-list";
    list.append(button("IMPORT .MILK PRESET", () => this.onImportPreset()));
    for (const preset of this.presets) {
      const row = document.createElement("button");
      row.type = "button";
      row.className = "preset" + (preset.current ? " on" : "");
      row.textContent = (preset.current ? "● " : "") + preset.name;
      row.addEventListener("click", () => this.onPreset(preset.name));
      list.append(row);
    }
    return list;
  }

  private filteredSongs(): Song[] {
    const needle = this.query.trim().toLowerCase();
    if (!needle) return [...this.songs];
    return this.songs.filter((song) =>
      `${song.title} ${song.artist} ${song.album}`.toLowerCase().includes(needle),
    );
  }

  private groups(tab: "albums" | "artists" | "folders"): Group[] {
    const keyOf = tab === "albums"
      ? (song: Song) => song.album || "UNKNOWN ALBUM"
      : tab === "artists"
        ? (song: Song) => song.artist || "UNKNOWN ARTIST"
        : (song: Song) => song.folder || "FILES";
    const noun = tab === "albums" ? "ALBUM" : tab === "artists" ? "ARTIST" : "FOLDER";
    const map = new Map<string, Song[]>();
    for (const song of this.songs) {
      const key = keyOf(song);
      const list = map.get(key) ?? [];
      list.push(song);
      map.set(key, list);
    }
    return [...map.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([key, songs]) => ({
      key: tab + ":" + key,
      title: key,
      subtitle: tab === "albums" ? (songs.find((song) => song.artist)?.artist ?? "") : "",
      noun,
      songs,
    }));
  }
}

interface Group {
  key: string;
  title: string;
  subtitle: string;
  noun: string;
  songs: Song[];
}

function compareSongs(a: Song, b: Song, sort: SortKey): number {
  const value = (song: Song) => {
    if (sort === "artist") return song.artist;
    if (sort === "album") return song.album;
    if (sort === "folder") return song.folder;
    if (sort === "time") return String(song.durationMs ?? 0).padStart(8, "0");
    return song.title;
  };
  return value(a).localeCompare(value(b), undefined, { sensitivity: "base", numeric: true });
}

function formatTime(ms: number | undefined): string {
  if (!ms || ms < 0) return "";
  const total = Math.round(ms / 1000);
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, "0")}`;
}

function footer(tab: Tab): string {
  if (tab === "skins") return "PLAYBACK KEEPS GOING WHILE YOU CHANGE SKINS";
  if (tab === "songs") return "TAP A SONG TO PLAY IT";
  if (tab === "presets") return "TAP A PRESET TO LOAD IT";
  if (tab === "artists") return "TAP AN ARTIST TO OPEN IT AND SEE ITS SONGS";
  if (tab === "folders") return "TAP A FOLDER TO OPEN IT AND SEE ITS SONGS";
  return "TAP AN ALBUM TO OPEN IT AND SEE ITS SONGS";
}

function cell(text: string): HTMLTableCellElement {
  const el = document.createElement("td");
  el.textContent = text;
  return el;
}

function button(label: string, onClick: () => void): HTMLButtonElement {
  const el = document.createElement("button");
  el.type = "button";
  el.textContent = label;
  el.addEventListener("click", (event) => {
    event.stopPropagation();
    onClick();
  });
  return el;
}
