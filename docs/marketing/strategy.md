# Marketing strategy: the first users

Written on 2026-10-08, two days after the release of 1.0.0. The source is the
author's handwritten notes (three goals: attract users, increase the reach,
expose the app) and a review of the app, the site, and the market.

The numbers in this file are estimates, not measurements. Replace them with
real numbers from the cockpit when you have them.

## 1. Summary

- The first 10 users come from people, not from channels. Ask people that you
  know or can find by name. Do not wait for strangers to find the site.
- The best first users are players who already record their matches and post
  them on YouTube with no editing. They have the problem today.
- The strongest offer is "I edit one of your matches for you, free". The
  result shows the value better than a text.
- Each exported video is an advertisement. The scoreboard already has the
  "BananaShot app" credit line. Add the site link to the video description
  each time.
- Use one main message: "Your full match, without the dead time, with a real
  scoreboard. Free, on your PC, no AI to fix."
- Do not spend money on ads now. Do not open many social accounts now.
- Padel, languages, macOS, and pickleball increase the reach later. Do them
  after the first users show what they want.

## 2. Where we are now

### What helps adoption

- It is free, with no account and no ads. From 2.1.0, a video with points
  that the automatic detection found has a small watermark (B-101). It
  helps more people find the app. The user can turn it off at any time, for
  free.
- It solves one clear problem: a 2-hour recording becomes a 30-minute video
  with a score.
- The competitors are mostly phone apps with AI and a subscription.
  SwingVision Pro costs about $180 per year. Aero AI costs about $179 per
  year. BananaShot costs nothing.
- The video stays on the PC. Many players do not want to upload their
  matches to a cloud service.
- The author is a real tennis player and made the app for personal use. This is a
  good story for communities.
- The site is ready: demos, FAQ, privacy notice, and two real match videos.
- The cockpit already counts site visits, downloads, sessions, and exports.
- The scoreboard shows the "BananaShot app" credit line. It is on by default.

### Big files: an advantage of local editing

- A 2-hour match in 4K 60fps is about 50 GB. An iPhone records about
  440 MB per minute in 4K 60fps (HEVC).
- BananaShot opens such a file from the disk. There is no upload and no
  wait.
- A cloud tool must upload the file first. The time depends on the upload
  speed of the connection:

  | Upload speed | Time to upload 50 GB |
  |---|---|
  | 10 Mbit/s | about 11 hours |
  | 20 Mbit/s | about 5.5 hours |
  | 50 Mbit/s | about 2.2 hours |
  | 100 Mbit/s | about 1.1 hours |

- Phone editors must also play and cut a 4K 60fps file on a phone. A PC
  with a graphics card does this more easily.
- The numbers above are arithmetic, not measurements of a competitor. Do
  not say that a specific app has a file size limit or is slow before you
  test it.
- Measured on 2026-10-08: a 50 GB 4K 60fps file opens in about 1 second.
  The home page and the FAQ say this now.

### Edit on the computer, not on the phone (the author, 2026-12-20)

Two more advantages of editing a match on a computer:

1. **Long jobs do not slow down, and they do not drain a battery.** On a
   phone, the processing of a full match takes a long time. When you lock
   the screen, the job continues more slowly in the background, so it
   takes even longer. It also drains the phone battery. On a computer, the
   job runs at full speed while you do other work.
2. **A large screen shows each point clearly.** A phone screen is small,
   so it is hard to see what happens on the court. A fault or a let is
   easy to miss on a phone. On a computer screen, you can see each point
   and check each call.

- Use these points as general facts about phones and computers. Do not
  say that a specific app is slow or drains the battery before you test
  it.
- Illustration idea (the author, 2026-12-20): a generic phone editor
  screen, made from a real rally-cut app screen but with no app name, no
  logo, and no real match footage. It shows how small the video is on a
  phone. Measured on that real screen (2026-12-20): the video takes about
  21 % of the screen (825 x 463 of 899 x 2000 px). The far player is about
  70 px tall on a 2000 px screen, which is about 5 mm on a 6-inch phone.
  The lists, tabs and buttons take the rest of the screen.
- The author's own test (2026-12-20): one phone rally-cut app played the
  author's 4K 60fps match with some lag. This is one test on one phone.
  Do not name the app or say this in public as a fact about it.
