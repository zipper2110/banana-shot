// Writes the FAQPage JSON-LD of public/faq/index.html from the questions on the page. The JSON-LD must
// have the same text as the page, thus do not edit the block by hand. Run this script after each change of the FAQ:
//
//   node site/tools/faq-jsonld.mjs           writes the block
//   node site/tools/faq-jsonld.mjs --check   only checks the block, exit code 1 if it is old
//
// build-site.mjs uses withFaqJsonLd for the pages of the other languages.
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const FILE = fileURLToPath(new URL("../public/faq/index.html", import.meta.url));
const START = '<script type="application/ld+json" id="faq-jsonld">';
const END = "</script>";

const ENTITIES = { nbsp: " ", amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", "#39": "'", copy: "©", rarr: "→" };

function toText(html) {
  return html
    .replace(/<\/(p|li)>/g, " ")
    .replace(/<[^>]+>/g, "")
    .replace(/&([a-z]+|#\d+);/g, (m, name) => {
      if (!(name in ENTITIES)) throw new Error(`Unknown entity ${m}. Add it to ENTITIES.`);
      return ENTITIES[name];
    })
    .replace(/\s+/g, " ")
    .trim();
}

function questionsOf(html) {
  const questions = [...html.matchAll(/<details id="[^"]+"[^>]*>\s*<summary>([\s\S]*?)<\/summary>\s*<div>([\s\S]*?)<\/div>\s*<\/details>/g)]
    .map(([, question, answer]) => ({
      "@type": "Question",
      name: toText(question),
      acceptedAnswer: { "@type": "Answer", text: toText(answer) },
    }));
  if (questions.length === 0) throw new Error("No questions found. Did the markup of the FAQ change?");
  return questions;
}

/** The page with a JSON-LD block that has the questions of the page. [language] is a BCP 47 tag, or null for no tag. */
export function withFaqJsonLd(html, language = null) {
  const data = { "@context": "https://schema.org", "@type": "FAQPage", ...(language && { inLanguage: language }), mainEntity: questionsOf(html) };
  // "</" in a string must not close the script element.
  // Keep the line ends of the file (CRLF or LF).
  const eol = html.includes("\r\n") ? "\r\n" : "\n";
  const json = JSON.stringify(data, null, 2).replace(/<\//g, "<\\/").replace(/\n/g, `${eol}  `);
  const block = `${START}${eol}  ${json}${eol}  ${END}`;

  const start = html.indexOf(START);
  return start >= 0
    ? html.slice(0, start) + block + html.slice(html.indexOf(END, start) + END.length)
    : html.replace("</head>", () => `  <!-- Made by site/tools/faq-jsonld.mjs. Do not edit by hand. -->${eol}  ${block}${eol}</head>`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const html = readFileSync(FILE, "utf8");
  const updated = withFaqJsonLd(html);
  const count = questionsOf(html).length;
  if (process.argv.includes("--check")) {
    if (updated !== html) {
      console.error("The FAQ JSON-LD is old. Run: node site/tools/faq-jsonld.mjs");
      process.exit(1);
    }
    console.log(`The FAQ JSON-LD is current (${count} questions).`);
  } else {
    writeFileSync(FILE, updated);
    console.log(`Wrote the FAQ JSON-LD (${count} questions).`);
  }
}
