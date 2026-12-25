// The language menu of the header (made by site/tools/build-site.mjs). The menu works without this script.
// The script closes the menu after a click outside or Escape, and it keeps the place on the page: a visitor who
// reads /features/#replay goes to /de/features/#replay. (language-hint.js keeps the flag that the visitor selected a language.)
(function () {
  var menu = document.querySelector("details.lang");
  if (!menu) return;
  document.addEventListener("click", function (event) {
    if (menu.open && !menu.contains(event.target)) menu.open = false;
  });
  menu.addEventListener("keydown", function (event) {
    if (event.key !== "Escape" || !menu.open) return;
    menu.open = false;
    menu.querySelector("summary").focus();
  });
  menu.addEventListener("click", function (event) {
    var link = event.target.closest("a");
    if (link) link.hash = location.hash;
  });
})();