- Decision (the author, 2026-12-20): first make a guide on the site that
  compares when to edit on the phone and when on the computer. The
  illustration waits. The guide is fair to the phone. The author's points:
  - **Use the phone** when you are on the go and do not have your
    computer with you. Then it is the phone or nothing.
  - **Use the computer** when the phone is not powerful. The conversion
    and the detection can take a long time on some phones.
  - **Use the computer** when you record with an action camera or another
    device that is not a phone. That device cannot run the app, or cannot
    run it smoothly.
  - **Use the computer** when the phone has little free space. You move
    the files to the computer to free the phone. Then the video is
    already on the computer, so you edit it there.
  - **Use the computer** for fast edits with the keyboard and the mouse.
    BananaShot has full hotkey support. You can make most edits with the
    keys, so you do not move to the mouse or look for a button in the UI.
    The guide shows this with BananaShot as the example. Before the guide
    is public, check the hotkey list in the app, so that the text claims
    only the edits that have a key.
  - **Use the phone** to share one point with friends right after the
    match (agreed by the author, 2026-12-20).
  - **For the full match, the phone is not faster.** The author's own
    test on one phone app (2026-12-20): the conversion of the 4K match to
    1080p took about 1 hour. The rally detection took about 1 more hour.
    Then the review and the checks were manual work in a small phone UI.
    This is slower than on the computer, because of the small screen.
    Do not name the app. In the guide, say only that a full match can
    take hours on a phone before the review starts, as one test on one
    phone.
  - **Use the computer, and your phone stays free** (agreed by the
    author, 2026-12-20). While the computer does the long job, you use
    the phone for work and for other things. The edit puts no limit on
    your normal life.
  - **A tablet is a hybrid** (agreed by the author, 2026-12-20). It sits
    between the phone and the computer, and it is not always the best of
    both. It has a bigger screen, and some tablets have a keyboard and a
    mouse. But you must copy the files to the tablet first, and that
    takes time. Its storage is often not large, so a full archive of your
    matches is hard to keep there. Write this as a fair view, not as a
    fixed rule: tablets are different.
  - **Use the phone** when you do not have a computer at all (the author,
    2026-12-20). In many countries and families, there is no computer.
    So the phone cases are: no computer, on the go, and one point to
    share now.
  - **The big screen point is about the ball and the lines** (the author,
    2026-12-20), not the far player: we mostly watch the ball. On a phone,
    the ball and the lines are hard to see, so it is hard to tell if a
    ball is in or out, or where the ball is. Say "see clearly", not "see
    each call".
  - **Moving through a long video is hard on a phone** (the author's
    experience, 2026-12-20). A match video is long, and the author has not
    seen a phone UI that lets you move freely through the video and jump
    between rallies. On a computer you can do this with the timeline and
    the keys. Do not say that no phone app can do this.
  - **The goal of the guide** (the author, 2026-12-20). The reader looks
    at the alternatives and has not decided. At the end, the reader is
    informed and sees the strong sides of editing on the computer
    clearly, so the reader can make an informed choice. Each part of the
    guide must help this goal.
  - **Use the phone** also when you do not want to move the video to the
    computer (the author, 2026-12-20).
  - **Hotkeys, not a key list** (the author, 2026-12-20). Say that the
    hotkeys make the edits fast. Do not list each hotkey: a reader who
    does not use the app yet gets no use from the list.
  - **Screen space** (the author, 2026-12-20). A laptop screen or a
    monitor gives you a lot of screen space, so you do not strain to see
    each detail. Show this with an illustration: simple layouts of a
    14-inch laptop, a 24-inch monitor, a normal phone, a large phone (and
    a tablet), each with the video diagonal in cm and inches, the
    percentage of the screen that the video covers, and the size of the
    ball in mm and in pixels.
  - **Not in the guide** (the author, 2026-12-20): many matches, all your
    matches in one place (an archive), and the upload of the full match.

### What blocks adoption

- Windows only. Many video people use a Mac. Many players use only a phone.
- Windows SmartScreen shows "Windows protected your PC". Some people stop
  there.
- Each version works for 6 months. Some people can think that this is a trap
  before a paid version. The FAQ explains it, but a first-time visitor does
  not read the FAQ.
- Manual marking takes time. A 2-hour match can take 20 to 40 minutes of
  marking (estimate). The "No AI" message must say that this is a choice for
  accuracy, not a missing feature.
- Nobody knows the app yet. There are no reviews, no mentions, and no
  social proof.

### Competitors and alternatives

The full grouped list is in `docs/marketing/competitors.md`.

