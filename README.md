<p align="center"><img src="docs/logo.svg" width="96" alt="Open Shelf logo"></p>

<h1 align="center">Open Shelf</h1>

<p align="center">A calm, private reader for every book you own.<br>EPUB, PDF, DjVu, comics and more, with your notes on every device.</p>

<p align="center">
  <b><a href="https://github.com/Mainsteinn/open-shelf/releases/latest">Download the APK</a></b> ·
  <a href="#features">Features</a> ·
  <a href="#privacy">Privacy</a>
</p>

<p align="center">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-1F3A5F">
  <img alt="Formats" src="https://img.shields.io/badge/formats-12-2F5D62">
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
| **Your language** | English and Turkish interface, following the device or chosen in settings. |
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
</p>

## Privacy

Open Shelf has no ads, analytics or accounts of its own. Sync is optional; when it is on, your data goes only to your own Google Drive, in a folder the app creates and a hidden app area that no one else can read. The app can only see the files it created.

<details>
<summary>Technical details</summary>

- Kotlin and Jetpack Compose, Android 8.0+ (API 26), targets API 36.
- Rendering by the [Readium Kotlin Toolkit](https://github.com/readium/kotlin-toolkit) (EPUB, comics, read aloud, OPDS), [PDFium](https://pdfium.googlesource.com/pdfium/) and [DjVuLibre](https://djvu.sourceforge.net/). PDF and DjVu files are decoded in an isolated process with no permissions and no access to the app's data.
- Book pages cannot run scripts or load anything from the internet: scripts, event handlers, embedded frames and remote references are removed before a page is shown, and a strict content security policy backs that up.
- PDFium comes from the [pdfium-binaries](https://github.com/bblanchon/pdfium-binaries) builds of Chromium's sources; the build pins the archives by SHA-256, and every Gradle dependency is checked against `gradle/verification-metadata.xml`.
- Converters for MOBI/AZW3 (PalmDOC and HUFF/CDIC), FB2, DOCX, RTF, TXT and HTML are written in Kotlin; CBR is read with junrar.
- Sync uses only the `drive.file` and `drive.appdata` scopes. Each item merges by last change, so edits made offline on two devices both survive.
- Releases are built and signed by GitHub Actions from this repository.

Build it yourself with `./gradlew assembleRelease` (Android SDK and NDK required).
</details>

## License

GPL-3.0-or-later. © 2026 Mainstein. Literata and Fraunces are under the SIL Open Font License; DjVuLibre is GPL-2.0-or-later; PDFium and the libraries it bundles are under the licenses in [docs/licenses/pdfium](docs/licenses/pdfium).
