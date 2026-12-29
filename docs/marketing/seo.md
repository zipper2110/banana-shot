# SEO and AI search: outline

Written on 2026-10-17. This file adds detail to the channel "Site SEO and
how-to articles" in `strategy.md`, section 5. It also covers AI search:
ChatGPT search, Perplexity, Google AI Overviews, Copilot, and Claude.

The search phrases in this file are guesses. Google Search Console and Bing
Webmaster Tools show the real phrases after some weeks. Replace the guesses
with real data then.

## 1. Summary

- The site has a good technical base. Do not rebuild it. Add to it.
- The site has only one page that talks about the product. A search engine
  can rank it for only a few phrases. More pages that answer real questions
  give more ways to find the app.
- AI search engines repeat what other sites say about a product. Mentions on
  Reddit, forums, YouTube, catalogs, and comparison articles are more
  important for AI search than the site itself.
- ChatGPT search and Copilot use the Bing index. Register the site with Bing,
  not only with Google.
- Each page must state facts in plain sentences: what the app is, the price,
  the system, the file formats. AI answers copy such sentences.

## 2. What the site does well now

- Each page has its own `<title>`, description, and canonical URL.
- `robots.txt` lets all crawlers in. `sitemap.xml` lists all pages.
- The pages are static HTML. They load fast and need no JavaScript for the
  text. Crawlers that do not run JavaScript (most AI crawlers) see all text.
- The demos have an `aria-label` that describes each screen in words.
- The FAQ answers 16 questions, each with its own anchor.
- The author section and the real match videos show a real
  person and a real product. Search engines and AI engines value this.
- The `<title>` of the home page uses the search words "tennis match video
  editor for Windows" (decision 20 in `docs/site/b-10-tasks.md`).
- The bot counter shows Googlebot, Bingbot, OpenAI, Anthropic, and other
  crawlers. `count.js` keeps the referrer host. Thus the cockpit can show
  visits from `chatgpt.com` or `perplexity.ai`.

## 3. Gaps

| Gap | Effect |
|---|---|
| No structured data (JSON-LD) | Search engines and AI engines must guess the price, the system, and the type of the product |
| No Google Search Console and no Bing Webmaster Tools | No data about search phrases. ChatGPT and Copilot can miss the site |
| Cloudflare can block AI crawlers by default on new domains | AI search can have no access to the site, although `robots.txt` allows it |
| Only one product page | The site can rank only for "tennis video editor" phrases |
| No pages for "how to" questions | People who search for a solution do not find the app |
| No comparison pages | AI answers to "SwingVision alternative" do not include the app |
| `sitemap.xml` has no `<lastmod>` | Crawlers do not know which pages changed |
| Few words like "highlights", "score overlay", "dead time" | Searches with these words do not find the home page |
| Few mentions on other sites | AI engines do not know the app exists |

## 4. Search phrases (guesses)

Put each group on one page. Do not put the same group on two pages.

| Group | Example phrases | Page |
|---|---|---|
| Product | tennis match video editor, tennis video editing software, tennis video editor for PC | Home |
| Scoreboard | add scoreboard to tennis video, tennis score overlay, tennis scoreboard for video | How-to page |
| Dead time | cut dead time from tennis video, tennis match only points, shorten tennis match video | How-to page |
| Highlights | make tennis highlights, tennis highlight video from full match | How-to page |
| Recording | how to record a tennis match with a phone, best camera position for tennis | How-to page |
| Alternatives | SwingVision alternative, free SwingVision for Windows, Tennis Studio alternative | Comparison page |
| Padel | padel match video editor, padel scoreboard video | Padel page |
| Coaches and parents | tennis video analysis for coaches, junior tennis match video | Later pages |

## 5. Phase A: the base (this week, 2 to 4 hours)

- [x] Register the site in Google Search Console. Send `sitemap.xml`.
      Done on 2026-10-17, as a Domain property (DNS verification).
- [x] Register the site in Bing Webmaster Tools. Import the data from
      Google Search Console. Send `sitemap.xml`. Done on 2026-10-17.
