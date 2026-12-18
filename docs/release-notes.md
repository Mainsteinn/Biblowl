Open Shelf 1.0.8 — security hardening

- New PDF engine: PDFium from Chromium 161 (build 8206) replaces the older PDF library, which dated from 2023 and lacked many security fixes. The build downloads it from a fixed release and checks its SHA-256 checksum, and the third-party jitpack repository is no longer used.
- PDF and DjVu files are now decoded in an isolated sandbox process that has no permissions, no internet and no access to your library or settings. If a broken or hostile file crashes the decoder, the app keeps running and shows the page as blank.
- Search now works in PDF books.
- Book pages can no longer run scripts or load anything from the internet. Scripts, event handlers, embedded frames and plugins, remote images, fonts and stylesheets are removed before a page is shown, and a strict content security policy blocks anything that slips through. Book pages also cannot read other files on the device.
- The book opener never goes online, and only EPUB and comic archives are accepted by it.
- Every build dependency is now verified against recorded SHA-256 checksums, and the release workflow runs with read-only access except for the final publishing step.

Requires Android 8.0 or later.
