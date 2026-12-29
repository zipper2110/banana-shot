// Makes the Microsoft Store listing texts in all languages: listings/<tag>.md.
//
//   node docs/marketing/microsoft-store/make-listings.mjs
//
// With the CSV file of "Export listing" in Partner Center, it also fills in the translations for "Import listing":
//
//   node docs/marketing/microsoft-store/make-listings.mjs <export.csv> <import folder> [number of screenshots] [--write-english]
//
// "What's new" comes from the changelog of the site (WHATS_NEW). --write-english is for an update: the English texts
// of Partner Center are replaced too, and the script prints the names of the fields that change.
//
// Most texts are English texts of the site (site/i18n) with their translations. Thus, the Store and the site use the
// same words. The texts that only the Store has are in store-texts.json. The search terms are written here. The
// script stops when a site text changed, when a translation is missing, or when a text is longer than the limit of
// the Store. For the CSV file, it also stops when an English text in Partner Center is different from the text here,
// but not with --write-english.
import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { LANGUAGES, TRANSLATIONS } from "../../../site/tools/languages.mjs";

const here = new URL("./", import.meta.url);
const site = new URL("../../../site/i18n/", import.meta.url);
const STORE_TEXTS = JSON.parse(readFileSync(new URL("store-texts.json", here), "utf8"));

const SHORT = ["home", "BananaShot turns a raw tennis recording into a video that's easy to watch and share. Mark the points, keep score, and export it with a scoreboard."];

// Each block is one paragraph. The first line of a block with more than one line is its title.
const DESCRIPTION = [
  [["home", "Most of a tennis recording is dead time between the points. BananaShot removes it and adds the score."]],
  [["home", "No dead time"],
    ["home", "Mark where each point starts and ends. The export keeps only the points. A two-hour match often becomes a 30-minute video."]],
  [["features", "Automatic detection"],
    ["home", "The app finds the points first. You check them in a quick review flow. It's free, and it runs on your computer."],
    ["features", "It's made for tennis and works best for singles, with the camera behind the baseline. In doubles, it can miss more short points."]],
  [["features", "A scoreboard in the video"],
    ["home", "Click the player who won each point. The app counts the score for the usual match formats of tennis, padel, beach tennis, and table tennis (experimental). You can change the style, colors, and position of the score overlay."]],
  [["features", "Match statistics"],
    ["home", "Serve, break points, point length, and a momentum chart. Add a statistics card at the end of the video or a summary after each set."]],
  [["features", "Comments on the video"],
    ["features", "Leave a note on any moment, and it shows on the video. You can drag it to its place, and change its size and style."]],
  [["features", "Colors and framing"],
    ["home", "Make a dark or flat video clear with the light and color controls. Zoom, move, and rotate the image to frame the court."]],
  [["features", "Instant replay"],
    ["features", "Show a part of a point again, right after the point, with a zoom and slow motion. A replay can also stop on one frame, so you can see where the ball was."]],
  [["features", "A YouTube thumbnail"],
    ["features", "Make a thumbnail from a frame of your match, with large texts and the match data. There are more than 30 styles, and you can change the colors and zoom into the frame."]],
  [["features", "Export your way"],
    ["features", "Export the full match, only the points, or only your favorites. You can also get each point as its own video. Keep the original quality, up to 4K 60fps, or pick a smaller file. You can watch a preview before the export starts."]],
  [["features", "Private and local"],
    ["features", "The app edits on your computer and doesn't send your videos to a server. Even a 50 GB 4K 60fps match opens in about a second."],
    ["features", "You can edit and export with no internet connection. You don't need an account."]],
  [["pricing", "BananaShot is free. That's all features, with no account and no ads."]],
  [["features", "Videos with points that the automatic detection found get a small BananaShot watermark. It helps more people find the app. You can turn it off at any time, for free, in the scoreboard settings."]],
];