- [x] In the Cloudflare dashboard, open "AI Crawl Control" (or "Bots") for
      the domain. Make sure that it does not block the AI crawlers of
      search: `OAI-SearchBot`, `ChatGPT-User`, `PerplexityBot`,
      `Claude-SearchBot`, `Claude-User`, and Bingbot. Make sure that the
      "managed robots.txt" does not add rules. Then open
      `https://banana-shot-editor.app/robots.txt` and compare it with the
      file in the repository. Done on 2026-10-17: in 7 days, Cloudflare
      allowed all 153 requests of AI crawlers (Google, Apple, OpenAI, Meta,
      Microsoft, and more). 0 requests were blocked. "Bot Preference Sync"
      is off, and the live `robots.txt` is the same as the file in the
      repository. Decision: allow all AI crawlers, also the crawlers for
      training. For a new free app, to be known is more important.
- [x] Turn on "Crawler Hints" in Cloudflare. It tells Bing and other engines
      about changed pages (IndexNow). Done on 2026-10-17.
- [x] Add JSON-LD to the home page. Done on 2026-10-17: `WebSite`,
      `Person` (the author, `sameAs` GitHub), and `SoftwareApplication`
      (price 0, Windows 10 and 11, version, download URL, features,
      license). Decisions:
      - No `screenshot`: the site has no image file of the app screen. The
        demos are HTML. Add it when a real screenshot file exists.
      - No `VideoObject` for the two match videos: the page shows only a
        link with a still image, not a player. Google uses `VideoObject`
        only for a video that plays on the page. Add it with the tutorial
        video, if the page embeds the player.
      - Add the YouTube channel to `sameAs` after YouTube verifies it.
- [x] Add JSON-LD `FAQPage` to the FAQ. Google shows FAQ results only for a
      few official sites, but AI engines and Bing read it. Done on
      2026-10-17. The script `site/tools/faq-jsonld.mjs` makes the block
      from the page, so the text is always the same (`site/README.md`,
      "Search data").
- [x] Add `<lastmod>` to each URL in `sitemap.xml`. Done on 2026-10-17. The
      rule is in `site/README.md` and in `docs/release-checklist.md`.
- [x] Deploy the site. Then test the home page and the FAQ in the Google
      Rich Results Test and the Schema.org validator. Done on 2026-10-17:
      the home page has 1 valid item (Software App). The only issue is the
      optional `aggregateRating`. Do not add ratings until real users give
      them. For the FAQ, the Google test shows "No items detected", because
      Google shows FAQ results only for official sites. The JSON-LD of the
      live FAQ is valid JSON with all 16 questions.
- [x] Add the missing search words to the home page where they fit
      naturally: "highlights", "score overlay", "dead time". Follow the site
      copy style. Do not fill the page with keywords. Done on 2026-10-17:
      the meta description, the JSON-LD description, "How it works", step 4,
      and the scoreboard feature. The meta description and the JSON-LD do
      not say "short video", because a video with only the points is often
      20 to 30 minutes long (decision 38 in `docs/site/b-10-tasks.md`).
- [x] Add facts to the download page: the latest version, the date, and the
      file size. AI answers like exact facts. Done on 2026-10-17. The
      release checklist has the rule to change them.
- [x] GitHub repository: add a one-sentence description with the site link.
      Add the topics `tennis`, `video-editor`, `scoreboard`, `padel`,
      `windows`. The README must start with one plain sentence about what
      the app does. Done on 2026-10-17: the description, the website link,
      and 12 topics (also `video-editing`, `sports-video`, `match-video`,
      `highlights`, `desktop-app`, `kotlin`, `ffmpeg`). The README already
      had a plain first sentence and the site link.

## 6. Phase B: pages that answer questions (months 1 to 3)

This phase replaces the item "Write 3 to 5 how-to pages" in `strategy.md`,
Phase 2.

### Rules for each page

- One page answers one question. The URL contains the main words, for
  example `/guides/tennis-video-scoreboard/`.
- The first paragraph gives the answer in two or three sentences. The rest
  gives the steps and the details. AI engines quote the first paragraph.
- Each page shows the steps with any tool first, and then with BananaShot.
  An honest page gets more links and more trust than an advertisement.
