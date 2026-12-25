// Makes the Microsoft Store listing texts in all languages: listings/<tag>.md.
//
//   node docs/marketing/microsoft-store/make-listings.mjs
//
// The texts are English texts of the site (site/i18n) with their translations. Thus, the Store and the site use the
// same words. Only the search terms are written here. The script stops when a site text changed, when a translation
// is missing, or when a text is longer than the limit of the Store.
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { LANGUAGES, TRANSLATIONS } from "../../../site/tools/languages.mjs";

const here = new URL("./", import.meta.url);
const site = new URL("../../../site/i18n/", import.meta.url);

const SHORT = ["home", "BananaShot turns a raw tennis recording into a video that's easy to watch and share. Mark the points, keep score, and export it with a scoreboard."];

// Each block is one paragraph. The first line of a block with more than one line is its title.
const DESCRIPTION = [
  [["home", "Most of a tennis recording is dead time between the points. BananaShot removes it and adds the score."]],
  [["home", "No dead time"],
    ["home", "Mark where each point starts and ends. The export keeps only the points. A two-hour match often becomes a 30-minute video."]],
  [["features", "Automatic detection <span>Preview</span>"],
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
    ["features", "Export the full match, only the points, or only your favorites. Keep the original quality, up to 4K 60fps, or pick a smaller file. You can watch a preview before the export starts."]],
  [["features", "Private and local"],
    ["features", "The app edits on your computer and doesn't send your videos to a server. Even a 50 GB 4K 60fps match opens in about a second."],
    ["features", "You can edit and export with no internet connection. You don't need an account."]],
  [["pricing", "BananaShot is free. That's all features, with no account, no ads, and no watermark."]],
];

const FEATURES = [
  ["home", "Cut the dead time between the points"],
  ["home", "Automatic detection (preview), free and on your computer: the app finds the rallies, and you check and fix them in a quick review flow"],
  ["home", "Tennis, padel, beach tennis, and table tennis (experimental) scoring with a scoreboard on the video"],
  ["home", "Match statistics and a momentum chart"],
  ["home", "Leave a note on any moment, and it shows on the video."],
  ["home", "Show a part of a point again, with a zoom and slow motion."],
  ["home", "Color correction, rotation, and crop"],
  ["home", "Make a thumbnail from a frame of your match, with large texts."],
  ["home", "Export of the full match, only the points, or the favorite points"],
  ["home", "Opens MP4, MOV, MKV, AVI, M4V, and WMV, including 4K 60fps"],
  ["home", "A match split into several files plays and exports as one video."],
  ["home", "Works with video from any phone or camera. By hand, any angle and any light work."],
  ["home", "Works offline, with no upload and no account"],
];

const MINIMUM = [
  ["download", "Windows 10 or Windows 11, 64-bit"],
  ["download", "Under 1 GB for the app, and more for your videos"],
];

const RECOMMENDED = [
  ["download", "Optional: a graphics card with a video encoder from NVIDIA, AMD, or Intel. Without it, the app uses the software encoder. It is slower, but it works on all PCs."],
];

