import { copyFileSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { defineConfig, type Plugin } from "vite";

const here = path.dirname(fileURLToPath(import.meta.url));
const skinsDir = path.join(here, "bundled/skins");
const presetsDir = path.join(here, "bundled/presets");

function phosphorAssets(): Plugin {
  const catalog = () => ({
    skins: readdirSync(skinsDir).filter((name) => name.endsWith(".wsz")).sort(),
    presets: readdirSync(presetsDir).filter((name) => name.endsWith(".milk")).sort(),
  });
  const copyInto = (root: string) => {
    const skins = path.join(root, "skins");
    const presets = path.join(root, "presets");
    mkdirSync(skins, { recursive: true });
    mkdirSync(presets, { recursive: true });
    for (const name of catalog().skins) copyFileSync(path.join(skinsDir, name), path.join(skins, name));
    for (const name of catalog().presets) copyFileSync(path.join(presetsDir, name), path.join(presets, name));
    writeFileSync(path.join(root, "catalog.json"), JSON.stringify(catalog()));
  };
  return {
    name: "phosphor-assets",
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        const pathOnly = (req.url ?? "/").split("?")[0];
        const stripped = pathOnly.startsWith("/ampinator/")
          ? pathOnly.slice("/ampinator".length)
          : pathOnly === "/ampinator"
            ? "/"
            : pathOnly;
        if (stripped === "/catalog.json") {
          res.setHeader("content-type", "application/json");
          res.end(JSON.stringify(catalog()));
          return;
        }
        if (stripped === "/skins" || stripped.startsWith("/skins/")) {
          serve(skinsDir, stripped.slice("/skins".length) || "/", res, next);
          return;
        }
        if (stripped === "/presets" || stripped.startsWith("/presets/")) {
          serve(presetsDir, stripped.slice("/presets".length) || "/", res, next);
          return;
        }
        next();
      });
    },
    writeBundle(options) {
      copyInto(options.dir ?? path.join(here, "dist"));
    },
  };
}

function serve(
  dir: string,
  url: string,
  res: { setHeader: (k: string, v: string) => void; end: (b: Buffer) => void },
  next: () => void,
) {
  const name = decodeURIComponent(url.split("?")[0]).replace(/^\/+/, "");
  if (!name || name.includes("..")) return next();
  try {
    const body = readFileSync(path.join(dir, name));
    res.setHeader("content-type", "application/octet-stream");
    res.end(body);
  } catch {
    next();
  }
}

export default defineConfig({
  base: "/ampinator/",
  plugins: [phosphorAssets()],
  resolve: {
    alias: {
      "phosphor-core": path.resolve(here, "vendor/phosphor-core/phosphor-core.mjs"),
    },
  },
  server: { host: "127.0.0.1", port: 4173, strictPort: true },
  preview: { host: "127.0.0.1", port: 4173, strictPort: true },
});
