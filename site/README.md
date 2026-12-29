# Landing site

The public site of BananaShot: `https://banana-shot-editor.app/`. B-10 in
`docs/backlog.md`. `docs/site/b-10-tasks.md` has the decisions and the tasks.

## Files

- `public/` has the English pages and the assets. Plain HTML and CSS.
- `i18n/` has the translations, and `dist/` is the built site with all
  languages (see "Languages"). Git ignores `dist/`. Do not edit it.
- Each page is `public/<name>/index.html`. The URL is `/<name>/`.
- `public/assets/site.css` has all styles. The colors come from
  `Palette.kt` of the app.
- The text of a button (`.btn`) is in a `<span>`. The style centers the text
  with this `<span>`.
- Each page has the Open Graph tags (`og:*`, `twitter:card`) for the link
  previews in chats and social networks. All pages use the image
  `public/assets/og-image.jpg`. Its source is in `design/social-preview/`.
  When you add a page, copy the tags and change the title, the description,
  and the URL.
- Each page has its own copy of the header and the footer. When you add a
  page or change a link, change all pages, `404.html`, and `sitemap.xml`.
- The root has icon files at fixed paths: `favicon.ico` (16, 32, and
  48 px), `apple-touch-icon.png`, and `apple-touch-icon-precomposed.png`
  (180 px). Browsers, link previews, and crawlers ask for these paths even
  when a page does not link to them. Without the files, each request got
  the 404 page (B-58). The source is `design/app-icon/`. When the app
  icon changes, make these files again.
- `public/features/index.html` shows the features in groups (B-81). Each
  feature has an anchor id. The feature tiles of the home page link to
  these ids. When you rename an id, change the tile too.
- The guides are in `public/guides/<name>/index.html`. When you add a guide,
  add it to the list on `public/guides/index.html` and to `sitemap.xml`.
  The rules for the text are in `docs/marketing/seo.md`, section 6.

## Languages

The site has the languages of the app (`tools/languages.mjs`, the same list as
`AppLanguage.kt`). English is in `public/`. The build makes a copy of each page
for each other language in `dist/<language>/`, for example
`https://banana-shot-editor.app/de/features/`.

- Write only the English page. The build adds the language menu, the
  `hreflang` links, the addresses of the language, the JSON-LD, and the
  sitemap entries. A new page gets all languages without more work.
- The translations are in `i18n/<language>/<page>.json`. The key is the
  English text, and the value is the translation. `common.json` has the texts
  of many pages, and `scripts.json` has the texts of the scripts.
- A text is all text between two block tags. Inline tags stay in the text in
  a short form without attributes: `Read the <a>FAQ</a>.` A second link is
  `<a2>`. The translation needs the same tags.
- `es-419` and `pt-PT` have only the texts that are different from `es` and
  `pt`.
- When an English text changes, its old translation is not valid any more.
  The page shows the English text until the new translation exists.
- In a script, write a text for the visitor as `tr("…")` with double quotes.
  Placeholders are `{name}`. The demos are copies of app screens: use the
  exact texts of the app catalogs (`src/main/resources/i18n/`).
- An image with a language in its name (`zoom.de.png` next to `zoom.png`)
  replaces the English image on the pages of this language.
- The privacy page is in English only.
- The bar above the header (`assets/language-hint.js`) offers the page in the
  language of the browser. Its texts are in `tools/languages.mjs`. To see it
  again after you closed it, delete `bananashot-language-hint` in the local
  storage of the browser.

After a change of an English text:

```bash
node site/tools/build-site.mjs --fill    # adds the new texts with "" and removes the unused texts
node site/tools/build-site.mjs --check   # lists the missing texts and the errors
node --test site/tools/site-i18n.test.mjs
```

Write the translations of the empty texts with the terms of
`docs/localization/glossary.md`. An empty text counts as missing.

## Rules

- `public/privacy/index.html` is the only full text of the privacy notice.
  The app opens `https://banana-shot-editor.app/privacy/`. Do not change this
  path. Old builds open it for 6 months after their build date.
- When the privacy text changes, also check the short texts in the app
  (`PrivacyPage.kt`, `AnalyticsConsentDialog`). The maintainer notes are in
  `docs/analytics/privacy-notice.md` and `docs/feedback/privacy-notice.md`.
- At each release, add the version to `public/changelog/index.html`.
  Also change `softwareVersion` in the JSON-LD of `public/index.html`.

## Search data

The plan is in `docs/marketing/seo.md`.

- `public/index.html` has JSON-LD (structured data) for the app, the
  author, and the site. When a fact on the page changes (the price, the
  system, the formats, the features), change the JSON-LD too.
