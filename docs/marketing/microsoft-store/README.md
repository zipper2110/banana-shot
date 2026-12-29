# Microsoft Store: how to publish BananaShot

Written on 2026-12-25. The steps come from the Microsoft pages of that day.
Partner Center can look different.

Status: version 2.0.0 is in the Store (submitted on 2026-12-28, approved by
2026-12-29): `https://apps.microsoft.com/detail/XPDMLV107D2LJ6`

- Version 2.1.0 is submitted as an update (2026-12-29). Microsoft reviews it
  (up to 3 business days). Until then, the Store has version 2.0.0.
- The install from the Store works (the author, reported on 2026-12-29).
- Open: the Store shows the publisher "Captain Jack" (2026-12-29). The
  license and the signature of the setup file name Dmitrii Litvin. The author
  decides if the publisher name must change.

Decision: publish the signed setup EXE of the GitHub release, not an MSIX
package. The app keeps its own update ("Update and restart").

| File | Content |
|---|---|
| `listings/<language>.md` | The listing texts in the 11 languages |
| `images/box-art-1080x1080.png` | The Store logo, 1:1 (required) |
| `images/poster-720x1080.png` | The poster art, 2:3 (recommended) |
| `make-listings.mjs` | Makes `listings/` from the site texts, and fills in the CSV file for Partner Center. Run it again when the texts of the site change |
| `store-texts.json` | The texts that only the Store has, in the 11 languages |

## 1. Before you start

- [ ] Decide the account type. **You cannot change it later.**

  | | Individual | Company |
  |---|---|---|
  | For | Publishing under your own name, not as part of your business, trade, or profession | A registered business, or a freelancer who publishes as part of the business |
  | Needs | A personal Microsoft account, a government ID, and a selfie | A DUNS number or business registration documents, and a work email on the domain of the business. Gmail is not accepted |
  | Check | The Microsoft pages give no time | Up to 3 to 5 business days with documents |
  | Price | Free | Free |

  The Pro version with a subscription (B-66) can count as business. Microsoft
  does not say how to move an app from an individual to a company account.
  If you start as an individual, a later company account can need a new
  listing, without the old ratings.
- [x] Test the silent install in Windows Sandbox or on a PC without
      BananaShot. Passed (the author, reported on 2026-12-28). Open PowerShell in the folder of the setup file:

  ```powershell
  $p = Start-Process .\BananaShot-win-Setup.exe -ArgumentList "--silent" -Wait -PassThru
  $p.ExitCode
  ```

  Correct result: no window opens, the exit code is 0, and BananaShot is in
  the Start menu. The app does not start by itself. Then start it, close it,
  and uninstall it in the Windows Settings.
- [ ] Make 4 to 6 screenshots of the app. Use PNG, 1366 × 768 or larger, for
      example 1920 × 1080. The same English screenshots are sufficient for
      all languages. Show only persons who agreed, and invented names.
  1. Points: a video with a scoreboard and the marked points.
  2. Detect: the review of the found points.
  3. Stats: the statistics and the momentum chart.
  4. Export: the settings and the queue.
  5. Colors & Transform: a corrected picture.

## 2. Make the account

1. Open `https://storedeveloper.microsoft.com`. Use only this address: other
   entry points can open the old flow, which can ask for a fee.
2. Click "Get started for free". Select the account type.
3. Sign in with the Microsoft account that will own the app. Use an account
   that you keep for a long time, and turn on two-step verification.
4. Do the identity check with your phone: the original ID and a selfie, in
   good light.
5. Fill in the profile. The publisher name shows in the Store. For an
   individual account, use `Dmitrii Litvin`, the name in the license.
6. Click "Go to Partner Center dashboard". If the page "Apps & Games" does
   not open, wait 5 minutes, then open `https://aka.ms/submitwindowsapp`.

If your country is not in the list, or the check fails, write to
`storesupport@service.microsoft.com`.

## 3. Reserve the name

1. Click "New product", then "EXE or MSI app".
2. Type `BananaShot`, and click "Check availability".
3. Click "Reserve product name". Microsoft keeps the name for 3 months. Do
   not reserve it a long time before the submission.

## 4. Fill in the submission

### Availability

| Field | Value |
|---|---|
| Markets | All possible markets |
| Discoverability | Available and discoverable in the Store |
| Pricing | Free |

### Properties

| Field | Value |
|---|---|
| Category | Photo + video |
| Secondary category | Sports |
| Accesses, collects, or transmits personal information | Yes (the feedback form can send an email address) |
| Privacy policy URL | `https://banana-shot-editor.app/privacy/` |
| Website | `https://banana-shot-editor.app/` |
| Support contact | `https://banana-shot-editor.app/contact/` |
| Phone and address | Leave empty, if the form permits it: the form says that customers use this information |
| Depends on non-Microsoft drivers or NT services | No |
| Tested for accessibility | No |
| Pen and ink | No |
| Generative AI features | No (the detection finds points; it does not make new content) |
| System requirements | Keyboard and mouse |

Notes for certification (the limit is 2,000 characters):

