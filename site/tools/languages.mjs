// The languages of the site: the same languages and names as in the app (src/main/kotlin/org/litvin/i18n/AppLanguage.kt).
// site-i18n.test.mjs compares the two lists.
//
// tag: the BCP 47 tag of the app. path: the folder of the pages. The page view counter accepts only lower case.
// hreflang: the tag for search engines. locale: the Open Graph value.
// hint: the texts of the bar that offers this language (public/assets/language-hint.js), in this language.
// A variant has a parent: its catalog has only the texts that are different from the parent.
export const SOURCE = { tag: "en", path: "", name: "English", hreflang: "en", locale: "en_US",
  hint: { text: "This page is also available in English.", open: "View in English", close: "Close" } };

export const TRANSLATIONS = [
  { tag: "es", path: "es", name: "Español (España)", hreflang: "es", locale: "es_ES",
    hint: { text: "Esta página también está en español.", open: "Ver en español", close: "Cerrar" } },
  { tag: "es-419", path: "es-419", name: "Español (Latinoamérica)", hreflang: "es-419", locale: "es_LA", parent: "es",
    hint: { text: "Esta página también está en español.", open: "Ver en español", close: "Cerrar" } },
  { tag: "ru", path: "ru", name: "Русский", hreflang: "ru", locale: "ru_RU",
    hint: { text: "Эта страница есть и на русском.", open: "Открыть на русском", close: "Закрыть" } },
  { tag: "pt", path: "pt", name: "Português (Brasil)", hreflang: "pt-BR", locale: "pt_BR",
    hint: { text: "Esta página também está em português.", open: "Ver em português", close: "Fechar" } },
  { tag: "pt-PT", path: "pt-pt", name: "Português (Portugal)", hreflang: "pt-PT", locale: "pt_PT", parent: "pt",
    hint: { text: "Esta página também está em português.", open: "Ver em português", close: "Fechar" } },
  { tag: "fr", path: "fr", name: "Français", hreflang: "fr", locale: "fr_FR",
    hint: { text: "Cette page existe aussi en français.", open: "Voir en français", close: "Fermer" } },
  { tag: "de", path: "de", name: "Deutsch", hreflang: "de", locale: "de_DE",
    hint: { text: "Diese Seite gibt es auch auf Deutsch.", open: "Auf Deutsch ansehen", close: "Schließen" } },
  { tag: "ja", path: "ja", name: "日本語", hreflang: "ja", locale: "ja_JP",
    hint: { text: "このページは日本語でもご覧いただけます。", open: "日本語で見る", close: "閉じる" } },
  { tag: "zh-Hans", path: "zh-hans", name: "简体中文", hreflang: "zh-Hans", locale: "zh_CN",
    hint: { text: "本页面也有简体中文版。", open: "查看简体中文版", close: "关闭" } },
  { tag: "zh-Hant", path: "zh-hant", name: "繁體中文", hreflang: "zh-Hant", locale: "zh_TW",
    hint: { text: "本頁面也有繁體中文版。", open: "查看繁體中文版", close: "關閉" } },
];

export const LANGUAGES = [SOURCE, ...TRANSLATIONS];
