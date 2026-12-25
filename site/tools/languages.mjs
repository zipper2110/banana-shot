// The languages of the site: the same languages and names as in the app (src/main/kotlin/org/litvin/i18n/AppLanguage.kt).
// site-i18n.test.mjs compares the two lists.
//
// tag: the BCP 47 tag of the app. path: the folder of the pages. The page view counter accepts only lower case.
// hreflang: the tag for search engines. locale: the Open Graph value.
// A variant has a parent: its catalog has only the texts that are different from the parent.
export const SOURCE = { tag: "en", path: "", name: "English", hreflang: "en", locale: "en_US" };

export const TRANSLATIONS = [
  { tag: "es", path: "es", name: "Español (España)", hreflang: "es", locale: "es_ES" },
  { tag: "es-419", path: "es-419", name: "Español (Latinoamérica)", hreflang: "es-419", locale: "es_LA", parent: "es" },
  { tag: "ru", path: "ru", name: "Русский", hreflang: "ru", locale: "ru_RU" },
  { tag: "pt", path: "pt", name: "Português (Brasil)", hreflang: "pt-BR", locale: "pt_BR" },
  { tag: "pt-PT", path: "pt-pt", name: "Português (Portugal)", hreflang: "pt-PT", locale: "pt_PT", parent: "pt" },
  { tag: "fr", path: "fr", name: "Français", hreflang: "fr", locale: "fr_FR" },
  { tag: "de", path: "de", name: "Deutsch", hreflang: "de", locale: "de_DE" },
  { tag: "ja", path: "ja", name: "日本語", hreflang: "ja", locale: "ja_JP" },
  { tag: "zh-Hans", path: "zh-hans", name: "简体中文", hreflang: "zh-Hans", locale: "zh_CN" },
  { tag: "zh-Hant", path: "zh-hant", name: "繁體中文", hreflang: "zh-Hant", locale: "zh_TW" },
];

export const LANGUAGES = [SOURCE, ...TRANSLATIONS];
