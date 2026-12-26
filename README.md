<p align="center"><img src="docs/banner.webp" alt="Biblowl: a calm, private reader for every book you own"></p>

<p align="center">EPUB, PDF, DjVu, comics and more, with your notes and highlights kept safe.</p>

<p align="center">
  <b><a href="https://github.com/Mainsteinn/Biblowl/releases/latest">Download the APK</a></b> ·
  <a href="#getting-started">Getting started</a> ·
  <a href="#features">Features</a> ·
  <a href="#privacy">Privacy</a>
</p>

<p align="center">
  <a href="https://github.com/Mainsteinn/Biblowl/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/Mainsteinn/Biblowl?color=1F3A5F&label=release"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-1F3A5F">
  <img alt="12 formats" src="https://img.shields.io/badge/formats-12-2F5D62">
  <img alt="License GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-6B6152">
</p>

<p align="center">
  <img src="docs/screenshots/library.webp" width="260" alt="Library">
  <img src="docs/screenshots/library-dark.webp" width="260" alt="Library in dark mode">
</p>

## Features

| | |
|---|---|
| **Every popular format** | EPUB, PDF, DjVu, CBZ and CBR open directly. MOBI, AZW3, FB2, DOCX, RTF, TXT and HTML become clean EPUBs when added. |
| **Your shelf** | Covers for every book with reading progress, series, authors, collections, favorites and reading status. Select several books to edit them together. Grid or list. |
| **Reading your way** | Literata and other fonts, size, spacing, margins, justification, publisher styles, hyphenation. Light, sepia, dark and true black themes. Pages or scrolling, two pages on tablets and foldables. |
| **Notes that last** | Highlight, underline or strike in five colours, add notes and bookmarks, search the book, export everything to Markdown or text. |
| **Your language** | English, Turkish, German and French interface, following the device or chosen in settings. |
| **Comfort** | Volume-key and tap page turns, brightness on the left edge, blue light filter, auto-scroll, keep-screen-on. |
| **Listen** | Read aloud with the voices on your phone, speed control and a sleep timer. |
| **Look things up** | Dictionary and translation on selected text, and quote cards to share. |
| **Free books** | Browse and search Project Gutenberg, or add any OPDS catalog. |
| **Habits** | Daily reading time, streaks, pages turned and finished books. |
| **Everywhere you read** | Sign in with Google to keep books, covers, positions, notes, collections, settings and stats in step across devices. Watched folders add new books by themselves. |

## Screenshots

<p align="center">
  <img src="docs/screenshots/selection.webp" width="200" alt="Selecting several books">
  <img src="docs/screenshots/add-menu.webp" width="200" alt="Adding books">
  <img src="docs/screenshots/stats.webp" width="200" alt="Reading stats">
  <img src="docs/screenshots/settings.webp" width="200" alt="Settings">
  <img src="docs/screenshots/catalogs.webp" width="200" alt="Free book catalogs">
  <img src="docs/screenshots/whats-new.webp" width="200" alt="What's new in this version">
</p>

## Getting started