```text
BananaShot is a free desktop video editor for tennis and other racket sports. No account and no payment are necessary.

Silent install: BananaShot-win-Setup.exe --silent
The app installs for the current user, without administrator rights. It does not start after a silent install. Start it from the Start menu.

How to test:
1. Start BananaShot and create a new project with any MP4 video.
2. On the Points tab, mark the start of a point, then click the player who won it.
3. On the Export tab, export the points. The new MP4 file has a scoreboard.

Automatic detection finds the points of a match with machine learning models that run on the computer. It does not generate content.

Internet use: the app works offline. It checks for updates on GitHub. It sends anonymous usage statistics without a user ID or an install ID. The essential statistics are on by default. The user can turn them off in More > Privacy. The app never sends videos. A feedback report is sent only when the user clicks Send.

Updates: the app shows a notice, and the user starts the update. Each version works for 6 months after its build date. Then the app asks for an update.

FFmpeg, libmpv, ONNX Runtime, and a Java runtime are inside the installer. The installer downloads nothing.
```

### Age ratings

Answer the questions for a utility or productivity app. The correct answers
for BananaShot: no violence, no sexual content, no gambling, no purchases, no
location sharing, and no contact between users. The app does not publish the
content of the user. Read each question, because the texts can change.
Microsoft gives your publisher name and email address to the rating
organization (IARC).

### Packages

| Field | Value |
|---|---|
| Package URL | `https://banana-shot-editor.app/store/2.0.0/BananaShot-win-Setup.exe` |
| Architecture | x64 |
| App type | EXE |
| Installer parameters | `--silent` |
| Languages | en-us, es-es, es-419, ru-ru, pt-br, pt-pt, fr-fr, de-de, ja-jp, zh-cn, zh-tw |
| Installer return codes | "Installation successful": 0. Leave the others empty |

- Use the version of the newest release in the URL. The file behind the URL
  must not change.
- Partner Center refuses the GitHub address: "The package URL redirects to
  another URL" (2026-12-28). Thus the site Worker reads the file of the
  GitHub release and gives it with no redirect (`site/store-download.js`).
  A new release needs no upload and no new deploy.
- If the downloads become many, move the file to Cloudflare R2: the usual
  Cloudflare plans can limit many downloads of large files through a site.

### Store listings

Make one listing for each language. Start with English.

| Field | Value |
|---|---|
| Product name | BananaShot |
| Description, short description, product features, search terms, requirements | `listings/<language>.md` |
| What's new | Leave it empty for the first submission |
| Screenshots | Your screenshots. At least 1, 4 or more recommended |
| Store logos | The two files in `images/` |
| Copyright and trademark info | `© 2026 Dmitrii Litvin` |
| Developed by | `Dmitrii Litvin` |
| Applicable license terms | The complete text of the file `LICENSE` |

Fill in the other 10 languages with a CSV file:

1. Add the languages, fill in the English listing, and save it.
2. Click "Export listing".
3. Make the import folder. The number is the number of screenshots:

   ```bash
   node docs/marketing/microsoft-store/make-listings.mjs <export.csv> <import folder> 6
   ```

   The script stops when an English text in Partner Center is different from
   the text here. Then change the text in `make-listings.mjs` and its
   translations in `store-texts.json`.
4. Put the screenshots into `images/` of the folder: `screenshot-1.png`,
   `screenshot-2.png`, and so on.
5. Click "Import listing", and select the folder.

## 5. Submit

1. Click "Submit". The certification can take up to 3 business days.
2. If Microsoft refuses the app, read the report, correct the problem, and
   submit again. Do not replace the file of a release. A fix of the app needs
   a new version.
3. After the certification, install the app from the Store on a PC without
   BananaShot, and start it.
4. Add the Store link to the download page of the site.

## 6. Each new release

Do the Store step in `docs/release-checklist.md`, section 9.

For the texts:

1. Select the parts of the changelog for "What's new" in `WHATS_NEW` in
   `make-listings.mjs`. The limit is 1,500 characters in each language.
2. In the update submission, click "Export listing".
3. Make the import folder with `--write-english`. The script then replaces
   the English texts too, and prints the fields that change:

   ```bash
   node docs/marketing/microsoft-store/make-listings.mjs <export.csv> <import folder> 6 --write-english
   ```
4. Copy the screenshots into `images/` of the folder, and import it.

Notes from the update to 2.1.0:

- "Packages": change the version in the package URL, click "Save draft", then
  "Save all". Partner Center then loads the installer (about 1 minute).
- "Package validation" is optional. The page says 30 minutes, but the check
  was not finished after more than 45 minutes. The author decided to submit
  without its result ("Submit anyway").
- The pages that you do not change keep their values from the last version.

## Sources

- [Individual account](https://learn.microsoft.com/en-us/windows/apps/publish/whats-new-individual-developer)
- [Company account](https://learn.microsoft.com/en-us/windows/apps/publish/whats-new-company-developer)
- [Account types](https://learn.microsoft.com/en-us/windows/apps/publish/partner-center/partner-center-developer-account)
- [EXE submission](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msi/create-app-submission)
- [Package requirements](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msi/app-package-requirements)
- [Listing fields](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msi/add-and-edit-store-listing-info)
- [CSV import](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msi/import-and-export-store-listings)
- [Picture sizes](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/screenshots-and-images)
  (the page is for MSIX; the EXE pages give no sizes)
- [Velopack setup options](https://docs.velopack.io/reference/cli/content/setup-windows)