| Alternative | What it does | Weak point that BananaShot fixes |
|---|---|---|
| Do nothing (upload the raw video) | Free, no work | Nobody watches 2 hours of ball pickups |
| General editors (DaVinci Resolve, Premiere, CapCut, Shotcut) | Cut anything | Long learning curve, no tennis score, the scoreboard is manual work for each point |
| SwingVision (iPhone, iPad, Mac, Android) | AI cuts (also in the free plan), stats, line calls, automatic score | The score needs Pro, about $180 per year. No Windows app, a recommended camera position, AI errors |
| Aero AI, Perfect Swing (iPhone) | AI cuts dead time | Subscription or Apple only, no scoreboard |
| Scorify, BT Tennis Camera, Scoreboard apps | Score on the video while you record | You must keep score during the match. No dead-time cut |
| Tennis Studio (Windows, Microsoft Store) | Cut, crop, score overlay from a Garmin watch | Closest competitor. Check its price and quality before you compare |
| Club camera systems (for example Rackety, TiePlayer) | Automatic recording at the club | Only at partner clubs, the video is on their server |

Action: install Tennis Studio and try it with one match. Write down one
thing that BananaShot does better. Use it in replies when somebody asks
"why not X?".

## 3. Positioning

### The one-sentence pitch

"BananaShot turns your full tennis match recording into a short video with a
real scoreboard. Free, on your PC, and no AI to fix."

### Three supporting points

1. Watchable: only the points, with the score, the stats, and your comments.
2. Correct: you mark the points, so each cut and each score is right.
3. Yours: free, no account, no upload, works offline.
4. Made for big files: a 4K 60fps recording of a full match (about 50 GB)
   opens at once, because there is nothing to upload.

### Words to use and words not to use

- Use: "full match", "dead time", "scoreboard", "share with your friends",
  "your coach", "your opponents", "free", "4K 60fps", "no upload".
- Do not lead with "No AI". Lead with the result. Use "No AI" as the answer
  to "why must I mark the points myself?".
- Do not use "manual" alone. It sounds slow. Use "you decide each cut, with
  one key".

### Automatic help, with the user in control (the author, 2026-12-17)

The author's view of smart features. Use it for all texts about the
automatic detection: the site, the app, the guides and the posts.

- No smart feature is 100 % right, and none will be. A smart feature makes
  judgments, and a judgment is sometimes wrong. A tricky video or a special
  case can make it fail.
- So a good app is "simple at its core": a base that the user can see,
  understand, check and adjust, and that does what the user says. The
  smart part sits on top of this base.
- The smart part saves time and effort. That is its value. But the user can
  always correct it, and the user can skip it completely and do the work
  with the simple base.
- Do not trust a smart result without a check. Our users want correct and
  complete rallies and a correct score; most of them do not accept missing
  rallies or a wrong score. A short check is a small price for the time
  that the automatic part saves. The app makes this check as easy as
  possible: the results are visible and easy to adjust.
- Words: call it "automatic detection", "auto detection" or "rally
  detection". Do not present it as "AI". The word "AI" can appear in a few
  places (for example a FAQ answer or a search-facing sentence) to help
  people who search with that word, but it is not the name of the feature.
- Message to the visitor: you are in control. You can use the automatic
  detection to save time, check its result quickly, fix what it got wrong,
  or not use it at all.
- The detection makes our position stronger, not weaker (the author,
  2026-12-17). The old message ("no AI to fix") was fully true without the
  detection, and its base stays true: the same simple, controlled app is
  still there, and it goes nowhere. Now the user can choose the way: the
  old, fully controlled way, or the new automatic way, with the tools to
  see, check and adjust each result. The user can opt out at any time.
  This is the right way to have automatic help: it is easy to fix, and it
  is not required. Present this choice as a strength, and keep the first
  vision: the user is in control, each cut is where the user wants it, and
  the score is correct.
- Texts to change before the detection ships: the pitch above ("no AI to
  fix") and the home page section "No AI involved" (it says that the app
  runs no AI model). Rewrite them in the spirit of the item above; do not
  drop the message, extend it.

## 4. User groups (portraits)

Your notes list reasons why a person edits the video by hand: not satisfied
with AI, does not want to share the videos, wants control, likes the
process. These are motives. A person can have more than one. The groups below
are situations. Each group has its own place to find the people and its own
message.

### Group A: the club player who records matches (main group)

- Who: an amateur player, often 25 to 55 years old, NTRP 3.0 to 5.0. Plays
  league matches or matches with friends. Has a phone tripod or an action
  camera.
- Problem: has many raw match files. Never watches them again. Friends do not
  watch them.
- Motive from the notes: wants control, does not want to upload, likes the
  process, does not want to pay a subscription.
- Where: r/10s, Talk Tennis forum (tennis-warehouse.com), local Facebook
  groups, WhatsApp and Telegram chats of clubs and leagues, YouTube comments
  of match videos.