- Use real screenshots and frames from your own matches.
- Each page has a date and the author name.
- Add the page to the header or to a "Guides" page, to `sitemap.xml`, and
  to the footer of the other pages (see `site/README.md`).
- Add a `HowTo` or `Article` JSON-LD block.

### Pages in order

1. How to add a scoreboard to a tennis video. Done on 2026-10-18:
   `/guides/tennis-video-scoreboard/`. Decisions:
   - The guides are under `/guides/`. The page `/guides/` lists them. The
     footer of each page has the link "Guides" after FAQ. The header does
     not change, because seven items do not fit in one line at 360 px
     (decision 32 in `docs/site/b-10-tasks.md`).
   - The page shows the scoring demo of the home page as its picture. Real
     screenshots or frames of the author can replace it later.
   - The page names general editors (DaVinci Resolve, Premiere Pro, CapCut,
     Shotcut) but no other tennis apps, and gives no prices. Thus no fact
     on the page can become old.
   - The page has an `Article` JSON-LD block. Its author is the `Person` of
     the home page.
   - An "At a glance" table compares the three ways. Where a fact is not
     the same for all phone apps, the cell says "Depends on the app". On a
     phone, the cells get smaller so that the BananaShot column stays
     visible (`.compare` in `site.css`).
2. How to cut the dead time from a tennis match video. Done on 2026-10-18:
   `/guides/cut-dead-time-tennis-video/`.
3. How to record a tennis match with a phone. Done on 2026-10-18:
   `/guides/record-tennis-match-with-phone/`. It uses the setup of the
   author: a phone on the back fence or on a tripod behind the baseline.
   The storage number (about 50 GB for a two-hour match in 4K 60fps) is the
   same as on the home page and the FAQ.
4. How to make a highlights video of a tennis match. Done on 2026-10-18:
   `/guides/tennis-highlights-video/`. It links to the singles highlights
   of the author on YouTube.
5. SwingVision alternatives for Windows. Done on 2026-10-18:
   `/guides/swingvision-alternatives-windows/`. The page shows the date of
   the check. Sources, checked on 2026-10-18 (SwingVision: 2026-12-29):
   - SwingVision: iPhone, iPad, Mac, and Android 13 or later. There is no
     Windows app. Sources:
     - Android: `https://blog.swing.vision/2026/11/18/swingvision-android/`.
       The Android app does not record. The user records with the camera app
       of the phone and imports the video.
     - Other cameras (a GoPro is an example) and the camera position:
       `https://swing.vision/guides/import-existing-footage`.
       The position is a recommendation for the best results, not a
       minimum: behind the baseline, at least 5 feet high, both baselines
       in view.
     - Plans: `https://swing.vision/subscribe`. The free plan cuts the dead
       time and shows shot statistics, up to 8 hours per month. The automatic
       scoring and the full court line calls need Pro. Do not write that all
       line calls need Pro: the page tells this only of full court calls.
     - Price: the US App Store page. Pro: $179.99 per year (the listing also
       shows two different monthly prices, so the page gives only the yearly
       price).
     - The pages of `swing.vision` need a browser with JavaScript.
     - Before 2026-12-29, the page said "Apple devices only" and that the
       iPhone or iPad must record the match. Do not use these claims again.
   - Rallytics: `https://rallytics.app/`. Windows and Mac, AI rally
     detection, a low-resolution copy goes to the analysis, 2 free hours,
     packs from $4.99, $89.99 per year. No score on its site.
   - Tennis Studio: the Microsoft Store listing `9mwj0rtzbmqm`. Cut, crop,
     rotate, score overlay from the Garmin watch app or by hand. No price
     was readable, so the page links to the store.
   - The test of the author (October 2026), shown on the page as "In my
     test": Rallytics often froze, its interface is hard to use, and it
     has only the cut (no score, no color correction, no crop or
     rotation). Tennis Studio is basic and cost $8; its scoreboard has one
     style; it can crop and rotate, but has no color correction. Both have
     a slower way to mark and change points, a less flexible export, and
     no thumbnail tool.
   Check these facts again every 6 months, or when a user reports a change.
   Change the date on the page and in the JSON-LD (`dateModified`).
   The Rallytics facts were checked again on 2026-12-24 (see item 8), and
   the SwingVision facts on 2026-12-29. The facts of Tennis Studio still have
   the date 2026-10-18.
