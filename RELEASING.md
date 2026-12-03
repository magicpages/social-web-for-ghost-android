# Releasing Social Web to Google Play

Package: `co.magicpages.socialweb`. Releases are Android App Bundles (`.aab`) signed with an **upload key**; Google re-signs them with the app signing key it holds (Play App Signing).

## Where things live

| What | Where |
|---|---|
| Listing text, per language | `fastlane/metadata/android/<locale>/` (`title.txt` ≤30, `short_description.txt` ≤80, `full_description.txt` ≤4000, `changelogs/<versionCode>.txt` ≤500) |
| Icon (512×512) and feature graphic (1024×500) | `fastlane/metadata/android/en-US/images/` |
| Version | `versionCode`, `versionName` in `app/build.gradle.kts` |
| Signing config | `app/build.gradle.kts`, reading `keystore.properties` or `SOCIALWEB_*` environment variables |

The Play locale folders map to the app's languages: `in`→`id`, `nb`→`no-NO`, `pt`→`pt-PT`, `b+zh+Hans`→`zh-CN`, `b+zh+Hant`→`zh-TW`, the rest `xx-XX` (`de-DE`, `ja-JP`, …) or bare (`ar`, `uk`, `vi`).

The Play title is "Social Web for Ghost" (Turkish: "Ghost için Social Web", as on the App Store); the launcher label is "Social Web" (`app_name`).

