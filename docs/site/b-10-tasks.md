# B-10 Tasks: Landing Site

This file tracks the work of B-10 (the landing site of the app). The backlog
item is in `docs/backlog.md`.

## Goal

A public site tells what BananaShot does and lets users download it. The site
has the privacy notice page that the app opens (B-8 and B-9). The privacy
page must be live before the first release.

## Facts

- Each release has the privacy URL built in (`ANALYTICS_PRIVACY_URL`). A build
  works for 6 months. Thus, the privacy URL of the first release must stay
  valid for at least 6 months after the last build that uses it. Do not
  change the path of the privacy page after the first release.
- Since 2026-10-06, `ANALYTICS_PRIVACY_URL` is
  `https://banana-shot-editor.app/privacy/` (decision 5). Before, it was the
  repository URL, a temporary value. Builds made before 2026-10-06 have the
  old URL. Do not use them for the release or for B-26.
- The full privacy text is in `site/public/privacy/index.html` (decision 4).
- `site/README.md` tells how to preview and deploy the site.

## Decisions

Decided on 2026-10-03:

| # | Decision |
|---|---|
| 1 | The domain is `banana-shot-editor.app`. The author has it on Cloudflare. |
| 2 | The first version is the full site: home, download, FAQ, changelog, and privacy. |
| 3 | Plain HTML and CSS in `site/`. No build step and no site generator. Each page has its own copy of the header and the footer. |
| 4 | `site/privacy/index.html` is the only full text of the privacy notice. `docs/analytics/privacy-notice.md` and `docs/feedback/privacy-notice.md` keep only the maintainer notes and point to it. The app has the short text (`PrivacyPage.kt`, `AnalyticsConsentDialog`). |
| 5 | The privacy URL is `https://banana-shot-editor.app/privacy/`. Do not change this path after the first release (see "Facts"). |
| 6 | Contact address: Cloudflare Email Routing forwards an address on the domain to the Gmail of the author. `CONTACT_EMAIL` in the app changes to this address (B-8 decision 7). The author replies from Gmail. |
| 7 | No help pages on the site. The app has the help (F1). The site has an FAQ page. |
| 8 | The site uses Cloudflare Web Analytics. It sets no cookies, so the site has no cookie banner. The privacy page has a section about it. |
| 9 | Hosting: Cloudflare Workers static assets, deployed with `wrangler deploy` from `site/`. The author already uses wrangler for the two Workers. |
| 10 | The download button links to the stable URL `https://github.com/zipper2110/banana-shot/releases/latest/download/BananaShot-win-Setup.exe` (the same name in each release, B-30). |

Decided on 2026-10-06:

