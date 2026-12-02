# Social Web for Ghost (Android)

A native Android app for the social web of your Ghost site. Ghost 6 connects every site to the fediverse through ActivityPub: people on Mastodon, WordPress, other Ghost sites and the rest of the open social web can follow you, and you can follow them. This app lets you read, post and reply from your phone.

![Notes, Reader and Notifications in the app, signed in to the demo site Seaside Notes](docs/screenshots.png)

It's the Android sibling of [Social Web for Ghost on iOS](https://www.synapsmedia.com/tools/social-web-ios/) by Murat Çorlu of Synaps Media. Murat has no Android phone and Jannis Fedoruk-Betschki of Magic Pages has no iPhone, so they split the platforms between them.

The app is built by [Magic Pages](https://www.magicpages.co). It's an independent app, not made by or affiliated with the Ghost Foundation. Ghost is a trademark of the Ghost Foundation.

## What it does

- **Notes:** short posts from everyone you follow. Like, repost, quote and reply. The feed remembers where you were and shows a "new posts" button instead of jumping, and a "You're all caught up" line marks where the posts you've already seen begin. Hide reposts or posts with muted words. Link cards, images, video posters and quoted posts load a few posts ahead of your scroll, so they are in place when you get there; this waits for an unmetered network and Battery Saver being off.
- **Reader:** long-form articles from the publications you follow, in a reading view with audio and video. Pick the page colour (auto, sepia, light or dark), a sans or serif typeface and the text size, as in Ghost Admin's reader.
- **Explore:** find people and publications, or browse topics like News or Photography as posts or as people to follow. Choose which topics show and put them in your order in each site's settings, under Categories. **Neighbors**, the first tab, lists writers in your own topics that you don't follow yet, with their newest article, how often they write and whether their site recommends yours, and lets you follow them or recommend their site. It's for owners and administrators and hidden for other roles.
- **Posting:** notes and replies with up to four photos, each with its own alt text, from your site's own profile. Sites whose social web service doesn't take several images yet get one. Take a photo with the camera right in the composer. GIFs from KLIPY when your Ghost site has a KLIPY key, like its editor's GIF card. Share a link, text or photos from any other app to start one.
- **Promoting your articles:** select words in your own article and post them as a quote card with the link. "Remind me to share again" in an article's menu (tomorrow, in 3 days or in a week at 9:00) sends a notification that opens a new note about it, since fediverse timelines are chronological and one post at publish time is missed by most followers.
- **Your profile:** edit your name, username, bio, picture and cover image. Share any profile as a QR code, a link or a picture card.
- **Notifications:** likes, reposts, replies, mentions and new followers, grouped. The app checks for new ones in the background with WorkManager about every 15 minutes; there is no push server.
- **Translation** of notes and articles on the device, with Firefox's translation engine and language models.
- **Smart image cropping** (experimental, off by default): article covers, link previews and images in a grid are centered on faces, or on what stands out, instead of their middle. Faces come from Android's own face detector and everything else from a small contrast check, both on the device. Settings, Experimental.
- **Bluesky:** share your site on Bluesky through Bridgy Fed, like Ghost's own setting. Choose whether media marked as sensitive shows without a tap.
- **Several sites** in one app, plus member sign-in to read a site's members-only posts.
- **Moderation:** block accounts or whole servers, report posts and people.
- **Large screens:** on tablets, foldables and in landscape, a thread or profile opens next to the list.

The interface is translated into 24 languages.

## Requirements

- Android 10 (API 29) or newer.
- A Ghost 6 site with the social web turned on, and an **Owner** or **Administrator** account on it. That's Ghost's rule for the social web; Editors, Authors and Contributors can't sign in.

You sign in to your own site with your email and password (plus the code Ghost emails you), or with a Staff Access Token. There's no new account to create.

## Install

Get it on [Google Play](https://play.google.com/store/apps/details?id=co.magicpages.socialweb).

Or download the APK from the [latest GitHub release](https://github.com/magicpages/social-web-for-ghost-android/releases/latest) and open it on your phone. Android asks once to allow installs from your browser or file manager. The APK is signed with our own key, and its certificate's SHA-256 fingerprint is:

```
E0:3C:B9:24:16:0D:96:43:27:31:AE:44:79:8E:5D:5E:A5:D9:E9:FB:46:36:ED:8C:69:F0:4F:6F:77:88:E2:A0
```

Check it with [AppVerifier](https://github.com/soupslurpr/AppVerifier) or `apksigner verify --print-certs` before installing. After that, Android only accepts updates signed with the same key. Each release also carries a build attestation: `gh attestation verify social-web-for-ghost-<version>.apk -R magicpages/social-web-for-ghost-android` checks that GitHub Actions built the file from this repository and that nobody changed it since. Apps from Google Play and from GitHub are signed with different keys and can't update each other; to switch, uninstall the other one first.

Or build it yourself, see below.

## Build

You need JDK 17 or newer and the Android SDK with platform 37. Android Studio brings both.

There is one build for Google Play and F-Droid, with no Google code. Translation identifies the language with Android's own text classifier and translates with Bergamot, Firefox's translation engine, compiled to WebAssembly and run in a hidden system WebView (`data/translation/`). The app ships Firefox's JavaScript loader (`app/src/main/assets/translator/`, MPL-2.0); the engine (5 MB, pinned by its SHA-256) and the language models (about 20 to 40 MB a language) are downloaded from Mozilla, the same files Firefox uses, once the user taps Download on the first translation from or into a language.

```sh
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug     # build and install on the connected device
./gradlew :app:installDev       # the store build's speed: R8, not debuggable, no demo mode
```

Debug and dev builds install as `co.magicpages.socialweb.debug`, "Social Web (dev)", next to the store app: Play signs the store app with its own key, so a local build can't replace it. Both use the debug key, so either installs over the other and keeps its sign-ins. Debug builds are much slower than the store app; try performance on a dev build.

Checks:

```sh
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:lintDebug           # Android lint
```

A release bundle needs an upload key. [RELEASING.md](RELEASING.md) covers signing, versioning, the store listing and the baseline profile.

fedi.pub profile and note links open in the app as Android App Links. [docs/app-links.md](docs/app-links.md) covers the `assetlinks.json` fedi.pub serves, the key fingerprints it needs and how to test the links.

### Demo mode

The debug build has a demo mode that signs in to a made-up site, "Seaside Notes", and answers every request from built-in content. It needs no Ghost site and no network, never touches real accounts, and is how the screenshots are made.

```sh
adb shell am force-stop co.magicpages.socialweb.debug
adb shell am start -n co.magicpages.socialweb.debug/co.magicpages.socialweb.MainActivity --ez demo true
```

`--ez demo false` switches back. The release build doesn't contain demo mode.

## How it's put together

Kotlin, Jetpack Compose with Material 3, Navigation 3, Hilt, Ktor, kotlinx.serialization, Coil, Media3, Paging and WorkManager.

| Path | What's there |
|---|---|
| `app/src/main/kotlin/co/magicpages/socialweb/data/` | Clients for Ghost's social web API (`activitypub`), the Ghost Admin and members APIs (`ghost`, `member`), accounts, link previews, translation, settings |
| `app/src/main/kotlin/co/magicpages/socialweb/ui/` | One package per screen (`feed`, `thread`, `profile`, `notifications`, `article`, …) plus shared `components` and `theme` |
| `app/src/main/kotlin/co/magicpages/socialweb/background/` | Background notification checks and notification actions |
| `app/src/debug/` | Demo mode: made-up content and placeholder pictures |
| `app/src/main/assets/translator/` | The translation engine's page: Firefox's Bergamot loader and the app's bridge to it |
| `app/src/test/` | Unit tests |
| `baselineprofile/` | Records the baseline profile by driving demo mode |
| `fastlane/metadata/android/` | Store listing text, icon, feature graphic and screenshots |

Your account data goes to your Ghost site only: the social web API under `/.ghost/activitypub/` and the Admin API, with your session. Besides that, the app loads pictures and media from where they're hosted, fetches the pages behind links to show previews, sends what you type in the GIF search to KLIPY with your site's KLIPY key, and downloads the translation engine and language models from Mozilla when you agree to it on your first translation. The text you translate stays on the device. Sign-in sessions and tokens are encrypted with Tink, using a key held in the Android Keystore, and are excluded from backups. There's no analytics, crash reporting service or tracking.

## Contributing

Bug reports and pull requests are welcome. For anything bigger than a fix, open an issue first so we can agree on the approach.

- Run the unit tests and lint before you open a pull request.
- New user-facing text goes into `app/src/main/res/values/strings.xml`. Translations of existing strings are welcome too, in the matching `values-*` folder.
- Keep it free of third-party services: no analytics, ads or tracking SDKs.

Found a security problem? Please don't open a public issue; see [SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE) © Magic Pages and contributors.