const FEATURES = [
  ["home", "Cut the dead time between the points"],
  ["home", "Automatic detection, free and on your computer: the app finds the rallies, and you check and fix them in a quick review flow"],
  ["store", "Scoreboard for tennis, padel, beach tennis, and table tennis (experimental)"],
  ["home", "Match statistics and a momentum chart"],
  ["home", "Color correction, rotation, and crop"],
  ["store", "Leave notes on the video"],
  ["store", "Replay a part of a point again, with a zoom and slow motion."],
  ["home", "Make a thumbnail from a frame of your match, with large texts."],
  ["home", "Export of the full match, only the points, or the favorite points"],
  ["store", "Supports various video formats, including 4K 60fps"],
  ["store", "Supports videos split into multiple parts like DJI and some other cameras do"],
  ["home", "Works with video from any phone or camera. By hand, any angle and any light work."],
  ["home", "Works offline, with no upload and no account"],
];

const MINIMUM = [
  ["store", "Windows 10 or Windows 11"],
  ["store", "Storage: Under 1 GB for the app, and more for your videos"],
  ["store", "RAM: 4GB (8GB for the automatic detection)"],
  ["store", "GPU: Any"],
];

// The author left the first two fields empty in Partner Center (2026-12-28).
const RECOMMENDED = [
  null,
  null,
  ["store", "RAM: 8GB or more"],
  ["store", "GPU: Capable graphics card for better performance"],
];

// "What's new" for an update: parts of site/public/changelog/<version>/whats-new.<tag>.md. A part is the title of a
// section and sentences of its first paragraph (from and to as for Array.slice), or one line of the list section.
// Change this for each release. The limit of the Store is 1,500 characters.
const WHATS_NEW = {
  version: "2.1.0",
  parts: [
    { section: 0, from: 0 },
    { section: 1, from: 0 },
    { section: 2, from: 0, to: 2 },
    { section: 3, from: -1 },
    { section: 4, from: 1, to: 2 },
    { section: 5, line: -1 },
  ],
};

// The Store permits 7 terms, 40 characters in a term, and 21 different words in total. Do not use the names of other
// products. code: the language to select in Partner Center. column: its column in the CSV file of "Export listing".
const STORE = {
  "en": { code: "en-us", column: "English", terms: ["tennis video editor", "tennis scoreboard", "padel", "tennis highlights", "match statistics", "rally detection", "tennis ai"] },
  "es": { code: "es-es", column: "Spanish (Spain)", terms: ["editor de vídeo tenis", "marcador de tenis", "pádel", "mejores puntos", "estadísticas partido", "detección de peloteos", "tenis ia"] },
  "es-419": { code: "es-419", column: "Spanish (Latin America and the Caribbean)", terms: ["editor de video tenis", "marcador de tenis", "pádel", "mejores puntos", "estadísticas partido", "detección de peloteos", "tenis ia"] },
  "ru": { code: "ru-ru", column: "Russian", terms: ["теннис видео редактор", "табло счёт", "падел", "лучшие розыгрыши", "статистика матча", "поиск розыгрышей", "теннис ии"] },
  "pt": { code: "pt-br", column: "Portuguese (Brazil)", terms: ["editor de vídeo tênis", "placar de tênis", "padel", "melhores pontos", "estatísticas partida", "detecção de pontos", "tênis ia"] },
  "pt-PT": { code: "pt-pt", column: "Portuguese (Portugal)", terms: ["editor de vídeo ténis", "marcador de ténis", "padel", "melhores pontos", "estatísticas jogo", "deteção de pontos", "ténis ia"] },
  "fr": { code: "fr-fr", column: "French (France)", terms: ["montage vidéo tennis", "tableau de score", "padel", "meilleurs points", "statistiques match", "détection des échanges", "tennis ia"] },
  "de": { code: "de-de", column: "German (Germany)", terms: ["Tennis Videoeditor", "Spielstandsanzeige", "Padel", "Tennis Highlights", "Matchstatistik", "Ballwechsel Erkennung", "Tennis KI"] },
  "ja": { code: "ja-jp", column: "Japanese", terms: ["テニス 動画編集", "スコアボード", "パデル", "ハイライト", "試合 スタッツ", "ラリー 検出", "テニス AI"] },
  "zh-Hans": { code: "zh-cn", column: "Chinese (Simplified) (China)", terms: ["网球 视频剪辑", "记分牌", "板式网球", "精彩集锦", "比赛统计", "回合检测", "网球 AI"] },
  "zh-Hant": { code: "zh-tw", column: "Chinese (Traditional) (Taiwan)", terms: ["網球 影片剪輯", "記分板", "板式網球", "精彩片段", "比賽統計", "回合偵測", "網球 AI"] },
};