- `public/faq/index.html` has a FAQPage JSON-LD block. A script makes it
  from the questions on the page. Do not edit the block by hand. After each
  change of the FAQ, run from the repository root:

  ```bash
  node site/tools/faq-jsonld.mjs
  ```

  The script needs the markup `<details id="..."><summary>...</summary><div>...</div></details>`
  for each question.
- `public/sitemap.xml` has a `<lastmod>` date for each page. When you
  change the text of a page, set its date to the day of the change.

## Preview

Run the site on your computer (it uses the wrangler of `analytics-worker`):

```bash
analytics-worker/node_modules/.bin/wrangler dev --config site/wrangler.toml --port 8790 --local
```

Wrangler builds `dist/` at the start and after each change in `public/`,
`i18n/`, or `tools/`. Then open `http://localhost:8790/`. The IDE can also start the
configuration `site` in `.claude/launch.json`.

## Setup file for the Microsoft Store

`https://banana-shot-editor.app/store/<version>/BananaShot-win-Setup.exe`
gives the setup file of a GitHub release with no redirect. The Microsoft
Store refuses the GitHub address, because it redirects. The code is
`store-download.js`. Do not remove this path: the Store downloads the app
from it. Test it with `node --test site/tools/store-download.test.mjs`.

## Deploy

GitHub Actions can do the deploy: run the workflow "Cloudflare deploy" from `master` and select "Site and www-redirect".
Wrangler builds `dist/` before the deploy.
Setup of the token: see `.github/workflows/cloudflare-deploy.yml`.

To deploy from your computer, use these commands.

From the repository root:

```bash
analytics-worker/node_modules/.bin/wrangler deploy --config site/wrangler.toml
```

`wrangler.toml` connects the domain `banana-shot-editor.app` to the site.
The site has a small Worker (`worker.js`, see "Bot counter") and no secrets.

`www-redirect/` is a separate small Worker. It redirects
`www.banana-shot-editor.app` to the domain without www (301, same path and
query). Deploy it again only when you change it:

```bash
analytics-worker/node_modules/.bin/wrangler deploy --config site/www-redirect/wrangler.toml
```

## Page view counter

The cockpit shows the exact page views of the site. Cloudflare Web Analytics
samples its data, so its numbers are only estimates. Thus the site counts
page views with its own script:

- `public/assets/count.js` sends one beacon for each page view to the
  analytics Worker (`POST /v1/site`). The body is the page path and
  `document.referrer`. Each page loads the script at the end of `<body>`.
  `404.html` gives the path `/404` in `data-path`.
- The analytics Worker accepts only the origin `https://banana-shot-editor.app`.
  It adds 1 to a daily total in the table `site_daily` of its D1 database
  (migration `0004_site_views.sql`). It keeps only the referrer host, the
  country code of Cloudflare, and the device type. It does not count bots.
- When you add a page, add the script tag to it.
- Your own visits: open any page once with `?nocount` in the address, for
  example `https://banana-shot-editor.app/?nocount`. The script then keeps
  the flag `bananashot-nocount` in `localStorage` and sends nothing from this
  browser. Do this in each browser and on each device. `?nocount=off`
  removes the flag. A private window does not keep the flag. A browser with
  the flag shows the mark "Not counted" in the bottom-left corner.

## Bot counter

Most bots do not run scripts, so the beacon does not see them. The beacon
also ignores the bots that run scripts. Thus bots are counted separately:

- `worker.js` is the Worker of the site. It serves the files with
  `env.ASSETS`. For each HTML answer, it calls the analytics Worker over the
  service binding `ANALYTICS` (RPC entrypoint `SiteCounter`) with the path,
  the status, and the user agent.
- The analytics Worker finds the bot name from the user agent (`botName` in
  `analytics-worker/src/site.ts`). It adds 1 to a daily total in
  `site_bot_daily` (migration `0005_site_bots.sql`). It does not store a
  request of a person. For a 404, the row keeps the requested path, for
  example `404 /wp-login.php`. A long or unusual path is `404 (other)`.
- `run_worker_first` sends only the requests outside `/assets/` to the
  Worker. A failure of the counter does not change the answer.
- Deploy the analytics Worker before the site: the site needs the
  entrypoint `SiteCounter`.

Web Analytics uses the automatic setup of Cloudflare. Cloudflare adds the
beacon script to the pages, so the files have no Web Analytics script. The
cockpit does not read Web Analytics. When you turn it off in the Cloudflare
dashboard, remove its paragraph from the "This site" section of the privacy
page.
