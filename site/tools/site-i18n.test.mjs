// Tests the languages of the site: the language list, the texts of the pages, and the built pages.
// Run: node --test site/tools/site-i18n.test.mjs
import assert from "node:assert";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { checkCatalogs, readPages, translatePage } from "./build-site.mjs";
import { LANGUAGES, SOURCE, TRANSLATIONS } from "./languages.mjs";
import { mapPageTexts, translationProblem } from "./page-text.mjs";

const german = TRANSLATIONS.find((language) => language.tag === "de");
const page = (path) => readPages().find((one) => one.path === path);

function textsOf(html) {
  const texts = [];
  mapPageTexts(html, (text) => { texts.push(text); return text; });
  return texts;
}

test("the site has the languages of the app, with the same names and parents", () => {
  const kotlin = readFileSync(new URL("../../src/main/kotlin/org/litvin/i18n/AppLanguage.kt", import.meta.url), "utf8");
  const entries = [...kotlin.matchAll(/^ {4}([A-Z_]+)\("([^"]+)", "([^"]+)"(?:, parent = ([A-Z_]+))?\),$/gm)];
  const tagOf = Object.fromEntries(entries.map(([, id, tag]) => [id, tag]));
  assert.deepEqual(
    LANGUAGES.map(({ tag, name, parent }) => ({ tag, name, parent })),
    entries.map(([, , tag, name, parent]) => ({ tag, name, parent: parent && tagOf[parent] })),
  );
});

test("a text keeps its inline tags without the attributes", () => {
  assert.deepEqual(textsOf('<p>Press <kbd>Enter</kbd> or <a href="/faq/">read the <b>FAQ</b></a>, then <a href="/x/">go</a>.</p>'),
    ["Press <kbd>Enter</kbd> or <a>read the <b>FAQ</b></a>, then <a2>go</a2>."]);
});

test("the links of a menu and the label of an icon are separate texts", () => {
  assert.deepEqual(textsOf('<nav>\n  <a href="/">Home</a>\n  <a href="/faq/"><svg><path d=""/></svg> FAQ</a>\n</nav>'), ["Home", "FAQ"]);
});

test("a link around a block is not a part of the text", () => {
  assert.deepEqual(textsOf('<li><a href="/x/"><svg></svg><h3>Title <span>New</span></h3><p>Text</p></a></li>'), ["Title <span>New</span>", "Text"]);
});

test("numbers, file paths, and names are not texts", () => {
  assert.deepEqual(textsOf('<p>1:52:40</p><p><code>~/Library</code></p><p>BananaShot</p><img alt="">'), []);
});

test("a translation can move the tags, and it goes into the page as safe HTML", () => {
  const html = '<p title="A &amp; B">Open <a href="/x/">the page</a> &rarr; now.</p>';
  const translations = { "A & B": 'B "und" A', "Open <a>the page</a> → now.": "<a>Seite</a> jetzt & sofort\u00a0öffnen." };
  assert.equal(mapPageTexts(html, (text) => translations[text]),
    '<p title="B &quot;und&quot; A"><a href="/x/">Seite</a> jetzt &amp; sofort&nbsp;öffnen.</p>');
});

test("a page does not change when each translation is equal to the text", () => {
  const plain = (html) => html.replace(/\s+/g, " ").replace(/&(rarr|hellip|copy|quot);/g, (all, name) => ({ rarr: "→", hellip: "…", copy: "©", quot: '"' })[name]);
  for (const one of readPages()) assert.equal(plain(mapPageTexts(one.html, (text) => text)), plain(one.html), one.file);
});

test("the check finds broken translations", () => {
  assert.equal(translationProblem("Go to <a>home</a>.", "<a>Start</a> öffnen."), null);
  assert.match(translationProblem("Go to <a>home</a>.", "Start öffnen."), /needs the tags/);
  assert.match(translationProblem("<a>x</a> <b>y</b>", "<a><b>x</a></b>"), /wrong order/);
  assert.match(translationProblem("Point {number}", "Punkt {nummer}"), /needs the tags/);
  assert.match(translationProblem("a", "a < b"), /outside a tag/);
  assert.match(translationProblem("a", "a&nbsp;b"), /has &nbsp;/);
});

test("a page in another language has its own address, links, and language", () => {
  const html = translatePage(page("features/"), german, (text) => text);
  assert.match(html, /<html lang="de">/);
  assert.match(html, /<link rel="canonical" href="https:\/\/banana-shot-editor\.app\/de\/features\/">/);
  assert.match(html, /"inLanguage": "de"/);
  assert.match(html, /<a href="\/de\/sports\/">/);
  assert.match(html, /<script src="\/assets\/i18n\/de\.js" defer><\/script>\n<script src="\/assets\/demos\/core\.js"/);
  assert.doesNotMatch(html, /href="\/de\/assets/);
});

test("the privacy notice stays in English for all languages", () => {
  const html = translatePage(page(""), german, (text) => text);
  assert.match(html, /<a href="\/privacy\/" hreflang="en">/);
});

test("the pages in another language use the images of this language", () => {
  assert.match(translatePage(page("changelog/"), german, (text) => text), /src="\/changelog\/2\.0\.0\/zoom\.de\.png"/);
});

test("an English page keeps its HTML", () => {
  assert.equal(translatePage(page("faq/"), SOURCE, (text) => text), page("faq/").html);
});

test("the catalogs have no broken translation", () => {
  assert.deepEqual(checkCatalogs().errors, []);
});
