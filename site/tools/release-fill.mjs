// Fills the release date and the installer sizes of a release in one step, in English and in all translations.
//
//   node site/tools/release-fill.mjs <YYYY-MM-DD> <Windows setup bytes> <Mac installer bytes> [--dry-run]
//
// Example: node site/tools/release-fill.mjs 2027-01-05 479646792 409040405
//
// The sizes are in decimal MB, rounded, as in 2.0.0 (479,646,792 bytes = about 480 MB).
// The script changes:
// - each "TODO" of the release in site/public (changelog, download pages) and in site/i18n (keys and translations);
//   it removes the "TODO <version>:" comments;
// - the "Effective from" date of the privacy notice, if the page is different from origin/master;
// - "Updated on" and "dateModified" of each guide that is different from origin/master, also in the translations;
// - the lastmod in sitemap.xml of each page that is different from origin/master.
// Then run: node site/tools/build-site.mjs --check (it must list nothing).
import { execFileSync } from "node:child_process";
import { readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { sourceTexts } from "./build-site.mjs";

const ROOT = new URL("../", import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, "$1");
const PUBLIC = join(ROOT, "public");
const I18N = join(ROOT, "i18n");
const [date, winBytes, macBytes] = process.argv.slice(2).filter((a) => !a.startsWith("--"));
const dryRun = process.argv.includes("--dry-run");
if (!/^\d{4}-\d{2}-\d{2}$/.test(date ?? "") || !(Number(winBytes) > 1e6) || !(Number(macBytes) > 1e6)) {
  console.error("Usage: node site/tools/release-fill.mjs <YYYY-MM-DD> <Windows setup bytes> <Mac installer bytes> [--dry-run]");
  process.exit(2);
}
const win = String(Math.round(Number(winBytes) / 1e6));
const mac = String(Math.round(Number(macBytes) / 1e6));
const changed = [];
/** Old texts that the release replaced. Step 4 deletes each one that no page uses any more. */
const obsolete = new Set();

/** Reads a text file, gives its text with "\n" to [edit], and writes it back with its own line ends. */
function editFile(path, edit) {
  const raw = readFileSync(path, "utf8");
  const nl = raw.includes("\r\n") ? "\r\n" : "\n";
  const text = raw.replaceAll("\r\n", "\n");
  const result = edit(text);
  if (result === text) return;
  changed.push(path.slice(ROOT.length));
  if (!dryRun) writeFileSync(path, result.replaceAll("\n", nl));
}

/** Fills the size TODOs in order with [sizes], then the other TODOs with the date. */
function fill(text, sizes) {
  const left = [...sizes];
  const out = text.replace(/TODO(?=\s*(MB|Mo)\b)/g, () => {
    if (left.length === 0) throw new Error(`More sizes than expected in: ${text}`);
    return left.shift();
  });
  if (left.length > 0 && out !== text) throw new Error(`Fewer sizes than expected in: ${text}`);
  return out.replaceAll("TODO", date);
}

// 1. The pages: the comments, then the texts.
const pages = {
  "changelog/index.html": [win, mac],
  "download/index.html": [win],
  "download/windows/index.html": [win],
  "download/mac/index.html": [mac],
};
for (const [page, sizes] of Object.entries(pages)) {
  editFile(join(PUBLIC, page), (text) => fill(
    text.replace(/\n[ \t]*<!-- TODO \d+\.\d+\.\d+:[^]*?-->[ \t]*(?=\n)/g, "").replace(/<!-- TODO \d+\.\d+\.\d+:[^]*?-->/g, ""),
    sizes));
}

// 2. The translations: the key and the value of each text with a TODO.
const PARENTS = { "es-419": "es", "pt-PT": "pt" };
/** The translation of the link "What's new" of the download pages, for each language. */
const WHATS_NEW = Object.fromEntries(readdirSync(I18N).map((language) => {
  try {
    return [language, JSON.parse(readFileSync(join(I18N, language, "download.json"), "utf8"))["What's new"]];
  } catch { return [language, undefined]; }
}).filter(([, text]) => text));
const catalogSizes = { changelog: [win, mac], download: [win], "download-mac": [mac] };
for (const language of readdirSync(I18N)) {
  for (const file of readdirSync(join(I18N, language)).filter((f) => f.endsWith(".json"))) {
    const name = file.replace(/\.json$/, "");
    editFile(join(I18N, language, file), (text) => {
      const catalog = JSON.parse(text);
      if (!Object.keys(catalog).some((k) => k.includes("TODO"))) return text;
      const sizes = catalogSizes[name];
      if (!sizes) throw new Error(`A TODO in ${language}/${file}, which has no sizes here`);
      const result = {};
      for (const [key, value] of Object.entries(catalog)) {
        if (!key.includes("TODO")) { result[key] = value; continue; }
        // The removed TODO comment was between the note and its link "What's new": now they are one text, as in 2.0.0.
        const link = WHATS_NEW[language] ?? WHATS_NEW[PARENTS[language]];
        if (/^For (Windows|Macs)/.test(key) && link !== undefined) {
          const note = fill(value, sizes);
          result[`${fill(key, sizes)} <a>What's new</a>`] = `${note}${/[。．]$/.test(note) ? "" : " "}<a>${link}</a>`;
          obsolete.add("What's new");
        } else {
          result[fill(key, sizes)] = fill(value, sizes);
        }
      }
      return JSON.stringify(result, null, 2) + "\n";
    });
  }
}

// 3. The dates of the pages that are different from origin/master.
const diff = execFileSync("git", ["diff", "--name-only", "origin/master", "--", "site/public"], { cwd: join(ROOT, ".."), encoding: "utf8" })
  .split("\n").filter((f) => f.endsWith("index.html")).map((f) => f.slice("site/public/".length));
for (const page of diff) {
  if (page === "privacy/index.html") {
    editFile(join(PUBLIC, page), (text) => text.replace(/Effective from: \d{4}-\d{2}-\d{2}\./, `Effective from: ${date}.`));
  }
  if (page.startsWith("guides/") && page !== "guides/index.html") {
    let oldDate = null;
    editFile(join(PUBLIC, page), (text) => text
      .replace(/Updated on (\d{4}-\d{2}-\d{2})\./, (_, d) => { oldDate = d; return `Updated on ${date}.`; })
      .replace(/"dateModified": "\d{4}-\d{2}-\d{2}"/, `"dateModified": "${date}"`));
    const catalog = page.replace(/\/index\.html$/, "").replaceAll("/", "-");
    if (oldDate && oldDate !== date) {
      for (const language of readdirSync(I18N)) {
        const path = join(I18N, language, `${catalog}.json`);
        try { readFileSync(path); } catch { continue; }
        editFile(path, (text) => {
          const result = {};
          for (const [key, value] of Object.entries(JSON.parse(text))) {
            result[key] = value;
            if (key.includes("Updated on") && key.includes(oldDate)) {
              result[key.replaceAll(oldDate, date)] = value.replaceAll(oldDate, date);
              obsolete.add(key);
            }
          }
          return JSON.stringify(result, null, 2) + "\n";
        });
      }
    }
  }
}
const urls = new Set(diff.map((p) => "https://banana-shot-editor.app/" + p.replace(/index\.html$/, "")));
editFile(join(PUBLIC, "sitemap.xml"), (text) => text
  .replace(/\n[ \t]*<!-- TODO \d+\.\d+\.\d+:[^]*?-->[ \t]*(?=\n)/g, "")
  .replace(/<url><loc>([^<]+)<\/loc><lastmod>[^<]+<\/lastmod><\/url>/g,
    (line, url) => urls.has(url) ? `<url><loc>${url}</loc><lastmod>${date}</lastmod></url>` : line));

// 4. A text that is now on more than one page (for example the same "Updated on" line) goes to the catalog that the
// build expects, with its translation.
if (!dryRun) {
  const sources = sourceTexts();
  for (const language of readdirSync(I18N)) {
    const folder = join(I18N, language);
    const names = readdirSync(folder).filter((f) => f.endsWith(".json")).map((f) => f.replace(/\.json$/, ""));
    const catalogs = Object.fromEntries(names.map((n) => [n, JSON.parse(readFileSync(join(folder, `${n}.json`), "utf8"))]));
    const touched = new Set();
    for (const name of names) {
      for (const key of Object.keys(catalogs[name])) {
        if (obsolete.has(key) && !sources.has(key)) {
          delete catalogs[name][key];
          touched.add(name);
          continue;
        }
        const home = sources.get(key);
        if (!home || home === name) continue;
        catalogs[home] ??= {};
        if (!catalogs[home][key]) catalogs[home][key] = catalogs[name][key];
        delete catalogs[name][key];
        touched.add(name).add(home);
      }
    }
    for (const name of touched) {
      const path = join(folder, `${name}.json`);
      try { readFileSync(path); } catch { writeFileSync(path, "{}\n"); }
      editFile(path, () => JSON.stringify(catalogs[name], null, 2) + "\n");
    }
  }
}

// 5. No TODO may stay.
let left = "";
try {
  left = execFileSync("git", ["grep", "-n", "TODO", "--", "site/public", "site/i18n"], { cwd: join(ROOT, ".."), encoding: "utf8" }).trim();
} catch { /* git grep ends with 1 when it finds nothing */ }
if (left && !dryRun) {
  console.error("These TODOs are still there:\n" + left);
  process.exitCode = 1;
}
console.log(`${dryRun ? "Would change" : "Changed"} ${changed.length} files (Windows ${win} MB, Mac ${mac} MB, date ${date}):`);
for (const f of changed) console.log("  " + f);