- Message: "Turn the match that you recorded last weekend into a 30-minute
  video with a scoreboard. Send it to your opponent."
- Size: large. This group is the main target for the first 100 users.

### Group B: the amateur YouTuber who posts matches (multiplier)

- Who: a player with a small YouTube channel (about 100 to 50,000
  subscribers) who posts full matches. Many of these videos have no score
  and keep all the dead time.
- Problem: editing takes hours, or the videos get few views because they are
  long.
- Why important: each of their videos shows the "BananaShot app" line to all
  their viewers. One YouTuber can bring more users than one Reddit post.
- Where: YouTube search, for example "full match 4.0", "USTA league match",
  "NTRP 3.5 singles", "club tennis match", "tennis match vlog".
- Message: "I edited one of your matches with my free app. Here is the
  result. You can use it, and you can make the next one yourself."
- Many of them record in 4K 60fps with an action camera or a good phone.
  The big-file advantage matters most to this group: "Your 4K 60fps files
  open at once. Nothing to upload."

### Group C: the coach and the academy

- Who: a coach who records students in matches. A small academy.
- Problem: wants to show a student the important points with the score and
  comments. Has no time to edit.
- Why important: one coach can bring many students and parents.
- Features that matter: comments on the video, favorites export, statistics.
- Where: local clubs (start in Batumi and Tbilisi), coach groups on
  Facebook, LinkedIn, coach forums.
- Message: "Mark the key points, add your comments, and send the student a
  short video with the score."

### Group D: the parent of a junior player

- Who: a parent who records tournament matches of a child.
- Problem: wants to send a short video to the family, to the coach, or to a
  college recruiter (USA).
- Where: junior tennis Facebook groups, academy chats, tournament venues.
- Message: "Send the coach only the points of yesterday's match, with the
  score."
- Note: this group is large in the USA. The college recruiting video is a
  strong need.

### Group E: the person who does not trust AI or the cloud

- Who: a person in any group above who tried SwingVision or a similar app and
  did not like the errors, the price, or the upload.
- Where: threads that compare tennis apps, SwingVision reviews and
  complaints, "SwingVision alternative" searches.
- Message: "No subscription, no upload, no wrong cuts."

### Group F: players of other sports that count points (later)

- Padel: grows fast in Europe, Latin America, and the Middle East. The score
  rules are almost the same as tennis. The app supports padel since B-14
  (2026-10-10). The improvements are B-45.
- Pickleball: very large in the USA. It has a different score system. The
  "plain points" mode works now, but a real pickleball score is better.
- Table tennis, badminton, squash, beach volleyball: "plain points" works
  now.
- Do not promote to these groups before the app supports their score rules.
  A bad first contact is hard to fix.

### People who are not the target now

- Mac users and phone-only users. Collect their emails or requests. They are
  the users of the macOS version (B-13).
- Professional teams and analysts. They need different tools.

## 5. Channels

The table rates each channel for the first 10 to 100 users. Effort is the
time of the author. Fit is how many target users are there.

| Channel | Effort | Fit | When | Note |
|---|---|---|---|---|
| Personal network (partners, opponents, club) | Low | High | Now | The fastest way to the first 10 |
| Edit-for-free offer to YouTubers (group B) | Medium | High | Now | Best ratio of effort to reach |
| Own YouTube channel | Medium | High | Now | Tutorials and match videos. Search brings views for years |
| r/10s and other subreddits | Low | High | Week 2 | One honest post. Then reply in threads |
| Talk Tennis forum (tennis-warehouse.com) | Low | High | Week 2 | Old, active amateur community |
| Facebook groups (clubs, leagues, juniors) | Low | Medium | Week 2 | Read the group rules first |
| WhatsApp and Telegram chats (clubs, Russian-speaking tennis chats) | Low | Medium | Now | Only chats where you are a member |
| Offline: clubs, coaches, tournaments in Georgia | Medium | Medium | Week 2 | Offer to edit a tournament final |
| Software catalogs (AlternativeTo, Softpedia, MajorGeeks, Microsoft Store, winget) | Low | Low to Medium | Week 3 | Each listing is a permanent link and a small, steady flow |
| Show HN (Hacker News) | Low | Low (few players) | Month 2 | Good for the story ("Kotlin, Swing, libmpv, FFmpeg"). Brings developers, few players |
| Product Hunt | Medium | Low | Month 2 to 3 | Prepare well. One chance per product |
| Site SEO and how-to articles | Medium | Medium, slow | Month 1 to 6 | Answers to "how to add a scoreboard to a tennis video". Outline: `seo.md` |
| Instagram, TikTok, Shorts | High | Medium | Month 2 | Needs vertical clips (B-16) to work well |
| X (Twitter) | Low | Low | Optional | Few amateur tennis players. Useful only to talk to other indie developers |
| Paid ads | Money | Unknown | Not now | Test only after the site converts well |

