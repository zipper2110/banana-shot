// The bar above the header: it offers the page in the language of the browser (site decision 118).
// site/tools/build-site.mjs puts this script before the header, so that the page does not move after it shows.
// The site never changes the language by itself. The bar stays away after the visitor closes it or selects a language
// in the menu. Only then does the script keep one flag on the device (privacy page, "This site").
(function () {
  var LANGUAGES = []; // The build puts the languages of site/tools/languages.mjs here.
  var FLAG = "bananashot-language-hint";
  var script = document.currentScript;

  // The site language for a browser language, with the rules of the app (AppLanguage.forLocale), or undefined.
  function siteLanguage(tag) {
    var parts = tag.toLowerCase().split("-"), base = parts[0];
    var region = parts.slice(1).filter(function (part) { return /^([a-z]{2}|\d{3})$/.test(part); })[0] || "";
    function has(part) { return parts.indexOf(part) > 0; }
    var wanted = base;
    if (base === "es" && !/^(es|gq)?$/.test(region)) wanted = "es-419";
    if (base === "pt" && !/^(br)?$/.test(region)) wanted = "pt-pt";
    if (base === "zh") wanted = has("hant") || (!has("hans") && /^(tw|hk|mo)$/.test(region)) ? "zh-hant" : "zh-hans";
    return LANGUAGES.filter(function (language) { return language.tag.toLowerCase() === wanted; })[0];
  }

  // The language to offer: the first browser language that the site has. There is no offer when the reader of this
  // language can read the page: the two kinds of Spanish and of Portuguese are near, the two Chinese scripts are not.
  function offer(browserTags, pageTag) {
    for (var i = 0; i < browserTags.length; i++) {
      var language = siteLanguage(browserTags[i]);
      if (!language) continue;
      var base = language.tag.split("-")[0];
      var canRead = language.tag === pageTag || (base !== "zh" && base === pageTag.split("-")[0]);
      return canRead ? null : language;
    }
    return null;
  }

  function keepAway() {
    try { localStorage.setItem(FLAG, "off"); } catch (e) { /* Blocked storage: the bar closes only on this page. */ }
  }

  // A language of the menu is a decision of the visitor.
  document.addEventListener("click", function (event) {
    if (event.target.closest && event.target.closest(".lang ul a")) keepAway();
  });

  try { if (localStorage.getItem(FLAG)) return; } catch (e) { /* Blocked storage: show the bar. */ }
  var language = offer(navigator.languages || [navigator.language || ""], document.documentElement.lang);
  if (!language) return;

  var bar = document.createElement("aside");
  bar.className = "lang-hint";
  bar.lang = language.tag;
  var text = document.createElement("p");
  text.append(language.hint.text);
  var link = document.createElement("a");
  link.href = "/" + (language.path ? language.path + "/" : "") + script.getAttribute("data-path");
  link.hreflang = language.tag;
  link.textContent = language.hint.open;
  link.addEventListener("click", function () { link.hash = location.hash; });
  text.append(link);
  var close = document.createElement("button");
  close.type = "button";
  close.setAttribute("aria-label", language.hint.close);
  close.textContent = "×";
  close.addEventListener("click", function () { keepAway(); bar.remove(); });
  bar.append(text, close);
  script.after(bar);
})();