function catalog(tag, page) {
  // The texts that only the Store has. Each text has all languages.
  if (page === "store") return Object.fromEntries(Object.entries(STORE_TEXTS).map(([english, all]) => [english, all[tag]]));
  const language = TRANSLATIONS.find(item => item.tag === tag);
  // Some English keys have a no-break space ("50 GB"). The texts above have a usual space.
  const own = Object.fromEntries(Object.entries(JSON.parse(readFileSync(new URL(`${tag}/${page}.json`, site), "utf8")))
    .map(([english, translated]) => [english.replaceAll("\u00a0", " "), translated]));
  return language.parent ? { ...catalog(language.parent, page), ...own } : own;
}

function text(tag, source) {
  if (!source) return "";
  const [page, english] = source;
  let result = english;
  // A site text that changed must also stop the English listing, so look it up in a full catalog.
  const translated = catalog(tag === "en" ? "de" : tag, page)[english];
  if (!translated) throw new Error(`${tag}: ${page}.json has no text "${english}"`);
  if (tag !== "en") result = translated;
  if (/<[a-z/]/i.test(result)) throw new Error(`${tag}: a tag is in "${result}"`);
  return result;
}

function check(tag, name, value, limit) {
  if ([...value].length > limit) throw new Error(`${tag}: ${name} has ${[...value].length} characters, the limit is ${limit}: ${value}`);
  return value;
}

/** The text of "What's new": the title and the selected sentences of each part, as plain text. */
function whatsNew(tag) {
  const file = new URL(`../../../site/public/changelog/${WHATS_NEW.version}/whats-new${tag === "en" ? "" : `.${tag}`}.md`, import.meta.url);
  const sections = readFileSync(file, "utf8").replaceAll("\r\n", "\n").trim().split("\n## ").slice(1);
  const plain = value => value.replaceAll("**", "").trim();
  return WHATS_NEW.parts.map(({ section, from, to, line }) => {
    const [title, ...paragraphs] = sections[section].split("\n\n").filter(item => !item.startsWith("!["));
    if (line !== undefined) return plain(paragraphs.join("\n").split("\n").at(line).replace(/^- /, ""));
    const sentences = paragraphs[0].trim().match(/.+?(?:[。！？]|[.!?](?=\s+[^a-z\d]|$))\s*/gsu);
    return `${plain(title)}\n${plain(sentences.slice(from, to).join(""))}`;
  }).join("\n\n");
}

const list = items => items.filter(Boolean).map(item => `- ${item}`).join("\n");
const block = value => `\`\`\`text\n${value}\n\`\`\``;

