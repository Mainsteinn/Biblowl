# Security policy

## Supported versions

Only the [latest release](https://github.com/Mainsteinn/open-shelf/releases/latest) gets security fixes. Please update before reporting.

## Reporting a vulnerability

Please report security problems privately through [GitHub's private vulnerability reporting](https://github.com/Mainsteinn/open-shelf/security/advisories/new), not in a public issue.

Include the app version, your Android version, the book or file that shows the problem if you can share it, and the steps to reproduce it. You should get a first answer within a week. Once a fix is released, the advisory is published with credit to you, unless you'd rather stay anonymous.

## Scope

Biblowl opens files from anywhere, so reports are most useful about:

- a book page that runs a script, loads something from the internet or reaches the app's files,
- a PDF or DjVu file that escapes the isolated renderer process or crashes it in a way that affects the app,
- MOBI, AZW3, FB2, DOCX, RTF, CBR or CBZ files that the converters read out of bounds, unpack outside their folder or that exhaust memory or storage,
- OPDS catalogs or sync data that make the app write or open something it shouldn't,
- other apps reaching Biblowl's components or files,
- the release APK not matching this source or the signing key below.

Release APKs are signed with a key whose SHA-256 certificate fingerprint is
`15:54:01:9f:b4:19:1d:68:57:6c:29:4b:ba:b7:1e:65:78:94:ec:2a:6b:6e:75:49:06:25:d0:e9:39:53:53:62`.

Each release also carries a build provenance file (`.intoto.jsonl`) from GitHub Actions; `gh attestation verify Biblowl-X.Y.Z.apk --repo Mainsteinn/open-shelf` checks that the APK was built from this repository.