### Notes for each channel in your notes

- YouTube, your channel: post your matches made with BananaShot (you have
  two). Add a 3-minute tutorial "From a 2-hour recording to a match video in
  4 steps". Put the site link in the first line of each description. A
  tutorial is the most useful video for search.
- YouTube, other channels: see group B and the template in section 9. Do
  not post links in comments of other channels. It looks like spam, and
  YouTube hides it.
  Post comments from the personal account (@leetvin), not from the
  BananaShot channel. On 2026-10-19, YouTube removed two comments of the
  BananaShot channel at once, without a link. The same day, a comment from
  the personal account stayed. The BananaShot channel is new and has no
  comment history. The list of channels is `youtube-outreach.csv` (not in
  Git).
- Video watchlist: `video-watchlist.csv` (not in Git) keeps the match
  videos of all sports that you find, before you decide on them. It is
  wider than the outreach list. Values:
  - State: `Raw` (no cuts, no score), `Trimmed` (cuts, no score),
    `Trimmed + score`, `Score only` (score, no cuts), `Edited` (other
    work, for example comments or slow motion).
  - Tool: the app that made the video, or `?`.
  - Decision: `Undecided`, `Contact` (offer the app; then move it to the
    outreach list), `Learn` (a feature that the app does not have),
    `Approach` (a way to approach this type of author), `Skip`.
- Reddit: read the rules of each subreddit. Most subreddits remove posts of
  new accounts that only promote. Take part in threads for one to two weeks
  first. Then post one honest "I made this for myself" post with a video.
  Answer each comment on the first day.
- X: the backlog (B-34) already rates X as not useful for tennis players. I
  agree. Use your time on YouTube and the forums first.
- Offline: see section 7, tactic 8.

### More channels that you did not list

- Talk Tennis forum (tennis-warehouse.com): a large forum of amateur players.
  Many members post their match videos and ask for feedback on their game.
- Local chats in Russian, Georgian, and other languages that you speak. The
  app UI is in English, but the video result needs no language.
- People who already asked the question. Search Reddit, forums, and Quora
  for "edit tennis match video", "add score to tennis video", "remove time
  between points". Reply with real help. Mention the app as one option.
- Equipment communities: phone tripod and fence mount makers for tennis,
  action camera forums. A mount maker can show your app to their customers.
- Score-keeping apps for watches (Garmin, Apple Watch, Wear OS). Their users
  already keep score. A later import of their score into BananaShot is a
  product idea and a partnership idea.
- Tennis bloggers who review gear and apps. Send a short email with a ready
  video.

## 6. Increase the reach (product levers)

These changes bring new groups of users. Each one costs development time.
Do them in the order of what the first users ask for.

| Lever | New users | Cost | Recommendation |
|---|---|---|---|
| Video description text after export (site link, "Made with BananaShot") | Viewers of each exported video | Very low | Do first. A "Copy description" button. The place in the app is not decided (not part of B-46) |
| Vertical clips for Shorts, Reels, TikTok (B-16) | Social media users | Medium | High value: each clip with the credit line is an ad |
| Padel (B-14 done, improvements B-45) | Padel players: Europe, Latin America, Middle East | Medium | Do after the first 20 to 30 tennis users |
| Languages (B-11) | Players who do not read English | Medium, and each language needs care | Start with Spanish (Spain and Latin America, padel too). Then the languages of real users from the cockpit |
| macOS (B-13) | Mac users, many video people | High | Collect requests first. Count them |
| Pickleball score | USA, very large and growing | Medium | Ask in pickleball communities if the need is real |
| Smaller installer (B-29) and winget (B-28) | Small, but less friction | Medium | Later |
| Less SmartScreen friction | All new users | Grows with downloads | The signed EXE gets reputation with time. Explain it on the site (done) |

## 7. How to get the first 10 users

A "user" here is a person who installs the app and exports at least one
video. A download alone is not a user. The cockpit shows both numbers.

A rough funnel (estimate): from strangers, 100 site visits give about 5 to 10
downloads, and about half of the downloads give an export. From a personal
request, the rate is much higher. Thus personal requests are the fastest way
to the first 10.

### Tactic 1: people in your own videos

- The players in your doubles and singles videos (Batumi) already saw the
  result. Ask each of them to record their next match and try the app.