| # | Decision |
|---|---|
| 11 | The home page shows each feature in its own row, with an animation that shows the idea of the feature. The animation does not have to look exactly like the app. The animations are in `site/public/assets/features.js`. Each one runs only while it is on the screen, and shows only its end state when "reduce motion" is on. Feature 1 ("No dead time") is done first, for review. |
| 12 | Feature 1 has two options for review. Option A: an abstract timeline, scissors cut the dead time. Option B: a copy of the Points tab, a camera zooms on the parts (C, the timeline, V, the list, then the timeline without the dead time). The author keeps option A and compares. |
| 13 | Option B, changed by the author: no hotkeys and little text; the focus is the action and the result. The order: the full app; a 130% zoom on the bottom right corner; flags at the start and the end of the point, and the new mark on the timeline; back to the full app; the new point pops up in the list with a strong highlight; the timeline moves the marks together. The action labels ("Start of the point", "End of the point") show at the bottom of the box with the flags. |
| 14 | Feature 2 ("Scoreboard in the video") also has two options for review. Option A: a drawn court; after each rally, the scoreboard shows the new score, then the scoreboard changes its colors and its position. Option B: a copy of the Scoring tab; the full app, a 130% zoom on the top right corner, two clicks on the winner ("Point to J. Park", "Game to J. Park"), the score changes in the score panel and in the video, the points go into the list, then back to the full app and the scoreboard changes its style and position ("Your style"). The players and the titles are made up. |
| 15 | The text of feature 2 does not list the scoring formats. It says "the usual match formats". The scoreboard card is no longer in the feature cards, because feature 2 has its own rows. |
| 16 | The action labels of the B options are lime with dark text and a glow, so that the eye catches them. When the scoreboard style changes, the shape changes too, not only the color: first a white scoreboard with a blue title band, then a navy scoreboard with an orange bar and no title. This applies to options A and B of feature 2. |
| 17 | All feature animations use approach B: parts of the app, the action labels, and the focus on the action and the result. The old option A of features 1 and 2 (the abstract drawings) is removed. The action labels have a white background. Each of the 6 features gets two options for review. Option A: a copy of the full app screen, with a camera that zooms on the parts (as the first versions of features 1 and 2). Option B: minimal and clean: only the video and the one control that matters, large and with space, without the app frame. The feature cards under the rows are removed, because each feature now has its own rows. The animations are now in `site/public/assets/demos/` (`core.js` has the shared parts, and each feature has one file) and in `site/public/assets/demos.css`. `features.js` is removed. |
| 18 | Option A (the full app copy) is the animation of each feature. Option B (the minimal copies) is removed. The animations stay HTML for now; render them to video only if a slow phone lags. When an animation goes off the screen, it stops and its CSS animations pause. When it comes back on the screen, it starts again from the start. |
| 19 | The image at the top of the home page is a still copy of the Points tab, in the style of the feature animations (`demos/hero.js`). The video frame is from the author (see decision 22). The video has the scoreboard, and the timeline shows the marked points. No labels on the image: they overload it. The image does not move. The old SVG drawing is removed. |
| 20 | The title of the home page is "Your match has a story to share". It states the motivation behind the app: a match video that is organized, easy to watch, enjoyable, and easy to share. It talks to the player about their own match. The first choice, "Every match deserves a good video", was about the result, not the motivation. Slogans state a fact; they do not tell the reader to do something. The old title ("Your full match. Only the points. With the score.") sounded artificial. The `<title>` of the page stays descriptive for search engines. |
| 21 | The text of the site is casual, conversational, and simple. The description under the title is "BananaShot turns a raw tennis recording into a video that's easy to watch and share. Mark the points, keep score, and export it with a scoreboard." The scoring part tells the meaning ("keep score"), not the action (the click). It does not say "short video", because the video with only the points is often 20 to 40 minutes long. |
| 22 | Each animation has its own video frame from the author, in `site/public/assets/frames/`: `hero`, `points`, `scoring`, `stats`, `comments`, and `picture`. The frames are WebP, 1280 px wide, quality 78 (made with ffmpeg; 110 to 185 KB each). The frames of the feature animations load only when they come near the screen (`loading="lazy"`). `demo-frame.jpg` (a frame with real people) is removed. This closes Q5. |
| 23 | The site gets a new look. The mockups are in `design/site-restyle/` (3 options: A Studio, B Console, C Sport). Option A (Studio) is the main direction. Changes to A: the page is not near-black, because a background effect shows through matte glass parts (three effects for review: glass, court, and aurora); the hero has the text and the download buttons on the left and a smaller screenshot on the right; the "Local" and "No AI" sections each have a soft band of their own color, and each item is its own tile (the idea of option C, but softer). The accent of the site is the app accent `#C8EC46` (`Palette.DEFAULT_ACCENT`), not the old lime `#A1FE00`. The page does not use the near-black `#0E0E0E` as its background, and the eyebrow labels are not faint green. The demos keep the app colors. The text of the page does not change. |
| 24 | The home page shows two example videos that the author made with the app, after the note of the author and before the download section (moved there by the author; first it was after "How it works"): a doubles full match (`cOuYehEsERM`, on the BananaShot channel since 2026-10-15; before that `MIBRymxQM0A` on the channel of the author) and singles highlights (`tYNYScW4IC0`, Stas vs Dima, on the BananaShot channel since 2026-11-04; before that `fh4CVislaJY`, Dima vs Vika, and `uQiJRa9Juh4` on the channel of the author). Each video is a link with a still image. The link opens the video on YouTube in a new tab. The page has no YouTube player: the embedded player showed error 153 (no referrer) in the local test, and a plain link loads nothing from YouTube on the site. The sections of the home page have class names (`section-how`, `section-examples`, `section-features`, `section-local`, `section-noai`, `section-author`, `section-cta`), so that the styles do not depend on the order of the sections. |
| 25 | The author accepts option A (Studio) with the aurora background as the new look of the site (2026-10-06). It goes into `site/public/assets/site.css` and applies to all pages. The glass and court backgrounds, the background switch, and options B and C stay only in `design/site-restyle/`. The site logo (`logo.svg`), the demos, and `theme-color` (`#151a21`) use the app accent. The demos keep the other app colors (`.ui-demo` in `demos.css`). Checked with `wrangler dev`: all pages load, and no page scrolls sideways at 375 px. |

Decided on 2026-10-06 (contact address):

| # | Decision |
|---|---|
| 26 | The first release uses the personal Gmail of the author (`leetvin@gmail.com`) as the contact address, in the app and on the site. The address on the domain (decision 6, Cloudflare Email Routing) needs more setup. It is B-40, the first post-release item. This changes decision 6 for the first release. |
| 27 | The download page gives an upper limit for the disk space, not an exact number: "Under 1 GB for the app, and more for your videos". The exact size changes between releases, and the user needs only an approximate number. The measurement is in Q4. |
| 28 | The download page keeps "Windows 10 or Windows 11, 64-bit". The app is not tested on Windows 10, but its parts support it. If users report problems that occur only on Windows 10, add tests or other measures then. This closes Q4. |
| 29 | The effective date of the privacy notice is 6 October 2026, the planned day of the site deploy, not the release date. The site goes live before the release, so a placeholder date must not be on the live page. The section "This site" applies from the deploy. No released app sends analytics before the first release, so the earlier date causes no problem. |
| 30 | The site texts tell that the app is signed (B-22). The "Run anyway" steps stay, because an OV signature does not give SmartScreen reputation at once. The Smart App Control notes now say that the signed app works with it. The changelog shows "Release date: coming soon" for 1.0.0 until the release; write the date (YYYY-MM-DD) on the day of the release. T2, T3, and T6 are done (2026-10-06). |
| 26 | Each page has a "Home" link as the first item of the header menu and of the footer menu, so that the way back to the home page is clear. The current page has a light pill in the header menu. On a phone, the five header items fit in one line down to 360 px. |
| 31 | The site has a Contact page (`/contact/`, 2026-10-06). It is the last item of the header menu and comes after Privacy in the footer menu. It has the same information as More &rarr; Contact in the app (`ContactPage.kt`): feedback from the app first, then the email address, then what to put in a problem report by email and where the log files are. The FAQ answer "How do I report a problem" links to it. The privacy page keeps its own contact section. On a phone, the six header items fit in one line down to 360 px (smaller items below 420 px). This changes the "five header items" of the second decision 26. |
| 32 | The site has a Pricing page (`/pricing/`, 2026-10-06). It says that the app is free: all features, no account, no ads, and no watermark. A Pro version might come in the future, with more features. There is no Pro version now and no date for one. The author respects the users, so the app stays as free as possible. The page makes no stronger promise. The FAQ answer "Is BananaShot free?" links to it. The header menu is Home, Download, Pricing, FAQ, Changelog, Contact. Privacy is only in the footer menu, because seven items do not fit in one line at 360 px. The footer menu has all pages. This changes the menu of decision 31. |
| 33 | The note under the download button of the home page says "Windows 10 and 11", without "64-bit": the author finds it too technical for this place. The system needs on the download page and the FAQ keep "64-bit". |
| 34 | The download page has no note under the download buttons. The note named the setup file and told that it comes from the GitHub release (removed by the author, 2026-10-06). Decision 44 changes this. |