const fields = {}; // the texts for the CSV file: tag -> field -> text
mkdirSync(new URL("listings/", here), { recursive: true });
for (const { tag, name } of LANGUAGES) {
  const { code, terms } = STORE[tag];
  const short = check(tag, "short description", text(tag, SHORT), 270);
  const description = check(tag, "description", DESCRIPTION
    .map(lines => lines.map(line => text(tag, line)).join("\n")).join("\n\n"), 10000);
  const news = check(tag, "What's new", whatsNew(tag), 1500);
  const line = (field, items) => items.map(item => check(tag, field, text(tag, item), 200));
  terms.forEach(term => check(tag, "search term", term, 40));
  const words = new Set(terms.join(" ").toLowerCase().split(/\s+/));
  if (terms.length > 7 || words.size > 21) throw new Error(`${tag}: too many search terms or words (${words.size})`);
  const numbered = (field, items) => Object.fromEntries(items.map((item, index) => [`${field}${index + 1}`, item]));
  fields[tag] = {
    ProductName: "BananaShot", Description: description, ShortDescription: short, WhatsNew: news,
    ...numbered("ProductFeatures", line("feature", FEATURES)), ...numbered("SearchTerms", terms),
    ...numbered("RequirementsMinimum", line("requirement", MINIMUM)),
    ...numbered("RequirementsRecommended", line("requirement", RECOMMENDED)),
  };
  writeFileSync(new URL(`listings/${tag}.md`, here), `# ${name} (\`${code}\`)

Made by \`make-listings.mjs\`. Do not change this file by hand.

## Short description

${block(short)}

## Description

${block(description)}

## What's new (version ${WHATS_NEW.version})

${block(news)}

## Product features (one field for each line)

${list(line("feature", FEATURES))}

## Search terms (one field for each line)

${list(terms)}

## Minimum requirements (one field for each line)

${list(line("requirement", MINIMUM))}

## Recommended requirements

${list(line("requirement", RECOMMENDED))}
`);
  console.log(`${tag}: short ${[...short].length}, description ${[...description].length}, what's new ${[...news].length}, ${words.size} search words`);
}

/** The rows of a CSV text. A quoted cell can have commas, line breaks, and doubled quotes. */
function parseCsv(csv) {
  const rows = [[]];
  for (const [, quoted, plain, end] of csv.matchAll(/(?:"((?:[^"]|"")*)"|([^",\r\n]*))(,|\r?\n|$)/g)) {
    rows.at(-1).push(quoted === undefined ? plain : quoted.replaceAll('""', '"'));
    if (end !== ",") rows.push([]);
  }
  return rows.filter(row => row.length > 1);
}

const writeEnglish = process.argv.includes("--write-english");
const [exported, folder, count = "4"] = process.argv.slice(2).filter(item => item !== "--write-english");
if (exported && folder) {
  const rows = parseCsv(readFileSync(exported, "utf8").replace(/^\uFEFF/, ""));
  const [heading] = rows;
  const row = name => rows.find(item => item[0] === name) ?? (() => { throw new Error(`The CSV file has no field ${name}`); })();
  const english = heading.indexOf(STORE.en.column);
  const same = value => value.replaceAll("\r\n", "\n").trim();
  for (const [tag, { column }] of Object.entries(STORE)) {
    const index = heading.indexOf(column);
    if (index < 0) throw new Error(`The CSV file has no column ${column}`);
    for (const [name, value] of Object.entries(fields[tag])) {
      if (tag !== "en") row(name)[index] = value;
      else if (same(row(name)[index]) === value) continue;
      else if (writeEnglish) {
        console.log(`English field changed: ${name}`);
        row(name)[index] = value;
      } else throw new Error(`${name} is different in Partner Center: ${row(name)[index]}`);
    }
    // These texts are the same in all languages: the license is valid only in English.
    for (const name of ["Applicable license terms", "Copyright", "DevelopedBy"]) row(name)[index] = row(name)[english];
    row("StoreLogos1")[index] = "images/box-art-1080x1080.png";
    row("StoreLogos2")[index] = "images/poster-720x1080.png";
    for (let shot = 1; shot <= Number(count); shot++) row(`Screenshots${shot}`)[index] = `images/screenshot-${shot}.png`;
  }
  const cell = value => /[",\r\n]/.test(value) ? `"${value.replaceAll('"', '""')}"` : value;
  mkdirSync(`${folder}/images`, { recursive: true });
  // The byte order mark tells Excel and Partner Center that the file is UTF-8.
  writeFileSync(`${folder}/listing.csv`, `\uFEFF${rows.map(item => item.map(cell).join(",")).join("\r\n")}\r\n`);
  for (const name of ["box-art-1080x1080.png", "poster-720x1080.png"]) copyFileSync(new URL(`images/${name}`, here), `${folder}/images/${name}`);
  console.log(`${folder}: listing.csv and the logos. Add images/screenshot-1.png to images/screenshot-${count}.png.`);
}