// The Store permits 7 terms, 40 characters in a term, and 21 different words in total. Do not use the names of other
// products. storeCode: the language to select in Partner Center.
const STORE = {
  "en": { code: "en-us", terms: ["tennis video editor", "tennis scoreboard", "padel", "tennis highlights", "match statistics", "beach tennis", "table tennis"] },
  "es": { code: "es-es", terms: ["editor de vídeo tenis", "marcador de tenis", "pádel", "mejores puntos", "estadísticas partido", "tenis playa", "tenis de mesa"] },
  "es-419": { code: "es-mx", terms: ["editor de video tenis", "marcador de tenis", "pádel", "mejores puntos", "estadísticas partido", "tenis playa", "tenis de mesa"] },
  "ru": { code: "ru-ru", terms: ["теннис видео редактор", "табло счёт", "падел", "лучшие розыгрыши", "статистика матча", "пляжный теннис", "настольный теннис"] },
  "pt": { code: "pt-br", terms: ["editor de vídeo tênis", "placar de tênis", "padel", "melhores pontos", "estatísticas partida", "beach tennis", "tênis de mesa"] },
  "pt-PT": { code: "pt-pt", terms: ["editor de vídeo ténis", "marcador de ténis", "padel", "melhores pontos", "estatísticas jogo", "ténis de praia", "ténis de mesa"] },
  "fr": { code: "fr-fr", terms: ["montage vidéo tennis", "tableau de score", "padel", "meilleurs points", "statistiques match", "beach tennis", "tennis de table"] },
  "de": { code: "de-de", terms: ["Tennis Videoeditor", "Spielstandsanzeige", "Padel", "Tennis Highlights", "Matchstatistik", "Beachtennis", "Tischtennis"] },
  "ja": { code: "ja-jp", terms: ["テニス 動画編集", "スコアボード", "パデル", "ハイライト", "試合 スタッツ", "ビーチテニス", "卓球"] },
  "zh-Hans": { code: "zh-cn", terms: ["网球 视频剪辑", "记分牌", "板式网球", "精彩集锦", "比赛统计", "沙滩网球", "乒乓球"] },
  "zh-Hant": { code: "zh-tw", terms: ["網球 影片剪輯", "記分板", "板式網球", "精彩片段", "比賽統計", "沙灘網球", "乒乓球"] },
};

function catalog(tag, page) {
  const language = TRANSLATIONS.find(item => item.tag === tag);
  // Some English keys have a no-break space ("50 GB"). The texts above have a usual space.
  const own = Object.fromEntries(Object.entries(JSON.parse(readFileSync(new URL(`${tag}/${page}.json`, site), "utf8")))
    .map(([english, translated]) => [english.replaceAll("\u00a0", " "), translated]));
  return language.parent ? { ...catalog(language.parent, page), ...own } : own;
}

function text(tag, [page, english]) {
  let result = english;
  // A site text that changed must also stop the English listing, so look it up in a full catalog.
  const translated = catalog(tag === "en" ? "de" : tag, page)[english];
  if (!translated) throw new Error(`${tag}: ${page}.json has no text "${english}"`);
  if (tag !== "en") result = translated;
  // "Automatic detection <span>Preview</span>" becomes "Automatic detection (Preview)".
  result = result.replace(/\s*<span>(.*?)<\/span>/g, " ($1)");
  if (/<[a-z/]/i.test(result)) throw new Error(`${tag}: a tag is in "${result}"`);
  return result;
}

function check(tag, name, value, limit) {
  if ([...value].length > limit) throw new Error(`${tag}: ${name} has ${[...value].length} characters, the limit is ${limit}: ${value}`);
  return value;
}

const list = items => items.map(item => `- ${item}`).join("\n");
const block = value => `\`\`\`text\n${value}\n\`\`\``;

mkdirSync(new URL("listings/", here), { recursive: true });
for (const { tag, name } of LANGUAGES) {
  const { code, terms } = STORE[tag];
  const short = check(tag, "short description", text(tag, SHORT), 270);
  const description = check(tag, "description", DESCRIPTION
    .map(lines => lines.map(line => text(tag, line)).join("\n")).join("\n\n"), 10000);
  const line = (field, items) => items.map(item => check(tag, field, text(tag, item), 200));
  terms.forEach(term => check(tag, "search term", term, 40));
  const words = new Set(terms.join(" ").toLowerCase().split(/\s+/));
  if (terms.length > 7 || words.size > 21) throw new Error(`${tag}: too many search terms or words (${words.size})`);
  writeFileSync(new URL(`listings/${tag}.md`, here), `# ${name} (\`${code}\`)

Made by \`make-listings.mjs\`. Do not change this file by hand.

## Short description

${block(short)}

## Description

${block(description)}

## Product features (one field for each line)

${list(line("feature", FEATURES))}

## Search terms (one field for each line)

${list(terms)}

## Minimum requirements (one field for each line)

${list(line("requirement", MINIMUM))}

## Recommended requirements

${list(line("requirement", RECOMMENDED))}
`);
  console.log(`${tag}: short ${[...short].length}, description ${[...description].length}, ${words.size} search words`);
}