Decided on 2026-10-07 (home page texts and the export animation):

| # | Decision |
|---|---|
| 35 | The texts of the home page tell what the app can do, not what the user must do: "The app can count sets, games, and points by tennis rules", "You can change the style, colors, and position of the scoreboard". Use fewer articles ("sets, games, and points", not "the sets, the games, and the points"). Step 04 says "Export the full match, only the points, or just the favorites. The video gets a scoreboard, your comments, and match stats." |
| 36 | A note under the four steps tells about color, rotation, and crop: "Is the video too dark, or is the camera not level? You can also correct the colors, rotate the video, and crop it." It is not a fifth step. It is centered and muted (`.steps-note`). |
| 37 | The feature rows have no numbers (01 to 06). As a style element, they did not work well. The steps of "How it works" keep their numbers. |
| 38 | The video with only the points is often 20 to 30 minutes long (the experience of the author). The text says "A two-hour match often becomes a 30-minute video". The demos show 28:15 for "Only points" of the 1:52:40 match. This changes "20 to 40 minutes" of decision 21. |
| 39 | The comments feature says "Add more context to the match: leave a note on any moment, and it appears on the video." |
| 40 | The export feature is "Fast and flexible export": "Export the video the way you want it. Go simple or advanced with your quality settings. The app adjusts to your hardware for the fastest export." ("for optimal performance" was vague.) The text and the animation complement each other: the text does not repeat what the animation shows (the content choice, the queue). |
| 41 | The export animation shows the setup, not the encoders (too technical). Step by step: the content (full video, then only points, then only favorites); the scoreboard and the statistics card are checked; the quality goes from "Original quality" to "Fast export" (the Simple tiles of the app); then the full tab: one export runs, and two more wait in the queue in blue. The Simple / Advanced switch is visible in the quality step, but the animation does not use it. |
| 42 | The main button of the download page says "Start the download". The buttons on the other pages say "Download for Windows" and open the download page, so the same name for a button that starts the download was confusing. |
| 43 | On the download page, the system needs are in a closed block under the buttons (`details.disclosure`, `#system-needs`), so that the install steps fit on the first screen of a laptop (1366 × 768). The closed block shows "System needs · Windows 10 or 11, 64-bit". It looks like a control: a box with a hover state, and "Show" / "Hide" with a chevron. Thin lines and a "+" did not look expandable. |
| 44 | The download page has a note under the download buttons again (2026-10-17): "Version 1.2.0, released on 2026-10-17. The setup file is about 175 MB. What's new". It uses `.btn-note`, as on the home page. Search engines and AI answers like exact facts (`docs/marketing/seo.md`, Phase A). The note of decision 34 named the setup file and told that it comes from GitHub. The new note does not. At each release, change the version, the date, and the size (`docs/release-checklist.md`). This changes decision 34. |
| 45 | The site tells that any video works: from any phone, action camera, or video camera, at any angle, in any light, and with any zoom, because the user marks the points (2026-10-18). Many AI apps need a set camera position or zoom; the author saw SwingVision ask for a set zoom on the court. The FAQ has two answers: "Can I use a video from any phone or camera?" (`#any-camera`, the source) and "Does the camera need a special position, light, or zoom?" (`#camera-position`, the conditions). The home page tells it in step 1 ("Any angle and any light work.") and in the first "No AI" tile ("so the camera can be anywhere"). The JSON-LD of the app has it in `featureList`. The site does not tell that a project uses only one video file. The author decided to leave this out for now (2026-10-18). The feature is B-49 in `docs/backlog.md`. |
| 46 | The FAQ has no question about the 6-month version period, and the pricing page has no "Questions" section (removed by the author, 2026-10-18). The download page has no paragraph about it in "Updates" (removed too). The site does not tell about the 6-month period; the app shows its warning 30 days before the end date. The short answer for chats stays in `docs/marketing/answers.md`. |
| 47 | The page `/sports/` compares the sports that the app can score: tennis, padel, and beach tennis (2026-10-26). It is not a guide, so it is not on `/guides/`. The footer of each page has the link "Sports" after "Guides". The header does not change (decision 32). The page tells that beach tennis is new in 1.3.0, so deploy it with the 1.3.0 release, not before. The page names no other sports, because the marketing strategy does not promote to sports that the app cannot score by their rules. |
| 48 | The site has no features page for now (2026-11-18). A page `/features/` was made and then removed before a deploy, because the author did not like it. The commits `ab315a34` and `8bf878ec` have it: the page, the header link, the image galleries (`assets/features/`), and the export preview animation (`demos/preview.js`). One change stays: the statistics animation of the home page shows "Points won on return" in place of "Aces", because aces are a paid feature (`docs/paid-features.md`). |
| 49 | B-81, first iteration (2026-12-17; the site stream used its own judgment, the author improves it after). Decision 48 no longer applies: the site has a features page `/features/` again, in the header and the footer of each page. On phones (480 px or less), the header hides Changelog, so that seven items fit in one line; the footer keeps it. The page has the headline "Automatic when you want it, by hand when you need it" and five groups: find and mark the points, score and scoreboard, look and style, share and export, private and local. Each feature has an anchor id, an animation (or a still image: `assets/features/`), a short text, and "Good for" with three uses. The automatic detection has a new animation of the review (`demos/detect.js`), a "Preview" badge, and four tiles: what it saves, how you check it, when it can fail, and that you can skip it. Instant replay has a still copy of the replay editor (`demos/replay.js`). The home page: step 2 of "How it works" has one short line that the app can find the points, with a small link to `/features/#detection`; a grid of 12 feature tiles after the feature rows links to the features page; the section "No AI involved" is now "Your choice" with the headline "Do it your way: by hand, or with a head start" (docs/marketing/strategy.md, section 3). The site names no paid feature (docs/paid-features.md). Deploy only with the release of the detection, and only with the author's word. |
| 50 | Step 2 of "How it works" is a fork of two equal options (the author, after iteration 1 of B-81, 2026-12-17). Two small cards, "By hand" and "Automatic" with the "Preview" badge, with "or" between them. Each card has one line and its own small link to the features page (`#marking`, `#detection`). The step tag is "Two ways, your choice". The cards are one above the other, also on wide screens, because a step column is narrow. This replaces the one line about the detection under the manual step (decision 49). |
| 51 | Each website change gets 3 or 4 options (the author, 2026-12-17). The site stream shows the options as labeled screenshots or text variants, and the author chooses. Option 1 is the current version when one exists. This applies also to the changes of B-81 iteration 1 (decisions 49 and 50): the author chooses again for each of them. |
| 52 | Home, section "Your choice" (board 3): option 2, the two ways side by side, "By hand" and "Automatic", each with three checks, then one "Either way" line (the author, 2026-12-18). The headline "Do it your way" is too vague: it does not say what the user does. The new headline must name the task (finding or marking the points). The author chooses the words from 3 or 4 options. |
| 53 | Features page (board 4; the author, 2026-12-18). Headline: the page is about all the features, not about "by hand or automatic". The headline tells about the power the app gives: to create the video you want, and to save time and effort. The current headline "Automatic when you want it, by hand when you need it" goes from this page. The author chooses the words from 3 or 4 options. Layout: option B3, a card grid by group, with the group names. No sticky index: it takes a full column and looks boring; if a full index is necessary later, it goes on a separate documentation page. The cards do not all look the same: an important feature gets a larger card (the automatic detection is the large one). |
| 54 | Features page, the automatic detection section (board 5; the author, 2026-12-18): option 3, questions and answers under a large animation. A feature card presents and describes the feature; it is not a comparison. A direct comparison of "by hand" and "automatic" (board 5, option 4) can be a separate article on the site later. |
| 55 | Badge word and header links (boards 6 and 7; the author, 2026-12-18). The badge word stays "Preview". The header has no Home link (the logo goes to the home page): six links, and phones hide none of them. The FAQ and guide texts (board 8) wait for the author's review. |
| 56 | "How it works", step 2 (board 1; the author, 2026-12-18): option 5c, two equal chips "By hand" and "Automatic" with "or", one shared line and one link. This replaces the stacked cards of decision 50. All text of the four steps is centered horizontally (number, title, subtitle, text). The chip style must be lighter and more precise than the current fill, but keep a thin outline; the author chooses the style from 4 options. |
| 57 | Home, the feature tiles (board 2; the author, 2026-12-18): option 5a, one flat 4 x 3 grid in the light look of option 2, with no groups and no group names. Each tile has an icon, the title, and one line, and is a link to its part of the features page (`/features/#<anchor>`). Hover: a light fill, and the title turns lime. |
| 58 | Step 2 chip style (board 1; the author, 2026-12-18): 5c-5, liquid glass. Each chip has a clear fill with a backdrop blur, a light top edge, a very faint edge, and a soft shadow. A soft blurred light sits behind the chips (lime behind "By hand", blue behind "Automatic"). Without blur support, the chips fall back to a plain dark fill. |
| 59 | Features page headline (the author, 2026-12-18): "The video you imagined, with less effort". It replaces "Automatic when you want it, by hand when you need it" (decision 53). The author first chose "Your video, the way you wanted. Fast and easy." and then dropped it: the app is not about "fast and easy", and the site must not stress that. |
| 60 | Home, the headline of the section "Your choice" (board 3; the author, 2026-12-18): "Mark the points yourself, or let the app find them". The small label above it changes from "Your choice" to "Marking the points". This completes decision 52. |
| 61 | FAQ "Does the camera need a special position, light, or zoom?" (the author, 2026-12-18): the answer has two items, one for each way. Marking by hand: any video works, as long as you can mark the points in it. Automatic detection: it supports many conditions, but on some of them the result can be weaker. The author chooses the words from options. The site must also use fixed names for the two ways on all pages; the author decides the names later. |
| 62 | FAQ camera answer, the words (the author, 2026-12-18). The answer is two items and replaces both old paragraphs: "**By hand:** any video works, as long as you can see the points in it and mark them." and "**Automatic detection (preview):** it works in many conditions. With a weird angle or bad light, the result can be weaker." The link "See how the detection works" stays. The labels can change when the fixed names for the two ways are decided (decision 61). |
| 63 | Features page top (board 9; the author, 2026-12-18): option 2, a short hero. A smaller h1 and one short line, no group pills. Each group head is one small label (a lime dot, the name, a thin line), with no h2 and no paragraph. The detection card puts the text at the left and the animation at the right, with the questions under them. The first feature picture shows in the first screen. |
| 64 | Guide "How to cut the dead time from a tennis match video", section 2, first paragraph (board 8, Q3; the author, 2026-12-18): "BananaShot can also find the points for you, as some other apps can. A quick check of the result is still a good idea, because the detection is never perfect. The app supports you with a quick review flow." Say "review flow", not "review screen". No "preview" mark here: the site says it in general already, and the preview status can end soon. |
| 65 | Guide "How to cut the dead time from a tennis match video", "Good" of marking by hand (board 8, Q4; the author, 2026-12-18): "By hand, any camera and any angle work, because you decide where each point is." |
| 66 | Same guide, "Hard" (board 8, Q5; the author, 2026-12-18): "By hand, you go through the match once, and you can go faster between the points. Or the automatic detection finds the points for you, and you just review them." No camera tip here ("works best with a still camera behind the baseline"): it is not relevant in this place. |
| 67 | Same guide, table "At a glance", row "What you do", column "Tennis video editor, like BananaShot" (board 8, Q6; the author, 2026-12-18): "Mark the start and the end of each point, or let the app detect them for you". |
| 68 | Guide "SwingVision alternatives for Windows", BananaShot entry, the sentence on the marking (board 8, Q7; the author, 2026-12-18): "You can mark each point yourself, or let the app find the points first and check them. For each point, you pick the winner." No "preview" mark. Say "you pick the winner", not "you click the player who won it". |
| 69 | Same guide, BananaShot entry, the paragraph on which videos work (board 8, Q8; the author, 2026-12-18): "By hand, any video works: any phone, action camera, or video camera, in any resolution, as long as you can see the points in it. The automatic detection works in many conditions, but with a weird angle or bad light, the result can be weaker." |
| 70 | Same guide, BananaShot entry, "Not for you if:" (board 8, Q9; the author, 2026-12-18): "you want a finished video with no check at all. The app can find the points, but you better review them." |
| 71 | Same guide, comparison table, row "Finds the points", column BananaShot (board 8, Q10; the author, 2026-12-18): "Yes, automatically or by hand". |
| 72 | Guide "How to add a scoreboard to a tennis video", method 3 (board 8, Q11; the author, 2026-12-18): the same words as decision 64: "BananaShot can also find the points for you, as some other apps can. A quick check of the result is still a good idea, because the detection is never perfect. The app supports you with a quick review flow." With this, all passages of board 8 are decided. |
| 73 | Fixed names for the two ways, on all pages (the author, 2026-12-18; completes decision 61). Short label: "By hand" / "Automatic". Full name (headings, tiles): "Marking by hand" / "Automatic detection". In sentences: "mark the points by hand" / "the auto-detection". So the home tile "Quick point marking" becomes "Marking by hand", and the features card "Automatic point detection" becomes "Automatic detection". The home headline "Mark the points yourself, or let the app find them" (decision 60) stays. |
| 74 | Guide "How to add a scoreboard to a tennis video", method 3, "Hard" (the author, 2026-12-18): "Hard: you need some time after the match. With BananaShot, you mark the points by hand or review the ones that the auto-detection found, and you pick the winner of each point." |
| 75 | Guide "How to add a scoreboard to a tennis video", comparison table, column "Phone app while you record", row "Work after the match" (the author, 2026-12-18): "Check the found points, unless you kept score live, for example on a watch". Was "None"; the author: without live scoring you must review the detection, or the result is messy. The row "Work during the match" of this column gets a matching change next. |
| 76 | Same table, column "Phone app while you record", row "Work during the match" (the author, 2026-12-18): "Record; keep score after each point, or let the app count". Was "Keep score after each point"; live scoring is optional (decision 75). |
| 77 | Same table, column "Tennis video editor, like BananaShot", row "Work after the match" (the author, 2026-12-18): "Mark the points by hand or review the found ones, and pick each winner". Was "Click the winner of each point"; now it matches method 3 "Hard" (decision 74). Contradiction 2 is complete. |
| 78 | Guide "SwingVision alternatives for Windows", BananaShot entry, the camera paragraph (the author, 2026-12-18; replaces the text of decision 69 on this page): "By hand, you can use any video, even one that other apps can't process: any phone, action camera, or video camera, in any resolution. The auto-detection only finds the points and does not track each shot. So it accepts many camera angles, and it does not need the set camera position that shot-tracking apps such as SwingVision ask for. With a very odd angle or bad light, the result can still be weaker." Condition: before the site names SwingVision's set camera position, S7 checks it in SwingVision's own setup guide and keeps the source; without a source, use "shot-tracking apps" with no name. The line "Better at:" then starts: "any video by hand, and many camera angles with the auto-detection, ..." (contradiction 3). Open: the author's point "record first, edit later" (you keep the original video in full quality; some recording apps limit the quality or keep the video). |
| 79 | Guide "SwingVision alternatives for Windows": a new short section "Record first, edit later" (the author, 2026-12-18): "Some apps record the match themselves. They can limit the quality, for example to 1080p at 30 fps, and some don't give you the original video. If you can't get a good result from the app, the match video is lost. When you record with your camera, you keep the original in its best quality. You can edit it again, or try another app." Condition: S7 checks each named app or limit (such as 1080p at 30 fps) against a source and keeps it; without a source, say "some apps" and drop the example. Contradiction 3 is complete. |
| 80 | FAQ "What does BananaShot do?", the two middle sentences (the author, 2026-12-18): "You mark the start and the end of each point by hand, or let the auto-detection find the points and you review them. For each point, you pick the winner." Update the FAQ JSON-LD too. The other "click the player who won it" places stay: the guide steps, the demo labels and the "Marking by hand" card describe the by-hand way, and the score texts are true in both ways. Contradiction 4 is complete. |
| 81 | Guide "How to cut the dead time from a tennis video", section 2 (the author, 2026-12-18): "BananaShot works like this. It can also find the points for you, as some other apps can." (was "... BananaShot can also find ..."). Contradiction 5 is complete. |
| 82 | Same guide, section 2, "Good:" first sentence (the author, 2026-12-18): "By hand, one key marks the start, and one click on the winner ends the point." The "At a glance" cell "What you do" stays. Contradiction 6 is complete. |
| 83 | Same guide, "At a glance" table, BananaShot column, row "Score on the video" (the author, 2026-12-18): "Yes, from the winners you pick" (was "Yes, from your clicks"; the score comes from the winner pick in both ways). All B-81 contradictions are decided. |
| 84 | Scoreboard guide, method 3: "BananaShot works like this. It can also find the points for you ..." (manager, 2026-12-18). Decision 72 says that this passage uses the same words as the cut-dead-time guide, so decision 81 applies here too. |
| 85 | Home, step 1, last sentence (the author, 2026-12-18): "By hand, any angle and any light work. The auto-detection works with many camera angles too." The JSON-LD featureList item follows: "Works with video from any phone or camera. By hand, any angle and any light work." Reason: "any angle and any light" is true only by hand (decision 78). |
| 86 | Home, "Marking the points", the "Either way" line (the author, 2026-12-18): "the score comes from the winners you pick and the rules of your sport, ..." in place of "the score follows your clicks and the rules of your sport". The rest of the line stays. Same words as decision 83. |
| 87 | 2.0.0 (was 1.7.0 at the time) "What's new" popup title (the author, 2026-12-18): option A, "The app can find the points for you (preview)" (docs/site/drafts/1.7.0-changelog.md). |
| 88 | 2.0.0 changelog, run time (the author, 2026-12-18): give a range, "about 10 to 50 minutes for each hour of video, depending on the computer", in place of "A full match can take a while". (Measured: MacBook Air M1, about 20 minutes for each hour of video.) |
| 89 | The detection is fully free and local (the author, 2026-12-18): a strong point of the detection. The 2.0.0 changelog keeps "free". The site materials and the announcement can say that the detection is fully free and runs locally. Do not hint at later paid levels; they are a different story. The wording and the places: options for the author (S7). |
| 90 | The "free and local" phrase (the author, 2026-12-18): option A, "It's free, and it runs on your computer." S7 puts it in the 8 planned places (home #your-way card and tile, JSON-LD, the features card intro, the end of FAQ #what, the SwingVision guide "Better at" and table row, the 2 other guides). Options B ("Fully free, with no upload: ...") and C ("... your video never leaves your computer") were not chosen. |
| 91 | 2.0.0 YouTube promo video (the author, 2026-12-19): a short video under 1 minute that advertises the detection, with audio. Show the value and the strong sides; keep it positive; do not show exact UI buttons or small details. Two options for the author to choose from (S7). The 2.0.0 release is on hold until the author says go. |
| 92 | 2.0.0 promo video choice (the author, 2026-12-19): option A (fast cuts, big text, music). Remove the word "preview" from the video (the [PREVIEW] tag and the end card). Make the run time line clear: "10–50 min for each hour of video", with "depending on the computer" under it. Option B is not used. |
| 93 | 2.0.0 What's new images (the author, 2026-12-19): the author does not like the run picture (the 5 steps with the progress). Use the detection results page in its place: the page with the thumbnails of the found clips. The word "preview" stays in the What's new text; it goes out of the promo video only. |
| 94 | 2.0.0 What's new images, part 2 (the author, 2026-12-19): only one image for the detection (the results page from decision 93); remove the review image. Add one small image for the timeline zoom item: for example zoomed in next to zoomed out, to show the density of the points. S7 makes 2-3 options; the author chooses. |
| 95 | 2.0.0 What's new text (the author, 2026-12-19): the detection paragraph is "The new **Detect** tab is here! The app finds the rallies and makes a point for each one. Then you check them in a quick review flow and also pick the winners. It's free, and it runs on your computer." The feedback line stays. The timeline zoom gets its own "##" section with an image (out of the minor list), with the text "On the Points tab, zoom in to see each point clearly in a long match. Hover the timeline and use the touchpad gesture, or hold Ctrl (Cmd on a Mac) and turn the mouse wheel, or just use the zoom buttons." The zoom image is option C (the round lime magnifier on one timeline). All 11 languages. |
| 96 | Guide "edit a tennis match on the phone or on the computer" (the author, 2026-12-20): a new guide page that compares when to edit on the phone and when on the computer. It is fair to the phone, and it shows the strong sides of the BananaShot desktop app. The points are in docs/marketing/strategy.md, section "Edit on the computer, not on the phone". The phone illustration waits. S7 writes the draft with 3-4 options; then a review checks that the guide shows the desktop app strengths. |
| 97 | Guide 96, option C changes (the author, 2026-12-20): the guide has a goal: the reader who has not decided leaves informed and sees the strong sides of the computer clearly. Add the phone case "you do not want to move the video to the computer". Say "hotkeys" and remove the list of keys. Remove the points "many matches", "all matches in one place" and "upload the full match". The big screen point is about screen space: you do not strain to see each detail. Add an illustration that compares a 14-inch laptop, a 24-inch monitor, a normal phone, a large phone and a tablet: the video diagonal, the percentage of the screen, and the ball size in mm and px. |
| 98 | Guide 96, the author's block review (2026-12-20): A: the "at a glance" table is too big; use at most 5 rows or another format. B: the "use the phone when / use the computer when" cards in columns work. D: the quick answer works; add a question like "Do you want a fully capable, precise and convenient tool for the task? Then use the computer": the computer is the more professional way, with more precise control, a better view of the details, and often more hardware power. C: no hotkey list. The screens illustration: the BananaShot video area is too small in the drawing; it must match the real app, because the size is the advantage to show. The upload point comes back with a new reason: you upload the match from home, where the internet traffic is often unlimited, not on mobile data. |
| 99 | Guide 96, the screens illustration (the author, 2026-12-20): show 4 devices: a 24-inch monitor, a 14-inch laptop, and 2 phones (no tablet in the image). On the monitor and the laptop, the video takes the same part of the screen as in the real app now. Draw a double-headed arrow along the diagonal of each video rectangle, with the physical size (cm and inches) on the arrow. No ball size in pixels: the pixel count is not the point. The point is that on a phone the ball is often almost invisible, and on a large screen it is not. |
| 100 | Guide 96, the page structure (the author, 2026-12-20): one page with these blocks in this order: 1. the quick answer (from option D), with the question about a fully capable, precise and convenient tool (row 98); 2. "Why the full match is easier on the computer", with the new screens illustration (row 99) and a good comparison text; 3. the "use the phone when / use the computer when" cards (from option B); 4. the tablet and "use both"; 5. the final box. Options A and C are not used. |
| 101 | Guide 96, the screens illustration numbers (the author, 2026-12-20): remove the percentage of the screen and the ball size in mm. In their place, compare the ball on each device with the ball on the 24-inch monitor, by its area: for example "the ball is about 3 times smaller" on the 14-inch laptop, and the true number for each phone. The text says that the comparison is by area. |
| 102 | Guide 96, the intro (the author, 2026-12-20): the intro says what the guide is about, with no list of cases. The idea: you record your matches or practice on video, but the raw video is not the one you want to post, so you edit it. Then you have a choice: a phone app, for example one that finds the points for you with AI, or a computer app such as BananaShot. This guide helps you choose. |
| 103 | Guide 96, wording review (the author, 2026-12-20): quick answer 4 does not say "professional" (it sounds like a job); keep the meaning with other words. Block "Why the full match is easier on a computer": the author likes it; the screens comparison gets its own short heading, like the other points in the block; remove the small gray method note under the image (the guide is an overview, not every fact). The three points stay. Hotkeys: phone buttons are on the screen, not physical, so you miss more often and must look at them; on a computer you do not look at the keyboard, so you edit without taking your eyes off the video. Upload at home: keep it small and last (you often go home to upload anyway, so the phone is often not faster). Computer cards: the heat card stays (no OPTIONAL tag); add a battery card: editing on the phone drains the battery, and then you cannot use the phone for work, messages and other things; with the computer, your phone keeps its charge, and you stay online all day. |
| 104 | Guide 96, wording review 2 (the author, 2026-12-20): the heading is "a bigger video" plus a clear judgment of the call, not "a bigger ball". That point also says that editing on a large screen is much more enjoyable. The long jobs point says that the computer finds your rallies and also does the export, so the phone stays free. "Upload at home" gets a new reason, short and nice: an upload on the phone drains the battery, uses your mobile data, and the mobile network can be slow. It no longer says "editing on the phone is often not faster". |
| 105 | Guide 96 is approved (the author, 2026-12-20) as in S7 commit b907384f. Make it public: remove the draft note and noindex, add it to the guides index and the sitemap, and remove the option pages and the screens page. The deploy needs the author's word. |
| 106 | A new guide article about smart features (the author, 2026-12-20): draft it after guide 96 is live. The source is strategy.md, section "Automatic help, with the user in control": no smart feature is 100 % right, a good app is simple at its core, the user checks, fixes or skips the automatic result. |
| 107 | Task 106 is parked (the author, 2026-12-20). The 4 draft options stay on the S7 branch (commit fc9ee0e3) for later. For all article reviews: no screenshots; give the options as HTML pages with the text, and work with the text. |
| 108 | Sharp What's new images (the author, 2026-12-21): the images of the What's new popup look jagged and soft on a 125 % screen. Cause: the 2.0.0 images are 546 px, the same as their width in the popup, and Swing stretches them to the screen scale with no smoothing. Fix: the app draws each image at the screen pixel size with smooth scaling, and the images get 2x pixels (1092 px). The site pages keep the same display size. Installed apps keep their old popup code; change the 2.0.0 images on the site only if a check shows that 2x images do not look worse in the old popup at 100, 125 and 150 %. The deploy needs the author's word. Owner S7. |
| 109 | Sharp What's new images, result and @2x files (manager, 2026-12-21): S7 commit 6158c2ce. The popup draws each image at the screen pixel size with smooth scaling (SharpImageView); the 1x images also get better (zoom at 125 %: mean difference 4.48 to 1.88). Old popups draw 2x images worse at 100 % and 125 %, so the 2.0.0 site images stay 1x. The popup shows the page of the newest release in the installed app, so the next release page also reaches old popups. Decision: the Markdown keeps the 1x files; the new loader first tries '<name>@2x.png' and, if it exists, uses it at half size; old apps see the 1x file with no change. One extra request for each image is acceptable. S7 builds this; the @2x files go on the site with the next release page. The deploy needs the author's word. |

## Open questions

Write each new decision in "Decisions" at once.

- Q1: closed by decision 26. The local part of the domain address is a
  question of B-40 (post-release).
- Q2: closed by decision 19 (2026-10-06). The top of the home page has a
  still copy of the Points tab in place of a screenshot.
- Q3: closed (2026-10-06). The author read and approved the sections "This
  site" (Cloudflare Web Analytics) and "Contact and your rights" of the
  privacy page.
- Q4: closed by decisions 27 (disk space) and 28 (Windows 10).
  Measured on 2026-10-06 (signed dry run, version 1.0.0, author's
  computer): `%LocalAppData%\BananaShot` is 539 MB. `current` (the app) is
  375 MB, and `packages` (the full `.nupkg`, kept for updates) is 159 MB.
  An update also needs space for the downloaded setup and a second app
  folder for a short time (estimate: about 1 GB free in total). Windows 10
  is not tested.
- Q5: closed by decision 22.
- Q6: closed. The author approved the text of the examples section.
- Q7: closed. The still images of the videos are in `site/public/assets/frames/`: `video-doubles.webp` (the YouTube thumbnail, 1280 x 720) and `video-singles.webp` (the YouTube thumbnail of `tYNYScW4IC0`, 1280 x 720, since 2026-11-04). The site loads nothing from YouTube.
- Q8: closed by decision 24. The page has no YouTube player; the videos are plain links. The still images are on the site (Q7).
- Q9: closed. The app icon has the app accent `#C8EC46` now (`app-icon.svg`, `bananashot.ico`, the PNG files in `design/app-icon/`, and the site icons `favicon-32.png` and `icon-256.png`).

## Tasks

| Task | Scope | Depends on | Status |
|---|---|---|---|
| T1 | Skeleton: `site/`, shared CSS, header, footer, logo, favicon | — | done |
| T2 | Home page | T1 | done |
| T3 | Download page: system needs, the SmartScreen steps, the download button | T1 | done |
| T4 | FAQ page | T1 | done |
| T5 | Changelog page | T1 | done |
| T6 | Privacy page: analytics, feedback, version check, site analytics. The docs notice files point to it | T1 | done |
| T7 | Contact address: the personal Gmail in the app and on the site (decision 26). The domain address is B-40 | — | done |
| T8 | Deployment: wrangler config, custom domain, Web Analytics, `ANALYTICS_PRIVACY_URL` | T1–T6 | done |
| T9 | Release checks: links, phone width, steps in `release-checklist.md` | T8 | done |
| T10 | Contact page, in the menus of all pages, `404.html`, and `sitemap.xml` (decision 31) | T1 | done |
| T11 | Pricing page, in the menus of all pages, `404.html`, and `sitemap.xml` (decision 32) | T1 | done |

Status values: `open`, `in-progress`, `done`.

- T6: the effective date is on the page (decision 29). B-9 T7 stays open
  until the page is live.
- T1 to T6 (2026-10-03): all pages are in `site/public/`. Checked with
  `wrangler dev`: each page returns 200, `/privacy` redirects to
  `/privacy/`, an unknown path returns the 404 page, and no page scrolls
  sideways at 375 px.
- T6: the analytics and feedback sentences are the same as in the texts of
  B-9 and B-8. The version check is now a separate section. The "In short" box and the sections "This site" and "Contact and
  your rights" are new (Q3).
- T7 (2026-10-06): the privacy page ("Contact and your rights") and the
  FAQ ("Help and contact") show `leetvin@gmail.com` with a `mailto:` link.
  The page source has no plain address: `assets/email.js` makes the link
  from the reversed parts in `data-email`. Without JavaScript, the page
  shows "leetvin [at] gmail.com".
  The app already uses this address (`CONTACT_EMAIL`). B-40 changes all
  three places to the domain address.
- T8 (2026-10-06): the site is deployed with `wrangler deploy` (wrangler
  4.129.0, version ID `f66989a1-4ceb-41e7-8829-4af985ab46f3`) on the
  custom domain `banana-shot-editor.app`. Checked: each page returns 200,
  `/privacy` redirects (307) to `/privacy/`, an unknown path returns 404,
  the privacy page shows "Effective from: 2026-10-06", and the browser
  console has no errors.
- T8 (2026-10-06): Web Analytics is on with the automatic setup. Cloudflare
  adds the beacon (`static.cloudflareinsights.com/beacon.min.js`) at the
  edge, and a browser sends `/cdn-cgi/rum`. `curl` does not get the beacon,
  because it does not ask for HTML like a browser. Check in a browser.
  The download button returns 404 until the first release is published.
- T8 (2026-10-06): the author set `ANALYTICS_PRIVACY_URL` to
  `https://banana-shot-editor.app/privacy/`. The www address is a separate
  Worker (`site/www-redirect/`, version ID
  `8125b2bb-4332-4358-b444-d2c97560295c`) on the custom domain
  `www.banana-shot-editor.app`. It returns 301 to the same path and query on
  the domain without www. The main site stays static files only
  (decision 3). T8 is done.
- T8: change `ANALYTICS_PRIVACY_URL` only when the page is live. Add the
  Web Analytics script to each page, or turn on the automatic setup in the
  Cloudflare dashboard. Redirect `www.banana-shot-editor.app` to the domain
  without `www`. (All done on 2026-10-06, see above.)
- T9 (2026-10-06), on the live site:
  - Links: a script followed the 43 links and images of the 6 pages and
    checked each anchor (`#...`). All return 200. The only exception is the
    download file (`releases/latest/download/BananaShot-win-Setup.exe`). It
    returns 404 until the first release is published. `robots.txt` names
    the sitemap, and each sitemap URL returns 200.
  - Phone width: at 375 px and at 320 px, no page scrolls sideways, and no
    element goes past the right edge (the demo stages are clipped by their
    frame, as intended). Note: headless Chrome cannot make a window
    narrower than about 500 px, so its screenshots cut the text. Use the
    browser device emulation for phone checks.
  - Fixed: on a phone, the menu goes under the logo, and the row gap was 0.
    The pill of the current page touched the logo. The row gap is now 10 px
    (`site.css`, max-width 640 px). Deployed (version ID
    `75ab4414-ba02-4022-9b20-39020567dfba`).
  - `release-checklist.md` step 9 has the site steps: the changelog date and
    the download link of the new release. Step 3a has the privacy page.
  - Minor, not fixed: the menu links on a phone are 23 px high. WCAG 2.2
    asks for 24 px or enough space around the target; the space between the
    links is enough.
- B-40 (2026-10-06): the contact address is now
  `contact@banana-shot-editor.app`. Cloudflare Email Routing forwards it to
  the Gmail of the author, and a test email arrived. The author replies from
  the Gmail. The app (`CONTACT_EMAIL`), the privacy page, and the FAQ show
  the new address. The site is deployed (version ID
  `65b89769-cc82-47ca-aafc-1d6e4b10cd63`). Released apps show the Gmail
  until the users update, so the Gmail stays in use.
