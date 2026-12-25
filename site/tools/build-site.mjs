// Makes site/dist: the English pages of site/public, and a copy of each page in the other languages.
// The translations are in site/i18n/<language>/*.json. See site/README.md, "Languages".
//
//   node site/tools/build-site.mjs                 makes site/dist (wrangler runs this before each deploy)
//   node site/tools/build-site.mjs --check         checks the translations, and lists the missing and the unused texts
//   node site/tools/build-site.mjs --fill [tag]    adds each missing text to the catalogs with an empty translation,
//                                                  and removes the unused texts
import { existsSync, mkdirSync, readFileSync, readdirSync, rmSync, statSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { withFaqJsonLd } from "./faq-jsonld.mjs";
import { LANGUAGES, SOURCE, TRANSLATIONS } from "./languages.mjs";
import { mapPageTexts, translationProblem } from "./page-text.mjs";

const ROOT = fileURLToPath(new URL("..", import.meta.url));
const PUBLIC = join(ROOT, "public");
const DIST = join(ROOT, "dist");
const CATALOGS = join(ROOT, "i18n");
const ORIGIN = "https://banana-shot-editor.app";

/** The pages that stay in English. The privacy notice: the English text is the binding text (B-11, "Legal texts"). */
const ENGLISH_ONLY = new Set(["privacy/"]);
/** A text on more pages than this goes into the catalog file common.json. */
const COMMON_PAGES = 5;

const read = (file) => readFileSync(file, "utf8").replace(/\r\n/g, "\n");

function write(file, text) {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, text);
}

// ---- The sources: the pages and the scripts ----

/** Each page: its path ("" for the home page, "guides/", "404.html"), and its HTML. */
export function readPages() {
  return readdirSync(PUBLIC, { recursive: true })
    .map((name) => name.replaceAll("\\", "/"))
    .filter((name) => name.endsWith(".html"))
    .sort()
    .map((name) => ({ path: name.replace(/index\.html$/, ""), file: name, html: read(join(PUBLIC, name)) }));
}