6. How to make a padel match video with a scoreboard. Done on 2026-10-18:
   `/guides/padel-match-video-scoreboard/`.
7. Phone or computer: where to edit a tennis match video. Done on
   2026-12-20: `/guides/edit-tennis-match-video-phone-or-computer/`.
   The decisions are in `docs/site/b-10-tasks.md`, rows 96 to 105, and in
   `docs/marketing/strategy.md`, section "Edit on the computer, not on the
   phone". The page names no other app. The screens drawing compares the
   ball by area, with the 24-inch monitor as the reference.

8. BananaShot or Rallytics: a separate comparison article (site decision
   111, B-81). Started on 2026-12-24. The author chose version 1 "Side by
   side" of `design/rallytics-article/` (decision 112). Page:
   `/guides/bananashot-vs-rallytics/`, with `Article` and `FAQPage`
   JSON-LD. Links to it: the guides index, the "More guides" list of each
   guide, and a sentence in "SwingVision alternatives for Windows", "How to
   cut the dead time", and "How to make a highlights video". The words
   "Rallytics alternative" are in one question.
   The author looked at the Rallytics app again in December 2026 and saw
   that it now keeps the score ("some kind of scoring"). Thus the page says
   that Rallytics keeps the score, with no source note. The scoreboard
   (corners, sizes) and the match statistics still say "according to its
   Store page", because the author did not check them. The October test
   gives only impressions of an older version; nothing about freezes in
   December. The page describes only the released
   app (2.0.0). It gives no accuracy or speed comparison, because we did
   not measure Rallytics.
   Facts of Rallytics. S7 read each page on 2026-12-24 and did not install
   the app:
   - Home page `https://rallytics.app/`: a desktop app for macOS and
     Windows. It finds the rallies, cuts the time between them, and has an
     editor to fix what it missed. 60 free minutes of analysis, no card.
     Micro Pack $5.99 for 3 hours (use in 2 months). Mega Pack $12.99 for
     8 hours (use in 4 months). Annual Pass $79.99 for 6 hours each month
     for 12 months (the hours of a month expire at its end). All one-time,
     no automatic renewal. The app makes a low-resolution copy on the
     computer and sends only that copy for analysis. The cut and the
     export use the original file on the computer. The export is a quick
     join, or a video with an intro card, an outro, and transitions. You
     drag the clips into the order that you want. Any length, any
     resolution, no set camera position.
   - Microsoft Store `https://apps.microsoft.com/detail/9nk54rvvwz23`
     (read on 2026-12-24 from the page data, because the visible text
     needs JavaScript). This is the newest source, and it wins over the
     site pages. Last update 2026-12-22. Release notes of that update:
     "Score & Stats" for a match across all its videos; match intro and
     statistics cards in three styles (Broadcast, Lower third, Poster),
     the same as the on-screen scoreboard; your own intro and outro cards
     (a color, a video frame, or an image, with text boxes); each rally as
     its own video file, with a list of the clips; an export queue; MKV
     and WebM. Description and feature list: keep the score point by
     point in the Rally Editor (keys 1 and 2), and games, sets, and
     tiebreaks follow; a scoreboard over each rally of a highlights movie,
     in any corner, in three sizes; match statistics from the score:
     points won on serve and return, break points, set and match points;
     a Rally Library of all projects with tags and filters; more than one
     video in a project; 60 free minutes, valid for 30 days after the
     sign-up; an account and the internet for the analysis; Windows 10 or
     later (64-bit), 8 GB RAM recommended. Languages of the listing:
     English (United States) only. Size about 160 MB. In the Store since
     2026-06-11. No rating. Screenshot captions show a review workspace,
     projects, more videos per project, the analysis, and a library of
     exported reels. The site has no public changelog (S7 tried
     /changelog/ and similar addresses: 404).
   - Conflict about the score (2026-12-24). The FAQ on rallytics.app says
     that scoring is in planning. The Microsoft Store text describes the
     finished function in detail (keys 1 and 2, games, sets, tiebreaks, a
     scoreboard in any corner and in 3 sizes), and its release notes of
     2026-12-22 list "Score & Stats". The Store text is more specific and
     newer, so the FAQ is probably old. We did not see the function in the
     app. The manager saw that the Store screenshots are old (one shows
     v1.0.4, June 2026) and show no score. Rule for the page: Rallytics
     has a score, a scoreboard, and statistics "according to its Microsoft
     Store page". Never write "no score" or "in planning" as our statement.
     The Store page is for Windows: say nothing about the score on the Mac.
     The number of scoreboard styles is not given for the scoreboard
     itself: the release notes give 3 styles (Broadcast, Lower third,
     Poster) for the intro and statistics cards, "shared with the
     on-screen scoreboard". The page compares only 19 styles (ours)
     against "any corner and 3 sizes" (their Store page).
   - FAQ `https://rallytics.app/faq/`: no phone app and no web version.
     Score: "not today", it is "in planning" (out of date: the Store lists
     the score since 2026-12-22). No shot statistics, no ball
     speed, no line calls. Tennis only (no pickleball, no padel). An
     account with an email address; the sign-in is a code by email. A
     failed analysis does not use hours. An hour of video takes "usually a
     few minutes". The export is an MP4 file. No limit on the video length.
   - Download `https://rallytics.app/download/`: Mac: macOS 12 or later,
     Apple Silicon, version 2.2.0, 125 MB. Windows: Windows 10 or later,
     x64, from the Microsoft Store.
   - Privacy `https://rallytics.app/privacy/` (effective 2026-11-26): the
     server deletes the low-resolution copy within 24 hours. An outside AI
     model service analyzes the copy (the page names it). The app collects
     the feature use, linked to the account. Operated from Canada.
   - Guide `how-tennis-rally-detection-works` (2026-08-27): it reads the
     scene and does not follow the ball. Thus the camera angle matters
     less, and it gives no numbers such as the first-serve percentage.
   - Guide `fix-missed-tennis-rallies` (2026-09-13): the Rally Editor lists
     the rallies and the gaps, sorts the gaps by length, and can add,
     split, join, and move a rally, with undo. The numbers of the found
     rallies do not change (an added rally between 11 and 12 is "11a").
   - Guide `swingvision-alternative` (updated 2026-12-01): scoring and match
     statistics: "Rallytics does none of it" (out of date, see the Store).
   - Guide `tennis-video-editor-for-windows` (updated 2026-12-01): the
     analysis needs the internet; the review, the cut, and the export do
     not. It can copy the video to the project folder or use the original
     where it is. This page still says "the two included hours", and the
     guide `cut-dead-time-tennis-video` says "a couple of hours". The other
     pages say 60 free minutes. Use 60 minutes.
   - Guide `make-tennis-highlight-clips`: you can mark favorites. Two export
     modes: a quick join, or "Creative mode" with an intro, an outro, and
     transitions. For music or titles, it says to use another editor.
   - Not listed on its pages or in the Store: color correction, crop,
     rotation, a YouTube thumbnail tool, an export of the full match with
     the time between points, doubles or padel rules (only "games, sets
     and tiebreaks"). The page says "not listed on its pages" for these,
     never "no".
   The author's test (October 2026, the version of that time): the app
   froze often and the interface was hard to use. The functions of the
   test ("only the cut, no score") are out of date. Use the test only for
   these impressions, with the date, and say that the app changed since.
   The real differences, all checked on 2026-12-24 (BananaShot: 2.0.0):
   free against hours to buy; the analysis on the computer against an
   upload of a low-resolution copy; no account against an account and the
   internet; tennis, padel, beach tennis, and table tennis against tennis
   only; 19 scoreboard styles against a scoreboard in any corner and 3
   sizes (their Store page); 11 app languages against
   English in the Store listing. Rallytics has and BananaShot 2.0.0 does
   not: an intro card, your own intro and outro cards, transitions, your
   own clip order, each rally as its own file, a library with tags across
   projects. Both: favorites, more than one video for a match, and (for
   Rallytics according to its Store page) a score, a scoreboard, and match
   statistics.
   Facts of BananaShot 2.0.0 for the page: 11 app languages; more than
   one video file in a project ("Add videos"); no export of each point as
   its own file; no transitions between points,
   no intro or outro card, and the points stay in the match order (the
   export has a statistics card and set and game summaries, but no intro).
   The fade in the export code is a color fade, not a transition.

All guides have a "More guides" list at the end. Each guide has the same
head, header, and footer as the first guide. When you change one of them,
change all guides (`site/README.md`).

### The tutorial video

- When the tutorial video is ready (`tutorial-video.md`), embed it on the
  home page and on the guide pages that it fits.
- Add a `VideoObject` JSON-LD block for it.
- Give the YouTube video chapters. Google often shows YouTube videos in
  answers to "how to" questions.

Done on 2026-10-18 (https://youtu.be/ZyeuGv_1Ofo). Decisions:

- The home page shows the tutorial under "How it works". It shows a still
  image first (`assets/frames/video-tutorial.webp`). A click loads the
  player from youtube-nocookie.com in place (`assets/video-embed.js`).
  Until the click, the page loads nothing from YouTube. The privacy notice
  says this ("This site").
- The home page has a `VideoObject` block for the tutorial.
- The guides only link to the video. They do not embed the player. The
  links are in "Cut the dead time", "Add a scoreboard", and "Record a
  match with a phone".
- The YouTube description has 10 chapters.
- [ ] After the deploy, test the home page in the Google Rich Results Test.
      Google can ignore a player that loads only after a click. Then the
      `VideoObject` item does not show as a video result, but the block
      does no harm.

## 7. Phase C: mentions on other sites (all the time)

AI engines learn about a product from other sites. This phase uses the
channels of `strategy.md`. It adds these rules for search:

- When you answer a question on Reddit or Talk Tennis, name the app and the
  problem in the same sentence, for example "BananaShot, a free Windows app
  that cuts the dead time and adds a scoreboard". AI engines connect the
  name with the problem.
- Add the app to AlternativeTo as an alternative to SwingVision, Tennis
  Studio, and general editors. Use the same description everywhere. The
  texts are in `alternativeto.md`. Submitted on 2026-10-18, as an
  alternative to SwingVision,
  Rallytics, and Tennis Studio.
- Add the app to winget, the Microsoft Store, and 2 or 3 software catalogs.
- Each exported video and each YouTube description links to the site.
- Ask tennis bloggers who write "best tennis apps" lists to look at the app.
  These lists are a main source of AI answers to "which app".
- A "Show HN" or a Product Hunt launch gives links from strong sites.

## 8. Later

- Pages for coaches and for parents of junior players, when real users of
  these groups give quotes.
- Done on 2026-12-25: the site in all app languages with `hreflang` (site
  decisions 114 to 116).
- A macOS page only when the macOS version exists.
- `llms.txt`: a short text file for AI tools. No large AI engine confirms
  that it uses the file. Add it only when the other work is done. It takes
  15 minutes.

## 9. What to measure

Look at these numbers once a month. Search results change slowly.

| Number | Source |
|---|---|
| Search phrases, views, clicks, and position | Google Search Console, Bing Webmaster Tools |
| Pages in the index | Google Search Console, Bing Webmaster Tools |
| Visits from search engines and from AI tools (`chatgpt.com`, `perplexity.ai`, `copilot.microsoft.com`, `gemini.google.com`) | Cockpit, referrer host |
| Visits of AI crawlers | Cockpit, bot counter |
| Answers of AI tools | Each month, ask ChatGPT, Perplexity, and Google: "app to edit a tennis match video with a scoreboard", "free SwingVision alternative for Windows". Write down if the answer names the app |
| "How did you find the app?" | The answers of new users (`strategy.md`, Phase 1) |

## 10. What not to do

- Do not buy links or reviews.
- Do not make many thin pages with small changes of the same phrase.
- Do not use AI to write the guide pages without your own facts and
  frames. Such pages do not rank and do not get links.
- Do not change the URLs of existing pages. The app opens `/privacy/`.
- Do not hide text for search engines. All text must show to the visitor.
