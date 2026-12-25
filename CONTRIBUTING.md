# Contributing

Thanks for helping Biblowl. Bug reports, book reports and pull requests are all welcome.

## Reporting problems

- **Bugs and ideas:** open an [issue](https://github.com/Mainsteinn/open-shelf/issues/new/choose). Include the app version, your Android version and the steps that show the problem.
- **A book that doesn't open or looks wrong:** use the **Book report** template. Say which format it is and, if you can, where the book can be downloaded.
- **Security problems:** please don't open a public issue. Follow [SECURITY.md](SECURITY.md).

## Pull requests

1. Fork the repository and create a branch from `main`.
2. Build and test with JDK 21 and the Android SDK and NDK: `./gradlew :app:testDebugUnitTest :app:lintRelease`. Both must pass with no lint errors.
3. **Tests are required.** Every new feature or bug fix comes with unit tests in `app/src/test/` that fail without the change. A change to a converter, the page sanitizer or the native renderers also needs a test with a broken or hostile file.
4. If the screens change, refresh the screenshots with `./gradlew :app:recordRoborazziDebug --tests '*ScreenshotTest*'`, and let `./gradlew :app:testDebugUnitTest --tests '*MonkeyTest' -Pmonkey=1` tap around at random for a minute. Another number is another way through the app.
5. A change to a converter or the sanitizer: run `./gradlew :app:testDebugUnitTest --tests '*JazzerFuzzTest*' -PfuzzSeconds=300` too. A change to the reader, the sanitizer or a converter must also pass the browser check, which loads the pages in Chromium: see the steps at the top of `.github/scripts/reader-check.js`. CI runs it on every such change.
6. A new or updated library needs its checksums: `./gradlew --write-verification-metadata sha256 --refresh-dependencies testDebugUnitTest assembleRelease`, then review the changes to `gradle/verification-metadata.xml`. New dependencies must be free software.
7. Keep the style of the surrounding code: Kotlin, Jetpack Compose, no new permissions, no trackers. Book pages must stay unable to run scripts or reach the internet.
8. User-facing text goes in `Strings.kt` in English and Turkish. A new version needs an entry at the top of `WhatsNew.releases`, `docs/release-notes.md` and `fastlane/metadata/android/<lang>/changelogs/<versionCode>.txt` (at most 500 characters); `NoticesTest` checks all three. A new bundled library or font needs its licence in `docs/licenses/` so it appears under Settings › About › Licences.
9. Describe what changed and why in the pull request. Commits on `main` must be signed.

Every pull request runs the build, the unit tests and Android lint, and a maintainer reviews it before it is merged. The fuzzer runs on `main` after any converter change and every week.

## Code of conduct

Be kind and constructive. Harassment or personal attacks are not accepted in issues or pull requests.

## License

By contributing you agree that your contribution is licensed under GPL-3.0-or-later, the license of this project.