/** The texts of the scripts: the first argument of tr("…"), and the keys that a script reads from SITE_TEXTS. */
function scriptTexts() {
  const texts = new Set();
  for (const name of readdirSync(join(PUBLIC, "assets"), { recursive: true })) {
    if (!name.endsWith(".js")) continue;
    for (const [, literal] of read(join(PUBLIC, "assets", name)).matchAll(/(?:\btr\(|SITE_TEXTS\[)("(?:[^"\\]|\\.)*")/g)) texts.add(JSON.parse(literal));
  }
  return texts;
}

const usesScriptTexts = (src) => /SITE_TEXTS|\btr\(/.test(read(join(PUBLIC, src)));

/** The name of the catalog file of a page, for example "guides-tennis-highlights-video". */
const catalogName = (path) => path === "" ? "home" : path.replace(/\/$|\.html$/, "").replaceAll("/", "-");

/** All English texts of the site, with the name of the catalog file of each text. */
export function sourceTexts(pages = readPages()) {
  const pagesOf = new Map();
  for (const page of pages) {
    if (ENGLISH_ONLY.has(page.path)) continue;
    translatePage(page, SOURCE, (text) => {
      if (!pagesOf.has(text)) pagesOf.set(text, new Set());
      pagesOf.get(text).add(catalogName(page.path));
      return text;
    });
  }
  const files = new Map();
  for (const [text, names] of pagesOf) files.set(text, names.size > COMMON_PAGES ? "common" : [...names][0]);
  for (const text of scriptTexts()) if (!files.has(text)) files.set(text, "scripts");
  return files;
}

// ---- The catalogs ----

/** The catalog files of a language: { file name: { English text: translation } }. */
export function readCatalogs(tag) {
  const folder = join(CATALOGS, tag);
  if (!existsSync(folder)) return {};
  return Object.fromEntries(readdirSync(folder).filter((name) => name.endsWith(".json")).sort()
    .map((name) => [name.slice(0, -5), JSON.parse(readFileSync(join(folder, name), "utf8"))]));
}

/** All translations of a language, with the texts of its parent. An empty translation is a missing translation. */
export function translationsOf(language) {
  const parent = language.parent && TRANSLATIONS.find((other) => other.tag === language.parent);
  const all = new Map(parent ? translationsOf(parent) : []);
  for (const texts of Object.values(readCatalogs(language.tag))) {
    for (const [text, translation] of Object.entries(texts)) if (translation !== "") all.set(text, translation);
  }
  return all;
}

// ---- One page in one language ----

const pageUrl = (language, path) => `/${language.path ? `${language.path}/` : ""}${path}`;

/** The address of a page in the language. Files (assets, images) and the English pages keep their address. */
function localPath(path, language) {
  const [, page, rest] = /^\/([^?#]*)([\s\S]*)$/.exec(path);
  if (page.startsWith("assets/") || /\.[a-z0-9]+$/.test(page) || ENGLISH_ONLY.has(page)) return path;
  return pageUrl(language, page) + rest;
}

/** The image in the language when the site has it, for example stats.de.png for stats.png. */
function localImage(path, language) {
  const own = path.replace(/(\.[a-z0-9]+)$/, `.${language.tag}$1`);
  return existsSync(join(PUBLIC, own)) ? own : path;
}

const JSON_LD_TEXTS = new Set(["name", "headline", "description", "text", "featureList", "applicationSubCategory", "caption"]);
const JSON_LD_LINKS = new Set(["url", "mainEntityOfPage", "downloadUrl", "releaseNotes", "item"]);
/** These things have the same name and the same address in all languages. */
const JSON_LD_NAMES = new Set(["Person", "WebSite", "Organization"]);

function translateJsonLd(value, language, translate) {
  if (Array.isArray(value)) return value.map((item) => translateJsonLd(item, language, translate));
  if (typeof value !== "object" || value === null) return value;
  const isName = JSON_LD_NAMES.has(value["@type"]);
  return Object.fromEntries(Object.entries(value).map(([key, item]) => {
    if (key === "inLanguage") return [key, language.hreflang];
    if (JSON_LD_TEXTS.has(key) && !(isName && key === "name")) {
      const one = (text) => /\p{L}/u.test(text) && text !== "BananaShot" ? translate(text) : text;
      return [key, Array.isArray(item) ? item.map(one) : one(item)];
    }
    if (JSON_LD_LINKS.has(key) && !isName && typeof item === "string" && item.startsWith(`${ORIGIN}/`)) {
      return [key, ORIGIN + localPath(item.slice(ORIGIN.length), language)];
    }
    return [key, translateJsonLd(item, language, translate)];
  }));
}

// A line globe with a gradient near the lime of the logo (site decision 117).
const GLOBE = '<svg viewBox="0 0 24 24" aria-hidden="true"><defs><linearGradient id="lang-g" gradientUnits="userSpaceOnUse" x1="4" y1="3" x2="20" y2="21"><stop offset="0" stop-color="#f0f77e"/><stop offset=".45" stop-color="#c8ec46"/><stop offset="1" stop-color="#5fc24e"/></linearGradient></defs><g fill="none" stroke="url(#lang-g)" stroke-width="2" stroke-linejoin="round"><circle cx="12" cy="12" r="9.5"/><path d="M2.5 12.01h19M12 2.5c2.700 2.700 4 5.900 4 9.500s-1.300 6.800-4 9.500c-2.700-2.700-4-5.900-4-9.500s1.300-6.800 4-9.500z"/></g></svg>';

/** The language menu of the header. It is a <details> element, so it works without a script. */
function languageMenu(page, language) {
  // The English pages without a translation link to the home page of the other languages.
  const path = ENGLISH_ONLY.has(page.path) || page.path === "404.html" ? "" : page.path;
  const items = LANGUAGES.map((other) => {
    const current = other === language ? ' aria-current="true"' : "";
    return `          <li><a href="${pageUrl(other, path)}" lang="${other.tag}" hreflang="${other.hreflang}"${current}>${other.name}</a></li>`;
  });
  return `<details class="lang">
      <summary aria-label="Language: ${language.name}">${GLOBE}<span>${language.name}</span></summary>
        <ul>
${items.join("\n")}
        </ul>
    </details>`;
}

/** The page in the language. translate(text) gives the translation of an English text. */
export function translatePage(page, language, translate) {
  const isEnglish = language === SOURCE;
  let html = page.html
    .replace(/(<script type="application\/ld\+json">)([\s\S]*?)(<\/script>)/g, (all, start, json, end) => {
      const data = translateJsonLd(JSON.parse(json), language, translate);
      return isEnglish ? all : `${start}\n${JSON.stringify(data, null, 2).replace(/<\//g, "<\\/")}\n${end}`;
    });
  html = mapPageTexts(html, translate);
  if (isEnglish) return html;

  html = html
    .replace('<html lang="en">', `<html lang="${language.tag}">`)
    .replace(/(<link rel="canonical" href="|<meta property="og:url" content=")https:\/\/[^/"]+(\/[^"]*)/g, (all, before, path) => before + ORIGIN + localPath(path, language))
    .replace(/<a\b[^>]* href="\/[^"]*"/g, (link) => link.replace(/ href="(\/[^"]*)"/, (all, path) => {
      const isEnglishPage = ENGLISH_ONLY.has(path.slice(1).replace(/[?#].*$/, ""));
      return ` href="${localPath(path, language)}"${isEnglishPage ? ' hreflang="en"' : ""}`;
    }))
    .replace(/(<img\b[^>]* src=")(\/[^"]+)/g, (all, before, path) => before + localImage(path, language))
    .replace(/\n( *<meta property="og:site_name")/, `\n  <meta property="og:locale" content="${language.locale}">\n$1`);
  if (page.path === "faq/") html = withFaqJsonLd(html, language.hreflang);
  // The texts of the scripts come before the first script that uses them.
  const script = [...html.matchAll(/<script src="([^"]+)"[^>]*><\/script>/g)].find(([, src]) => usesScriptTexts(src));
  if (script) html = html.replace(script[0], () => `<script src="/assets/i18n/${language.tag}.js" defer></script>\n${script[0]}`);
  return html;
}

/** The parts that all pages get in all languages: the links to the other languages, and the language menu. */
function addLanguageLinks(page, language, html) {
  if (page.path !== "404.html" && !ENGLISH_ONLY.has(page.path)) {
    // Two addresses can have the same page (/download/ and /download/windows/). The links use the main address.
    const canonical = /<link rel="canonical" href="https:\/\/[^/"]+\/([^"]*)">/.exec(page.html)[1];
    const links = LANGUAGES.map((other) => `  <link rel="alternate" hreflang="${other.hreflang}" href="${ORIGIN}${pageUrl(other, canonical)}">`);
    links.push(`  <link rel="alternate" hreflang="x-default" href="${ORIGIN}${pageUrl(SOURCE, canonical)}">`);
    html = html.replace(/<link rel="canonical"[^>]*>/, (link) => `${link}\n${links.join("\n")}`);
  }
  html = html.replace(/(<header class="site-header">[\s\S]*?<\/nav>)/, (header) => `${header}\n    ${languageMenu(page, language)}`);
  if (page.path !== "404.html" && !ENGLISH_ONLY.has(page.path)) {
    html = html.replace('<header class="site-header">', (header) => `<script src="/assets/language-hint.js" data-path="${page.path}"></script>\n${header}`);
  }
  return html.replace(/(<script src="\/assets\/count\.js")/, '<script src="/assets/language-menu.js" defer></script>\n$1');
}

/** The script of the language hint, with the languages of the site. */
export function languageHintScript() {
  const languages = LANGUAGES.map(({ tag, path, hint }) => ({ tag, path, hint }));
  return read(join(PUBLIC, "assets/language-hint.js")).replace(/var LANGUAGES = \[\];.*/, () => `var LANGUAGES = ${JSON.stringify(languages)};`);
}

// ---- The commands ----

/** The problems of all catalogs: broken translations are errors. Missing and unused texts are only a list. */
export function checkCatalogs(sources = sourceTexts()) {
  const result = { errors: [], missing: [], unused: [] };
  for (const language of TRANSLATIONS) {
    const seen = new Map();
    for (const [file, texts] of Object.entries(readCatalogs(language.tag))) {
      for (const [text, translation] of Object.entries(texts)) {
        const where = `${language.tag}/${file}.json: "${text}"`;
        if (seen.has(text)) result.errors.push(`${where} is also in ${seen.get(text)}.json`);
        seen.set(text, file);
        if (!sources.has(text)) result.unused.push(where);
        const problem = translation === "" ? null : translationProblem(text, translation);
        if (problem) result.errors.push(`${where} ${problem}`);
      }
    }
    const translations = translationsOf(language);
    for (const [text, file] of sources) if (!translations.has(text)) result.missing.push(`${language.tag}/${file}.json: "${text}"`);
  }
  return result;
}

const filesIn = (folder) => !existsSync(folder) ? [] : readdirSync(folder, { recursive: true })
  .map((name) => name.replaceAll("\\", "/")).filter((name) => statSync(join(folder, name)).isFile());

/** Makes site/dist the same as the files. It writes only the changed files, because "wrangler dev" can use the folder. */
function writeDist(files) {
  for (const name of filesIn(DIST)) if (!files.has(name)) rmSync(join(DIST, name));
  for (const [name, content] of files) {
    const file = join(DIST, name);
    if (!existsSync(file) || !readFileSync(file).equals(Buffer.from(content))) write(file, content);
  }
}

function build() {
  const pages = readPages();
  const dist = new Map(filesIn(PUBLIC).map((name) => [name, readFileSync(join(PUBLIC, name))]));
  for (const page of pages) dist.set(page.file, addLanguageLinks(page, SOURCE, page.html));
  dist.set("assets/language-hint.js", languageHintScript());
  const scripts = scriptTexts();
  for (const language of TRANSLATIONS) {
    const translations = translationsOf(language);
    // A missing translation shows the English text. The command --check lists it.
    const translate = (text) => translations.get(text) ?? text;
    for (const page of pages) {
      if (ENGLISH_ONLY.has(page.path)) continue;
      dist.set(`${language.path}/${page.file}`, addLanguageLinks(page, language, translatePage(page, language, translate)));
    }
    const texts = Object.fromEntries([...scripts].filter((text) => translations.has(text)).map((text) => [text, translations.get(text)]));
    dist.set(`assets/i18n/${language.tag}.js`, `// Made by site/tools/build-site.mjs from site/i18n/${language.tag}.\nwindow.SITE_TEXTS = ${JSON.stringify(texts, null, 1)};\n`);
  }
  const sitemap = read(join(PUBLIC, "sitemap.xml")).replace(/ *<url><loc>https:\/\/[^/]+\/([^<]*)<\/loc>(.*)<\/url>\n/g, (entry, path, rest) =>
    ENGLISH_ONLY.has(path) ? entry : LANGUAGES.map((language) => `  <url><loc>${ORIGIN}${pageUrl(language, path)}</loc>${rest}</url>\n`).join(""));
  dist.set("sitemap.xml", sitemap);
  writeDist(dist);
  const { missing } = checkCatalogs();
  console.log(`Built site/dist: ${pages.length} pages, ${LANGUAGES.length} languages.`);
  if (missing.length > 0) console.log(`${missing.length} translations are missing. These texts are in English. List: node site/tools/build-site.mjs --check`);
}

function check() {
  const { errors, missing, unused } = checkCatalogs();
  for (const line of missing) console.log(`Missing: ${line}`);
  for (const line of unused) console.log(`Unused: ${line}`);
  for (const line of errors) console.error(`Error: ${line}`);
  console.log(`${errors.length} errors, ${missing.length} missing, ${unused.length} unused.`);
  if (process.env.GITHUB_ACTIONS && missing.length > 0) console.log(`::warning::The site has ${missing.length} missing translations. Run node site/tools/build-site.mjs --fill.`);
  if (errors.length > 0) process.exit(1);
}

function fill(tag) {
  const sources = sourceTexts();
  for (const language of TRANSLATIONS.filter((other) => !tag || other.tag === tag)) {
    const files = readCatalogs(language.tag);
    const known = translationsOf(language);
    let added = 0, removed = 0;
    for (const texts of Object.values(files)) {
      for (const text of Object.keys(texts)) if (!sources.has(text)) { delete texts[text]; removed++; }
    }
    const listed = new Set(Object.values(files).flatMap((texts) => Object.keys(texts)));
    for (const [text, file] of sources) {
      if (known.has(text) || listed.has(text)) continue;
      (files[file] ??= {})[text] = "";
      added++;
    }
    for (const [file, texts] of Object.entries(files)) {
      const path = join(CATALOGS, language.tag, `${file}.json`);
      if (Object.keys(texts).length === 0) rmSync(path, { force: true });
      else write(path, `${JSON.stringify(texts, null, 2)}\n`);
    }
    console.log(`${language.tag}: ${added} texts added with an empty translation, ${removed} unused texts removed.`);
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const [command, tag] = process.argv.slice(2);
  if (command === "--check") check();
  else if (command === "--fill") fill(tag);
  else if (command === undefined) build();
  else { console.error("Unknown command. Use no argument, --check, or --fill [tag]."); process.exit(1); }
}