English screenshots live in `fastlane/metadata/android/en-US/images/`: six phone shots (1080×1920, 9:16, inside Play's 2:1 limit) in `phoneScreenshots/` and two tablet shots (2560×1600) in `tenInchScreenshots/`. They were taken on an emulator signed in to a fake Ghost site, so no real account appears. Play falls back to them for other locales. Play only takes 16:9 or 9:16 tablet shots, so the 16:10 tablet shots aren't on the listing; tablet shots are optional.

To retake them offline, use the debug build's **demo mode**: the app signs in as "Seaside Notes", the made-up sample site of Magic Pages' feature pages, and every request is answered from made-up content (Notes, Reader, Explore, Notifications, threads, profiles, articles, link cards, image posts, and replying with a picture). Start it on a fresh emulator or device with:

```sh
adb shell am force-stop co.magicpages.socialweb.debug
adb shell am start -n co.magicpages.socialweb.debug/co.magicpages.socialweb.MainActivity --ez demo true
```

`--ez demo false` switches a running app back to the real accounts. The flag lasts as long as the process, and demo mode never touches real accounts. Pictures are placeholders in `app/src/debug/assets/demo/`, the content is in `app/src/debug/kotlin/co/magicpages/socialweb/demo/`. The store `release` build doesn't contain any of it; only the `nonMinifiedRelease` and `benchmarkRelease` variants of the [baseline profile](#baseline-profile) add it.

## Versioning

- `versionCode`: integer, must rise with every upload to Play. CI uploads use the commit count on `main` (`git rev-list --count HEAD`, passed as `SOCIALWEB_VERSION_CODE`); without that variable Gradle counts the commits itself, so a build of any commit (F-Droid's) gets the same code as CI's. Don't rewrite `main`'s history: a lower count means Play refuses the upload until the count passes the last one.
- `versionName`: shown to users (`0.1.0`, `1.0.0`, …), set in `app/build.gradle.kts`. Several internal builds share one; testers tell them apart by the versionCode in brackets.
- Release notes: CI writes the en-US "What's new" from the pushed commits' subject lines. For a release that should carry written notes (closed testing, production), add `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` in every locale (500 characters max) before promoting it.

## One-time setup

### 1. Create the upload keystore

Keep it outside the repo or in the repo root (`*.jks` and `keystore.properties` are git-ignored). Back it up somewhere safe; losing it means asking Google to reset the upload key.

```bash
keytool -genkeypair -v -storetype PKCS12 -keystore upload.jks \
  -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

Then create `keystore.properties` in the repo root:

```properties
storeFile=upload.jks
storePassword=…
keyAlias=upload
keyPassword=…
```

`storeFile` is relative to the repo root (an absolute path works too). `keyPassword` defaults to `storePassword`. Without this file the release build is simply unsigned.

For CI, set these environment variables instead (the file wins when both exist): `SOCIALWEB_KEYSTORE_FILE`, `SOCIALWEB_KEYSTORE_PASSWORD`, `SOCIALWEB_KEY_ALIAS`, `SOCIALWEB_KEY_PASSWORD`.

### 2. Create the app in Play Console

1. [Play Console](https://play.google.com/console) → **Create app**: name "Social Web for Ghost", default language English (United States), App, Free.
2. The first upload enrolls the app in **Play App Signing**: Google keeps the app signing key, you keep only the upload key. Accept the enrollment when prompted.
3. Fill in the listing (see [Store listing](#store-listing)) and the forms under **Policy and programs → App content** (see below).

Personal developer accounts created after November 2023 must run a closed test with at least 12 testers for 14 days before they can apply for production access. Organization accounts don't.

### 3. API access for fastlane and CI

Play Console no longer has an API access page; the service account is made in Google Cloud and invited to Play Console like a person:

1. [Google Cloud Console](https://console.cloud.google.com/), any project: enable the [Google Play Android Developer API](https://console.cloud.google.com/apis/library/androidpublisher.googleapis.com).
2. [Service accounts](https://console.cloud.google.com/iam-admin/serviceaccounts) → **Create service account** (no roles needed) → open it → **Keys → Add key → Create new key → JSON**. Save the file as `play-key.json` in the repo root (git-ignored) or outside the repo.
3. Play Console → **Users and permissions → Invite new users**: the service account's email (`client_email` in the key), with **Release apps to testing tracks** for this app. Listing uploads (text and images) also need **Manage store presence** as an *account* permission (the user's **Account permissions** tab); granted per app only, `edits:validate` answers 403 "The caller does not have permission".

### 4. Automatic internal releases

`.github/workflows/play-internal.yml` sends every push to `main` to the **internal testing** track, except pushes that only touch Markdown, `docs/` or `fastlane/metadata/`. It runs the unit tests and lint, builds the signed bundle, checks that it's signed and has no demo code, and uploads it with its R8 mapping file (so Play shows readable stack traces). Run it by hand from the Actions tab (**Run workflow**) to re-send the current `main`.

It needs these repository secrets. Set them from the repo root with the GitHub CLI; the values go straight from your files or prompt to GitHub:

```bash
gh secret set PLAY_SERVICE_ACCOUNT_JSON < play-key.json
base64 -w0 upload.jks | gh secret set SOCIALWEB_KEYSTORE_BASE64
gh secret set SOCIALWEB_KEYSTORE_PASSWORD     # prompts for the value
gh secret set SOCIALWEB_KEY_ALIAS             # "upload" if you followed step 1
gh secret set SOCIALWEB_KEY_PASSWORD          # only if it differs from the store password
```

Without them the workflow stops at its first step and names the missing ones.

## Baseline profile

A baseline profile tells ART which classes and methods to compile ahead of time, so the app starts and scrolls faster right after installation. The `:baselineprofile` module records it (`BaselineProfileGenerator`) by driving the app's demo mode: cold start, scroll Notes, open a thread and a profile, Reader with an article, Explore, Notifications. Because it runs on made-up content it needs no account and no network. The result is committed in `src/main`: `:app:bundleRelease` packs it into the Play bundle, F-Droid's build into the APK.

Regenerate it when the start-up path or the main screens change a lot, and before a release if it hasn't been done for a while:

1. Start one emulator or device, set to English (the journey finds tabs by their labels). Android 13+ on a non-rooted device works; an emulator image with Google APIs, API 33 or later, is the simplest.
2. Run:

   ```bash
   ./gradlew :app:generateBaselineProfile
   ```

   It builds `nonMinifiedRelease`, runs the generator on the connected device (several cold starts until the profile stops changing) and merges the result into the app.
3. Commit `app/src/main/generated/baselineProfiles/baseline-prof.txt` and `startup-prof.txt`. `startup-prof.txt` is the part for the first launch only; R8 uses it to put the start-up classes together in the primary dex.

Compare cold start with and without the profile (the profile must be generated first):

```bash
./gradlew :baselineprofile:connectedPlayBenchmarkReleaseAndroidTest
```

`StartupBenchmarks` runs 10 cold starts each with `CompilationMode.None()` and with the profile compiled in, on the `benchmarkRelease` variant (R8, profileable, signed with the debug key). Read `timeToInitialDisplayMs` of the two tests in the console output or in the JSON files under `baselineprofile/build/outputs/connected_android_test_additional_output/`. Emulator numbers are only good for comparing the two runs with each other; the build suppresses Macrobenchmark's emulator error for that reason.

Why the profiled variants contain demo code: `nonMinifiedRelease` and `benchmarkRelease` are created by the Baseline Profile plugin as copies of `release`, so without it they would start at the login screen. `app/build.gradle.kts` therefore adds `src/debug`'s Kotlin, assets and manifest to those two variants. The real `release`, and so the bundle, is untouched. Rules for `co.magicpages.socialweb.demo` classes do end up in `baseline-prof.txt` and `startup-prof.txt` (the plugin's `filter { exclude(...) }` didn't remove them with 1.5.0); ART and R8 ignore rules for classes the build doesn't have. To check a release build is clean, build it and search for the package: `grep -c 'socialweb.demo' app/build/outputs/mapping/release/mapping.txt` must print `0`.

## Each release

Internal testing needs nothing: [CI](#4-automatic-internal-releases) uploads every push to `main`. For a closed-testing or production release:

1. Raise `versionName` in `app/build.gradle.kts` if users should see a new version, and push. If the screens or the start-up path changed a lot, [regenerate the baseline profile](#baseline-profile) first.
2. Once CI has uploaded the build, add `changelogs/<versionCode>.txt` in every locale and push them; they don't trigger a build. Then upload them to the release with `fastlane supply --json_key play-key.json --package_name co.magicpages.socialweb --track internal --version_code <versionCode> --skip_upload_aab --skip_upload_apk --skip_upload_metadata --skip_upload_images --skip_upload_screenshots --metadata_path fastlane/metadata/android`, or paste them in the Console.
3. Promote the release to Closed testing, then Production, from the internal track's **Promote release** menu.
4. Testers: Testing → Internal testing → Testers → create an email list, then share the opt-in link. Internal testing has no review and is live within minutes (up to 100 testers).

To upload by hand instead (no CI), set `SOCIALWEB_VERSION_CODE` above Play's latest versionCode and build the signed bundle:

```bash
SOCIALWEB_VERSION_CODE=… ./gradlew :app:bundleRelease
```

Output: `app/build/outputs/bundle/release/app-release.aab`. If it says it is unsigned, `keystore.properties` or the environment variables weren't found. Upload it, either way:

- **Console:** Testing → Internal testing → Create new release → upload the `.aab` → Save → Review → Start rollout.
- **fastlane supply** (install with `gem install fastlane`):

  ```bash
  fastlane supply --json_key play-key.json --package_name co.magicpages.socialweb \
    --aab app/build/outputs/bundle/release/app-release.aab --track internal \
    --metadata_path fastlane/metadata/android
  ```

  Add `--release_status draft` while the app has no finished listing (Play refuses to publish a release for an incomplete app).

### Store listing

Push the text and graphics without a build:

```bash
fastlane supply --json_key play-key.json --package_name co.magicpages.socialweb \
  --skip_upload_aab --skip_upload_apk --skip_upload_changelogs \
  --metadata_path fastlane/metadata/android
```

Without fastlane, paste each locale's files into Grow → **Store presence → Main store listing** (add languages under Manage translations), and upload the icon, feature graphic and screenshots there.

Also set in the Console: the privacy policy URL `https://www.magicpages.co/legal/privacy/android/`, support email, category (Social), and the contact website `https://www.magicpages.co/features/android-app/`. The policy is the Ghost page `privacy-android` on magicpages.co; the theme's `routes.yaml` (repo `magicpages/theme-magicpages-co`) serves it at that address. The app's About screen opens the same URL from the constant `PrivacyPolicyUrl` in `app/src/main/kotlin/co/magicpages/socialweb/ui/about/AboutScreen.kt`; keep the two identical, and update the page when the app starts handling data differently (the [Data safety](#data-safety) notes below list what it does). The licenses list on the About screen is generated at build time by the AboutLibraries Gradle plugin (`res/raw/aboutlibraries.json` in the build output), so it needs no upkeep.

## Reviewer access

Play reviewers need to get past sign-in. In **App content → App access** choose "All or some functionality is restricted" and give a throwaway Ghost 6 test site with the social web on. Don't use a personal site, and don't use email sign-in: it sends a 6-digit code to the inbox. The current entry uses `https://demo-activitypub.mymagic.page` ("Seaside Notes") as the username and a Staff Access Token of its "Demo" Administrator as the password, with instructions for signing in with a Staff Access Token.

## Forms under App content

### Data safety

What the app really does (checked in code):

- **Network:** only HTTPS (`cleartextTrafficPermitted="false"`). It talks to the Ghost site the user signs in to (Admin API, ActivityPub endpoints, members Portal in a web view) and to fediverse servers the user's site federates with (profiles, posts, images, videos, server rules). There is no developer backend.
- **Credentials:** email and password go only to the user's own Ghost site, to open a session; the password is not stored. The session cookie or Staff Access Token is stored encrypted (Tink AES-GCM, key in the Android Keystore) in app-private storage. Backup and device transfer are excluded (`allowBackup=false`, `data_extraction_rules.xml`).
- **No analytics, crash reporting, ads or advertising ID.** Translation runs on the device with Firefox's engine and language models, which are downloaded from Mozilla's CDN (`firefox-settings-attachments.cdn.mozilla.net`, catalog from `firefox.settings.services.mozilla.com`) once the user taps Download; the text never leaves the device. No SDK sends app data anywhere.
- **Permissions:** `INTERNET`, `ACCESS_NETWORK_STATE` (tells metered from unmetered networks, so Data Saver loads smaller images and nothing is loaded ahead of the scroll there; it reads no network details), `POST_NOTIFICATIONS` (background checks for new notifications, user-controlled). Photos are picked with the system photo picker, so there is no media permission.
- **User reports** are written as an email to `reports@magicpages.co` (and, if the user opts in, the server's moderators) that the user sends from their own mail app; nothing is sent in the background.

Answers:

| Question | Answer |
|---|---|
| Does your app collect or share any required user data types? | Yes. Transmitting data to any server counts as collecting, even the user's own site. Declare the types below. |
| Is all of the user data collected by your app encrypted in transit? | Yes |
| Do you provide a way for users to request that their data is deleted? | No: the app has no developer-held accounts. Signing out removes the stored session from the device; data on the Ghost site and on other servers is managed there. |
| **Personal info → Name** (profile edit) | Collected, not shared. Purpose: App functionality. Optional: yes. |
| **Personal info → Email address** | Collected, not shared. Purpose: App functionality, Account management. Optional: no (sign-in needs it, unless the user signs in with a Staff Access Token). |
| **Personal info → User IDs** (fediverse handle) | Collected, not shared. Purpose: App functionality. |
| **Photos and videos → Photos** | Collected, not shared. Purpose: App functionality. Optional: yes (images attached to notes, avatar and banner). No videos: the pickers are image-only. |
| **Messages → Other in-app messages** (notes, replies) | Collected, not shared. Purpose: App functionality. |
| **App activity → In-app search history** (Explore search) | Collected, not shared. Purpose: App functionality. Optional: yes. |
| **App activity → Other user-generated content** (profile bio) | Collected, not shared. Purpose: App functionality. Optional: yes. |
| **App activity → Other actions** (likes, reposts, follows, blocks, reports) | Collected, not shared. Purpose: App functionality. |
| Location, contacts, financial info, health, web history, app info and performance, device or other IDs | Not collected |
| Account creation | "My app does not allow users to create an account", then **Yes** to logging in with accounts from outside the app, type "Out of app identification". |

"Not shared": data goes to servers the user chose, for actions the user took, and never to third parties on the developer's behalf. Re-check the answers if an SDK that talks to the network is added.

### Other forms

- **Privacy policy:** the URL set in the listing.
- **Ads:** No ads.
- **App access:** see Reviewer access.
- **Account creation:** the app doesn't create accounts (it signs in to an existing Ghost site), so no account-deletion URL is needed.
- **Target audience:** 18 and over, since users can encounter any fediverse content. Not designed for children.
- **Content rating (IARC questionnaire):** category *Social*, type *Social*. **Yes** to blocking and to reporting. **No** to dating, to "permits the public sharing of nudity", to "permits the public sharing of real-world, graphic violence outside of a newsworthy context", to sharing the user's location, digital purchases, chat moderation and invited-friends-only. These match the Mastodon app, Moshidon, Tusky, Pachli and Bluesky, which all show only "Users Interact". The first questionnaire (November 2026) answered Yes to nudity and violence, which gave PEGI 18 "Extreme Violence". Calculated result: ESRB Teen, PEGI Parental Guidance, USK 12+, ClassInd 12+, IARC 12+, all with "Users Interact". Rating authorities can still raise this: the other fediverse apps show USK 18+ and ESRB Mature 17+.
- **Child safety standards** (required for the Social category): the published standards page is `https://www.magicpages.co/child-safety-android/`, contact jannis@magicpages.co, and both terms ticked (in-app reporting, compliance with child safety laws).
- **User-generated content policy:** the app meets it with in-app **Report** (posts and accounts), **Block** (accounts and whole servers) and a blocked list in Settings. Mention these if Play asks.
- **Government apps, financial features, health, news, COVID, advertising ID, exact alarms, foreground services:** none apply. **Trader status:** a trader (Magic Pages e.U.).
- **Data safety, privacy and content rating** must all be complete before a release can be sent for review.

## F-Droid

F-Droid builds the same `release` build as Play from source and signs it with its own key, so the F-Droid and Play apps can't update each other: switching means uninstalling first. There is one build for both stores, with no Google code. Translation identifies a text's language with Android's text classifier (`TextClassificationManager`) and translates with Bergamot, Firefox's WebAssembly translation engine, in a hidden system WebView. The repo holds only Firefox's JavaScript loader for it (`app/src/main/assets/translator/bergamot-translator.js`, MPL-2.0, glue release v0.6.0); the engine binary and the language models are downloaded from Mozilla at runtime, and only after the user taps Download, which is F-Droid's rule for downloading executable code.

F-Droid reads the listing (`fastlane/metadata/android/`), including `changelogs/<versionCode>.txt`, from this repo.

The recipe is `metadata/co.magicpages.socialweb.yml` in [fdroiddata](https://gitlab.com/fdroid/fdroiddata), submitted in [merge request !58352](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/58352) from the fork `betschki/fdroiddata` (branch `co.magicpages.socialweb`). It builds in `subdir: app` at a full commit hash, with the `NonFreeNet` anti-feature for KLIPY's GIF search. Its first build, `v1.0.0+24`, predates the single build and still names the old F-Droid flavor (`gradle: [foss]`); builds from the commit "Build one app for every store" on need `gradle: [yes]`. The daily update check copies the last build entry, so change `gradle:` to `[yes]` in the recipe (a follow-up merge request) before the first release tag after that commit. The fork's pipeline needs GitLab identity verification, which F-Droid asks contributors not to do; their maintainers run it on the merge request.

The versionCode isn't written in the source (it's the commit count), so release tags carry it: `scripts/tag-release.sh [commit]` tags a commit as `v<versionName>+<versionCode>` (versionName from `app/build.gradle.kts`, versionCode = `git rev-list --count`), then `git push origin <tag>`. F-Droid's recipe reads those tags (`UpdateCheckMode: Tags ^v[\d.]+\+\d+$`, `UpdateCheckData: '|\+(\d+)||v([\d.]+)\+'`, `AutoUpdateMode: Version`), and its daily update check adds the build entry and builds the tag on its own. A tag whose number doesn't match the commit count fails F-Droid's versionCode check, so always tag with the script. Only Play-released commits need a tag; the first is `v1.0.0+24` (`d2a9317`). To check a recipe change locally: put the recipe in `metadata/` of an empty git repo with an empty `config.yml` and run `fdroid checkupdates --auto --allow-dirty co.magicpages.socialweb` (`nix shell nixpkgs#fdroidserver`).

## GitHub releases

For people who install without an app store, each release tag also becomes a [GitHub release](https://github.com/magicpages/social-web-for-ghost-android/releases) with a signed APK (`social-web-for-ghost-<versionName>.apk`) and its SHA-256 checksum. `.github/workflows/github-release.yml` runs on every pushed `v*` tag, so tagging a release with `scripts/tag-release.sh` and pushing the tag makes both the F-Droid build and the GitHub release. It checks that the tag's versionCode is the commit count and its versionName is the one in `app/build.gradle.kts`, builds `:app:assembleRelease`, fails if the APK isn't signed with the certificate below or contains demo code, attests the APK's build provenance, and publishes the release with the en-US changelog for that versionCode and instructions for checking the APK. A tag pushed before the workflow existed (`v1.1.0+57` and older) needs a manual run from `main`: Actions → **GitHub release** → **Run workflow**, with the tag.

The APK is signed with its own key, not the Play upload key, so a leak of one doesn't touch the other. Like the Play and F-Droid builds, it can't update an app installed from another source.

| | |
|---|---|
| Keystore | `github-release.jks` (PKCS12, alias `github-release`, RSA 4096, valid until 2059), made on 27 November 2026. Back it up with its password in the password manager; losing it means people have to reinstall to get updates. |
| Certificate SHA-256 | `E0:3C:B9:24:16:0D:96:43:27:31:AE:44:79:8E:5D:5E:A5:D9:E9:FB:46:36:ED:8C:69:F0:4F:6F:77:88:E2:A0`. The workflow pins it (`CERT_SHA256`) and the README publishes it. |
| Repository secrets | `SOCIALWEB_GITHUB_KEYSTORE_BASE64` (`base64 -w0 github-release.jks`), `SOCIALWEB_GITHUB_KEYSTORE_PASSWORD` (store and key password are the same) |

Android's developer verification blocks unregistered apps from any install source on certified devices, rolling out worldwide from January 2027. The package is registered through Play, and this certificate was added to `co.magicpages.socialweb` in Play Console → **Android developer verification** on 27 November 2026 (status "In review" then); without it, people installing the GitHub APK would have to go through Android's "advanced flow". F-Droid's key needs the same once F-Droid publishes the app (Google's [guide for open-source repositories](https://developer.android.com/developer-verification/guides/open-source-app-registration)).
