// Finds the texts of an HTML page, and puts the translations in their place.
//
// A text is a sentence, a title, or a button caption: all text between two block tags. Inline tags stay in the text as
// short tags without attributes, so that a translation can move them but cannot break a link:
//
//   <p>Press <kbd>Enter</kbd> or <a href="/faq/">read the <b>FAQ</b></a>.</p>
//   gives "Press <kbd>Enter</kbd> or <a>read the <b>FAQ</b></a>."
//
// A second tag of the same type has a number: <a>, <a2>, <a3>.

const TOKENS = /<!--[\s\S]*?-->|<(script|style)\b[\s\S]*?<\/\1>|<svg\b[\s\S]*?<\/svg>|<(?:"[^"]*"|[^">])+>|[^<]+/g;
const INLINE = new Set(["a", "abbr", "b", "br", "code", "em", "i", "kbd", "small", "span", "strong", "sub", "sup", "svg", "time"]);
const VOID = new Set(["br", "svg"]);
const TEXT_ATTRIBUTES = /(\s(?:alt|title|aria-label|placeholder|data-show|data-hide)=")([^"]*)(")/g;
const TEXT_META = /^<meta (?:name="(?:description)"|property="og:(?:title|description|image:alt)") content="/;
// Names that are the same in all languages.
const NAMES = /^(?:BananaShot|© \d+ Dmitrii Litvin\. BananaShot)$/;
const ENTITIES = { amp: "&", quot: '"', apos: "'", "#39": "'", nbsp: "\u00a0", copy: "©", rarr: "→", larr: "←", hellip: "…", ndash: "–", mdash: "—", middot: "·", times: "×" };

export function decode(html) {
  return html.replace(/&([a-z]+|#\d+);/gi, (all, name) => {
    if (name === "lt" || name === "gt") return all;
    if (!(name in ENTITIES)) throw new Error(`Unknown entity ${all}. Add it to ENTITIES in page-text.mjs.`);
    return ENTITIES[name];
  });
}

function encode(text) {
  return text.replace(/&(?!(?:lt|gt);)/g, "&amp;").replace(/\u00a0/g, "&nbsp;");
}

const encodeAttribute = (text) => encode(text).replace(/"/g, "&quot;");

const tagName = (token) => /^<\/?([a-z0-9]+)/i.exec(token)?.[1].toLowerCase();
const isText = (token) => !token.startsWith("<");
const needsTranslation = (text) => /\p{L}/u.test(text) && !NAMES.test(text);

/** Changes each text of the page with translate(text). Returns the new page. */
export function mapPageTexts(html, translate) {
  const change = (text) => {
    const shown = text.replace(/[ \t\r\n]+/g, " ").trim();
    return needsTranslation(shown) ? translate(shown) : shown;
  };
  const tokens = html.match(TOKENS).map((token) => {
    if (isText(token) || token.startsWith("<!--") || token.startsWith("<script") || token.startsWith("<style")) return token;
    if (TEXT_META.test(token)) return token.replace(/content="([^"]*)"/, (all, value) => `content="${encodeAttribute(change(decode(value)))}"`);
    if (token.startsWith("<meta") || token.startsWith("<svg")) return token;
    return token.replace(TEXT_ATTRIBUTES, (all, before, value, after) => value.trim() === "" ? all : before + encodeAttribute(change(decode(value))) + after);
  });
  let out = "";
  let run = [];
  const flush = () => { out += mapRun(run, change); run = []; };
  for (const token of tokens) {
    if (isText(token) || INLINE.has(tagName(token))) run.push(token);
    else { flush(); out += token; }
  }
  flush();
  return out;
}

/** The index of the end tag for the start tag at [start], or -1 when it is not in the list. */
function endOf(tokens, start) {
  const name = tagName(tokens[start]);
  if (VOID.has(name)) return start;
  let depth = 0;
  for (let i = start; i < tokens.length; i++) {
    if (isText(tokens[i]) || tagName(tokens[i]) !== name) continue;
    depth += tokens[i].startsWith("</") ? -1 : 1;
    if (depth === 0) return i;
  }
  return -1;
}

function mapRun(tokens, change) {
  const hasText = (token) => isText(token) && token.trim() !== "";
  if (!tokens.some(hasText)) return tokens.join("");
  // Split the run into its top parts: a text, an element with its content, or a tag without its partner.
  const parts = [];
  for (let i = 0; i < tokens.length; i++) {
    if (isText(tokens[i])) { parts.push({ tokens: [tokens[i]], text: hasText(tokens[i]) }); continue; }
    const end = tokens[i].startsWith("</") ? -1 : endOf(tokens, i);
    if (end < 0) { parts.push({ tokens: [tokens[i]], open: true }); continue; }
    parts.push({ tokens: tokens.slice(i, end + 1), element: true });
    i = end;
  }
  // A tag without its partner contains a block (for example a link around a title). It is a border of the text.
  if (parts.some((part) => part.open)) {
    let out = "", group = [];
    for (const part of [...parts, { open: true, tokens: [] }]) {
      if (part.open) { out += mapRun(group, change) + part.tokens.join(""); group = []; } else group.push(...part.tokens);
    }
    return out;
  }
  // Only elements, and no text between them (a menu, or an icon and a label): each element has its own text.
  if (!parts.some((part) => part.text)) {
    return parts.map((part) => {
      // A file path or a key is not a text.
      if (!part.element || part.tokens.length === 1 || /^(code|kbd)$/.test(tagName(part.tokens[0]))) return part.tokens.join("");
      return part.tokens[0] + mapRun(part.tokens.slice(1, -1), change) + part.tokens.at(-1);
    }).join("");
  }
  // An icon or a line break at the start or the end is not a part of the text.
  const isEdge = (part) => !part.text && !part.tokens.some(hasText);
  let first = 0, last = parts.length;
  while (isEdge(parts[first])) first++;
  while (isEdge(parts[last - 1])) last--;
  const join = (list) => list.flatMap((part) => part.tokens).join("");
  return join(parts.slice(0, first)) + mapText(parts.slice(first, last).flatMap((part) => part.tokens), change) + join(parts.slice(last));
}

function mapText(tokens, change) {
  const tags = new Map();
  const counts = {};
  const open = [];
  const source = tokens.map((token) => {
    if (isText(token)) return decode(token);
    const name = tagName(token);
    if (token.startsWith("</")) {
      const id = open.pop();
      tags.set(`/${id}`, token);
      return `</${id}>`;
    }
    counts[name] = (counts[name] ?? 0) + 1;
    const id = counts[name] === 1 ? name : name + counts[name];
    tags.set(id, token);
    if (VOID.has(name)) return `<${id}>`;
    open.push(id);
    return `<${id}>`;
  }).join("");
  const [, before, after] = /^([ \t\r\n]*)[\s\S]*?([ \t\r\n]*)$/.exec(source);
  // A text with letters only in code or keys (for example a file path) stays as it is.
  if (!needsTranslation(source.replace(/<(code\d*|kbd\d*)>[\s\S]*?<\/\1>/g, "").replace(/<[^>]*>/g, "").trim())) return tokens.join("");
  const target = change(source);
  return before + target.split(/(<\/?[a-z]+\d*>)/).map((part) => {
    const tag = /^<(\/?[a-z]+\d*)>$/.exec(part);
    return tag ? tags.get(tag[1]) : encode(part);
  }).join("") + after;
}

/** The short tags of a text, and the {placeholders} of a script text, in a fixed order. */
const marks = (text) => (text.match(/<\/?[a-z]+\d*>|\{\w+\}/g) ?? []).sort().join(" ");

/** What is wrong with the translation, or null. A translation must have the same tags and placeholders as the text. */
export function translationProblem(text, translation) {
  if (marks(text) !== marks(translation)) return `needs the tags [${marks(text)}], has [${marks(translation)}]`;
  const open = [];
  for (const [, slash, id] of translation.matchAll(/<(\/?)([a-z]+\d*)>/g)) {
    if (VOID.has(id.replace(/\d+$/, ""))) continue;
    if (!slash) open.push(id);
    else if (open.pop() !== id) return "has tags in a wrong order";
  }
  if (/<(?!\/?[a-z]+\d*>)|>(?<!<\/?[a-z]+\d*>)/.test(translation)) return "has < or > outside a tag";
  const entity = /&(?!lt;|gt;)(?:[a-z]+|#\d+);/i.exec(translation);
  if (entity) return `has ${entity[0]}. Write the character`;
  if (translation !== translation.trim()) return "has a space at the start or the end";
  return null;
}