1. Download `Biblowl-X.Y.Z.apk` from the [latest release](https://github.com/Mainsteinn/Biblowl/releases/latest) and open it. Android asks once to allow installs from your browser or file manager.
2. Open Biblowl and tap **Add books**: pick files from your phone, watch a folder, or browse a free catalogue.
3. Tap a cover to read. Sync is optional: turn it on in Settings if you read on more than one device.

New versions install over the old one and keep your books, notes and settings. To hear about them, open this repository on GitHub and choose **Watch › Custom › Releases**. In the app, Settings › About › Check for updates opens the latest release; Biblowl never checks by itself.

With [Obtainium](https://github.com/ImranR98/Obtainium), add `https://github.com/Mainsteinn/Biblowl` as an app: it follows the GitHub releases and installs the same signed APK.

Coming from Open Shelf (the app's earlier name)? Biblowl installs as a separate app. Turn on sync in Biblowl to bring back your books, progress and notes, then uninstall Open Shelf.

<details>
<summary>Check the APK</summary>

Every release is signed with the same key. Its SHA-256 certificate fingerprint is:

```
15:54:01:9f:b4:19:1d:68:57:6c:29:4b:ba:b7:1e:65:78:94:ec:2a:6b:6e:75:49:06:25:d0:e9:39:53:53:62
```

Compare it with `apksigner verify --print-certs Biblowl-X.Y.Z.apk`, or with the certificate shown by an app such as AppVerifier.

</details>

<details>
<summary>Build from source</summary>

You need JDK 21, the Android SDK (platform 37.1) and NDK 28.2.

```
git clone https://github.com/Mainsteinn/Biblowl.git
cd Biblowl
./gradlew :app:assembleDebug
```

The APK is in `app/build/outputs/apk/debug/`. A release build without the signing key is signed with the debug key; Google sign-in only works in the official build. `./gradlew :app:testDebugUnitTest` runs the tests. See [CONTRIBUTING.md](CONTRIBUTING.md) for the fuzzers and screenshot tests.

</details>

## Security checks

<p>
  <a href="https://scorecard.dev/viewer/?uri=github.com/Mainsteinn/Biblowl"><img alt="OpenSSF Scorecard" src="https://api.scorecard.dev/projects/github.com/Mainsteinn/Biblowl/badge"></a>
  <a href="https://github.com/Mainsteinn/Biblowl/actions/workflows/lint.yml"><img alt="Lint" src="https://github.com/Mainsteinn/Biblowl/actions/workflows/lint.yml/badge.svg"></a>
  <a href="https://github.com/Mainsteinn/Biblowl/actions/workflows/fuzz.yml"><img alt="Fuzzing" src="https://github.com/Mainsteinn/Biblowl/actions/workflows/fuzz.yml/badge.svg"></a>
</p>

You don't have to take the APK on trust:

- **Built in the open.** Every release APK is built from this repository by [GitHub Actions](https://github.com/Mainsteinn/Biblowl/actions/workflows/android.yml), not on a personal computer. From the next release on, each also carries a signed build provenance attestation, also attached to the release as `Biblowl-X.Y.Z.intoto.jsonl`. `gh attestation verify Biblowl-X.Y.Z.apk -R Mainsteinn/Biblowl` proves which commit and workflow produced your file.
- **VirusTotal.** Each release APK is scanned by VirusTotal's antivirus engines after it is published and again every Monday. The result is added to the end of the release notes.
- **Hostile books.** Every converter and the page sanitizer are fuzzed with [Jazzer](https://github.com/CodeIntelligenceTesting/jazzer) each week and whenever one changes. Book pages cannot run scripts or reach the internet, and PDF and DjVu files are opened in an isolated process with no permissions. Whenever the reader or a converter changes, converted and hostile pages are loaded in Chromium to check that the page security policy blocks the book and not the reader.
- **Static analysis.** Android lint, with its security checks, and CodeQL for the workflows run on every change and once a week. The unit tests, a launch test on the oldest and newest Android, and a random-tap test run before every build.
- **OpenSSF Scorecard.** The repository's security practices (pinned dependencies, token permissions, signed commits and more) are scored every week; the badge links to the full report.
- **Same key every time.** The signing certificate fingerprint is listed under [Getting started](#getting-started).

Found a security problem? Please report it privately as described in [SECURITY.md](SECURITY.md).

## Privacy

Biblowl has no ads, analytics or accounts of its own, and it never sends a crash report by itself: after a crash it shows the report so you can copy it if you want to. Sync is optional; when it is on, your data goes only to your own Google Drive, in a folder the app creates and a hidden app area that no one else can read. The app can only see the files it created.

<details>
<summary>Technical details</summary>

- Kotlin and Jetpack Compose, Android 8.0+ (API 26), targets API 36.
- Rendering by the [Readium Kotlin Toolkit](https://github.com/readium/kotlin-toolkit) (EPUB, comics, read aloud, OPDS), [PDFium](https://pdfium.googlesource.com/pdfium/) and [DjVuLibre](https://djvu.sourceforge.net/). PDF and DjVu files are decoded in an isolated process with no permissions and no access to the app's data.
- Book pages cannot run scripts or load anything from the internet: scripts, event handlers, embedded frames and remote references are removed before a page is shown, and a strict content security policy backs that up.
- PDFium comes from the [pdfium-binaries](https://github.com/bblanchon/pdfium-binaries) builds of Chromium's sources; the build pins the archives by SHA-256, and every Gradle dependency is checked against `gradle/verification-metadata.xml`.
- Converters for MOBI/AZW3 (PalmDOC and HUFF/CDIC), FB2, DOCX, RTF, TXT and HTML are written in Kotlin; CBR is read with junrar.
- Sync uses only the `drive.file` and `drive.appdata` scopes. Each item merges by last change, so edits made offline on two devices both survive.
- Releases are built and signed by GitHub Actions from this repository.

</details>

## License

GPL-3.0-or-later. © 2026 Mainstein. Literata and Fraunces are under the SIL Open Font License; DjVuLibre is GPL-2.0-or-later; PDFium and the libraries it bundles are under the licenses in [docs/licenses/pdfium](docs/licenses/pdfium). Every licence is also in the app, under Settings › About › Licences, and in [docs/licenses](docs/licenses).