- Send your opponents the edited video of your match together. People share
  videos where they play.
- Expected: 2 to 4 users.

### Tactic 2: your tennis friends and club

- Write to each tennis contact one by one. A group message is easy to
  ignore.
- Offer to sit with them for 10 minutes for the first project.
- Ask for one honest sentence of feedback after the first export.
- Expected: 2 to 4 users.

### Tactic 3: edit a match for a YouTuber (group B)

- Find 20 small channels that post full amateur matches with no score.
- Take one of their videos (ask first, or use a video with a permissive
  license). Edit it with BananaShot. Send the result to the owner with the
  template in section 9.
- Ask for nothing except to try the app for the next match.
- Expected: 3 to 5 replies, 1 to 3 users. Each user then shows the credit
  line to their viewers.

### Tactic 4: one honest Reddit post on r/10s

- Stopped (the author, 2026-12-22): the author asked the r/10s moderators,
  and they do not allow posts about the app. Do not make the post below on
  r/10s, and do not hide the app in another type of post.
- Before the post: take part in r/10s for 1 to 2 weeks. Answer questions
  about recording and gear.
- The post: your story, one 30-second clip or a link to your match video,
  what the app does, that it is free, that it is Windows only. Ask for
  feedback, not for downloads.
- Expected: 50 to 500 visits, 1 to 5 users (high variation).

### Tactic 5: Talk Tennis forum

- Same approach as Reddit. Use the section for videos or general topics.
- Also reply to threads where people post raw match videos: "Here is a
  version with only the points, if it helps."

### Tactic 6: answer old questions

- Search for questions about tennis video editing on Reddit, forums, and
  Quora. Many have no good answer.
- Write a real answer with steps. Mention the app at the end. Say that you
  are the author.
- Expected: few users now, but the links work for years.

### Tactic 7: local chats in your languages

- Russian-speaking tennis chats (Telegram, WhatsApp) are large and active.
- Post only where you are a member and where the rules allow it. Post a
  video first, the link second.
- Expected: 1 to 3 users.

### Tactic 8: offline in Georgia

- Talk to 2 or 3 coaches at your club and at clubs in Batumi and Tbilisi.
  Show the app on a laptop with a video of their own player.
- Offer to edit the final of a local amateur tournament for free. The
  organizer posts it, and all players see it.
- Print a small card or a QR code to the site for the club notice board.
- Expected: 1 to 3 users, and good local content for your channel.

### Tactic 9: your 3-minute tutorial video

- Record your screen while you edit a short match. Show the four steps.
- Use it in every message above. A video answers most questions before
  people ask.

### A realistic plan for the first 10

| Tactic | Expected users |
|---|---|
| 1. People in your videos | 2 to 4 |
| 2. Tennis friends and club | 2 to 4 |
| 3. Edit for YouTubers | 1 to 3 |
| 4 and 5. Reddit and Talk Tennis | 1 to 5 |
| 7 and 8. Local chats and offline | 1 to 4 |
| Total | 7 to 20 |

Tactics 1 and 2 alone can give 5 users in one or two weeks.

## 8. The plan: now and later

### Phase 0: preparation (this week, 2 to 4 hours)

- [ ] Measure the app with a real 4K 60fps file of about 50 GB on your PC.
      Done: the file opens in about 1 second (2026-10-08). The home page and
      the FAQ show it. Still to measure: the time to seek to a point, if the
      playback is smooth, and the export time of "Only points" (Balanced).

- [x] Make a social preview image (`og:image`, 1200 × 630) with a real frame
      of a match and the scoreboard. Use it on all pages. Links in chats and
      on Reddit then show a match, not an icon. Done on 2026-10-08:
      `site/public/assets/og-image.jpg`. Deploy the site to publish it.
- [x] Record the 3-minute tutorial video. Put it on the home page and on
      YouTube. The shot list, the spoken text, and the YouTube texts are in
      `tutorial-video.md`. Done on 2026-10-18:
      https://youtu.be/ZyeuGv_1Ofo (8 minutes). The main voice track is
      English. The home page
      plays it, and three guides link to it. The open items are in
      `tutorial-video.md`, "After the video is published".
- [x] Add the site link and one line about the app to the descriptions of
      your two match videos. The texts are in `tutorial-video.md`,
      section 5. Done by 2026-10-18.
- [x] When YouTube verifies the BananaShot channel, add the site link to
      the channel and to its videos. Before the verification, YouTube does
      not accept links. The texts with the link are in
      `youtube-channel.md`. Done by 2026-10-18.
