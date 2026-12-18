Open Shelf 1.0.7 — security update

- DjVu engine updated to the latest DjVuLibre code, which fixes several memory-safety bugs that malformed files could trigger. The app's own DjVu bridge now checks page numbers and sizes, limits outline depth, and handles unusual text safely.
- Kindle (MOBI/AZW) conversion stops files that try to expand without end or that contain broken compression tables.
- Imports, downloads and conversions have size limits, so a hostile or broken file cannot fill the storage or memory.
- Links inside books only open web pages or e-mail, never other apps or local files.
- Synced data is checked before use: unexpected file names, formats or Drive ids are ignored, and uploads only go to Google's servers.
- Your library, notes and sign-in are excluded from cloud backups and device-to-device transfers, and unencrypted network traffic is turned off.

Requires Android 8.0 or later.
