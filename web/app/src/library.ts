import type { RgbaImage } from "phosphor-core";
import { drawThumb } from "./draw";
import type { Song } from "./files";

export interface SkinCard {
  name: string;
  title: string;
  image: RgbaImage;
  bundled: boolean;
}

type Tab = "skins" | "albums" | "artists" | "folders";

export class LibraryView {
  private tab: Tab = "skins";
  private songs: Song[] = [];
  skins: SkinCard[] = [];
  active = "AMPINATOR";
  onSkin: (card: SkinCard) => void = () => {};
  onSong: (song: Song) => void = () => {};
  onOpenFolder: () => void = () => {};
  onImport: () => void = () => {};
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

  open() {
    this.root.hidden = false;
    this.render();
  }

  close() {
    this.root.hidden = true;
  }

  private render() {
    this.root.replaceChildren();
    const top = document.createElement("div");
    top.className = "top";
    const title = document.createElement("h1");
    title.textContent = "LIBRARY";
    const actions = document.createElement("div");
    actions.className = "actions";
    actions.append(button("OPEN FOLDER", () => this.onOpenFolder()), button("IMPORT WSZ", () => this.onImport()), button("CLOSE", () => this.onClose()));
    top.append(title, actions);
    const tabs = document.createElement("div");
    tabs.className = "tabs";
    for (const name of ["skins", "albums", "artists", "folders"] as Tab[]) {
      const tab = button(name, () => {
        this.tab = name;
        this.render();
      });
      tab.classList.toggle("on", this.tab === name);
      tabs.append(tab);
    }
    const drop = document.createElement("div");
    drop.className = "drop";
    drop.textContent = "DROP AUDIO, A FOLDER, OR A .WSZ";
    this.root.append(top, tabs, drop);
    if (this.tab === "skins") this.root.append(this.skinGrid());
    else this.root.append(this.songList());
    const foot = document.createElement("div");
    foot.className = "foot";
    foot.textContent = "PLAYBACK KEEPS GOING WHILE YOU CHANGE SKINS";
    this.root.append(foot);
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

  private songList(): HTMLElement {
    const list = document.createElement("div");
    list.className = "list";
    const groups = this.groups();
    if (groups.length === 0) {
      const empty = document.createElement("div");
      empty.className = "foot";
      empty.textContent = "OPEN A FOLDER TO LIST MUSIC";
      list.append(empty);
      return list;
    }
    for (const group of groups) {
      const row = document.createElement("button");
      row.className = "row";
      const label = document.createElement("span");
      label.textContent = group.title;
      const meta = document.createElement("span");
      meta.className = "meta";
      meta.textContent = group.detail;
      row.append(label, meta);
      row.addEventListener("click", () => {
        if (group.song) this.onSong(group.song);
        else {
          for (const song of group.songs) this.onSong(song);
        }
      });
      list.append(row);
    }
    return list;
  }

  private groups(): { title: string; detail: string; song?: Song; songs: Song[] }[] {
    if (this.tab === "albums") return groupBy(this.songs, (song) => song.album || "Unknown album");
    if (this.tab === "artists") return groupBy(this.songs, (song) => song.artist || "Unknown artist");
    if (this.tab === "folders") return groupBy(this.songs, (song) => song.folder || "Files");
    return this.songs.map((song) => ({ title: song.title, detail: song.artist, song, songs: [song] }));
  }
}

function groupBy(songs: Song[], key: (song: Song) => string) {
  const map = new Map<string, Song[]>();
  for (const song of songs) {
    const name = key(song);
    const list = map.get(name) ?? [];
    list.push(song);
    map.set(name, list);
  }
  return [...map.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([title, list]) => ({
    title,
    detail: `${list.length}`,
    songs: list,
  }));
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