- [x] Deploy the cockpit, if it is not deployed yet. Write down the start
      numbers: visits, downloads, installs, exports. Done on 2026-10-15:
      the start numbers are 0 users. The data:
      - Site (the beacon counts since 2026-10-13): 7 visits. 6 are from
        Georgia (the author), 1 is from Brazil, with no referrer.
      - Setup downloads on GitHub: 4 of 1.0.0 and 2 of 1.1.0 (the author and
        the testers).
      - App sessions: only 2 first sessions (`session_n_1`), both from
        development builds. All sessions of the release builds are from
        installs with 6 or more sessions (the author).
      - Bots: Googlebot read the site 10 times. Google indexes the site.
      Count the results of Phase 1 from this date. Your own visits,
      installs, and exports are not users. To keep them out of the numbers:
      on the site, open `?nocount` once in each browser (site/README.md,
      "Page view counter"). In the app, turn off the usage statistics on
      the Privacy page, on each PC. The development runs on the same
      Windows user use the same setting.
- [x] Make a simple sheet (a spreadsheet is enough) of people you contacted:
      name, channel, date, reply, installed, exported, feedback. Done on
      2026-10-14: `contacts.csv`. Git does not track it, because it holds
      the names of real people.
- [x] Prepare a short answer for the questions that will come: "Mac?",
      "Why the 6 months?", "Why not AI?", "Is it a virus?" (SmartScreen).
      Done on 2026-10-14: `answers.md`.

### Phase 1: the first 10 users (weeks 1 to 3)

- [ ] Tactics 1 and 2: 15 personal messages.
- [ ] Tactic 3: find 20 YouTube channels. Edit 3 of their matches. Send 3
      messages per week.
- [ ] Start activity on r/10s and Talk Tennis. Post at the end of week 2.
- [ ] Talk to each new user. Ask three questions: "How did you find the
      app?", "What was hard?", "What did you want that is not there?".
- [ ] Fix the first problems quickly and tell the user that it is fixed. A
      fast fix makes a user into a supporter.
- Done when: 10 people exported a video.

### Phase 2: the first 100 users (months 1 to 3)

- [ ] Publish one video each week on your channel: a match, a tutorial, or a
      feature.
- [ ] Add the "Copy description" text (section 6). The place in the app is not decided.
- [ ] Add 2 or 3 short quotes of real users to the home page (with their
      permission).
- [ ] Write 3 to 5 how-to pages on the site. Examples: "How to add a
      scoreboard to a tennis video", "How to record a tennis match with a
      phone", "How to cut the dead time from a match video".
- [ ] Add the app to AlternativeTo, the Microsoft Store, winget, and 2 or 3
      software catalogs. AlternativeTo: submitted on 2026-10-18 (`seo.md`).
      Microsoft Store: in the Store since 2026-12-29
      (`microsoft-store/README.md`).
- [ ] Open the social accounts of B-34 (YouTube and Instagram first) when
      you can answer messages there.
- [ ] Post a "Show HN" with the technical story.
- [ ] Start the first product lever with the most requests (probably vertical
      clips or padel).
- Done when: 100 people exported a video, and about 20 of them use the app
  for a second match.

### Phase 3: reach (months 3 to 12)

- [ ] Padel (B-14 is done), then promote in padel communities in Spanish.
- [ ] Spanish UI (B-11), then the other languages of real users.
- [ ] macOS (B-13), when the requests show enough demand.
- [ ] A Product Hunt launch with a ready video and the first reviews.
- [ ] Partnerships: mount makers, score-keeping watch apps, tennis
      YouTubers.
- [ ] A Discord or a WhatsApp channel at about 100 active users (B-34).
- [ ] Decide on the Pro version only after the free version has steady
      users.

### What to measure

| Number | Source | Why |
|---|---|---|
| Site visits and the referrers | Cockpit (Cloudflare Web Analytics) | Which channel works |
| Downloads | Cockpit (GitHub releases) | Interest |
| First sessions | Cockpit (analytics, `session_n_1`) | Real installs |
| Exports | Cockpit (analytics) | Real users (activation) |
| Second and later sessions (`session_n_2_5` and more) | Cockpit | Users who come back |
| Messages sent, replies, users | Your sheet | Which tactic works |

Look at the numbers once a week, not each day. Small numbers change a lot.

## 9. Message templates

Change each template for each person. A message that looks copied gets no
reply.

### To a YouTuber who posts full matches

> Hi [name], I watched your match against [opponent] from [month]. Nice
> [specific point or shot]!
>
> I play tennis too, and I made a free Windows app that cuts the time
> between the points and adds a scoreboard. I tried it on your match: here is
> the result, [link, unlisted]. It is 35 minutes instead of 1 hour 50.
>
> If you like it, you can use this video. The app is free, with no account
> and no upload: banana-shot-editor.app. Here is how it works (8 min):
> https://youtu.be/ZyeuGv_1Ofo. I am happy to help with your first
> project, and I want to hear what is missing.
>
> Dmitri

### To a tennis friend or a club member

> Hi [name]! Remember our match on [date]? I made an app that turns a match
> recording into a short video with the score. Here is ours: [link].
>
> Next time you record a match, try it. It is free. Here is how it works
> (8 min): https://youtu.be/ZyeuGv_1Ofo. Or I can show you in 10 minutes.
> And tell me honestly what is bad. I want to make it better.

### To a coach

> Hello [name], I am Dmitri, a player at [club]. I made a free app that makes
> a short video from a match recording: only the points, a scoreboard, and
> comments on the video. Coaches can mark the key points and send a student a
> 5-minute video with notes.
>
> Can I show it to you for 10 minutes? I can use a video of one of your
> students.

### A Reddit or forum post

> Title: I got tired of 2-hour match videos that nobody watches, so I made a
> free app to cut them down and add a scoreboard
>
> I record most of my matches, but nobody (me too) watched the raw files.
> Editing in a normal video editor took me hours, and I did not like the AI
> apps: they cost a subscription, they upload the video, and the cuts and
> the score were often wrong.
>
> So I made BananaShot for myself. You mark the start and the end of each
> point with one key, click who won it, and export. The app counts the score
> by tennis rules and adds a scoreboard and stats. A 2-hour match becomes
> about 30 minutes.
>
> Here is one of my doubles matches made with it: [link]. And here is how
> I edit a match, step by step (8 min): https://youtu.be/ZyeuGv_1Ofo
>
> It is free, with no account, and the video stays on your PC. Windows only
> for now (Mac is planned). Site: banana-shot-editor.app
>
> I would really like feedback: what is missing, what is confusing, what
> would make you use it?

## 10. What not to do

- Do not post the same text in many places on the same day. Moderators and
  spam filters see it.
- Do not post links in comments under other people's videos.
- Do not hide that you are the author. Honesty is the main advantage of a
  one-person project.
- Do not buy ads, followers, or reviews.
- Do not open many social accounts now. Each account is a promise to answer
  there (B-34).
- Do not launch on Product Hunt before you have a tutorial video and real
  user quotes.
- Do not promote to padel or pickleball players before the app supports
  their score rules.

## 11. More ideas (not rated)

- A monthly "match of the month": users send a video made with the app. You
  show the best one on your channel and on the site.
- A "Made with BananaShot" playlist on YouTube with videos of users (with
  their permission).
- A short "How to record your match" guide: phone position, height, a fence
  mount, the battery, the storage. People who record better get better
  results with the app.
- A highlight reel of the favorites of a season. Players like a "my best
  points of 2026" video.
- A small referral line in the app: "Did a friend show you a video? Tell us
  who." It helps to know which videos bring users.
- Ask each happy user to send the video to their opponent. Each match has
  two to four players.
- A short case study with a coach: "How [coach] uses BananaShot with
  students".
- Local press or a tennis federation newsletter in Georgia: "A Batumi player
  made a free app for tennis players".
- A collaboration with a tennis gear reviewer: give them a ready video of
  their own match.
- A score import from watch apps (Garmin, Apple Watch). Players who keep
  score on the watch then need only to mark the points.

## Sources

- SwingVision prices: [App Store listing](https://apps.apple.com/us/app/swingvision-tennis-pickleball/id989461317)
- SwingVision on Android: [SwingVision blog](https://blog.swing.vision/2026/11/18/swingvision-android/)
- SwingVision plans: [plan page](https://swing.vision/subscribe)
- Aero AI: [App Store listing](https://apps.apple.com/us/app/aero-ai/id6744615101)
- Perfect Swing: [App Store listing](https://apps.apple.com/us/app/id6751231905)
- Tennis Studio for Windows: [Microsoft Store listing](https://apps.microsoft.com/detail/9mwj0rtzbmqm?hl=en-US)
- Scorify: [App Store listing](https://apps.apple.com/app/6749523905)
- Rackety at a padel club: [CN Montjuïc](https://www.cnmontjuic.cat/record-your-matches-with-rackety-great-news-at-lets-padel-montjuic/)
- Reddit self-promotion practice (third-party guide): [redship.io](https://redship.io/blog/reddit-self-promotion-rules)
