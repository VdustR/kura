# Kura

<img src="app/src/main/res/drawable-nodpi/fox.webp" width="128" height="128" alt="Kura’s painted fox and ginkgo leaf app icon">

Kura is an Android image reader with multi-site feeds, a fullscreen viewer, and an app-private offline vault.

## Development

### Requirements

- Android Studio JBR 21 (JDK 21)
- Android SDK (API 35)
- `local.properties` with `sdk.dir` configured

### Build & Test

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew spotlessCheck lintDebug assembleDebug test
```

Run the commands from the repository root. The `test` task includes Android unit tests and the JVM tests for source adapters.

Android Lint writes a report for each Android module under its `build/reports/lint-results-debug.html`. Pull requests run the same checks on Linux with JDK 21.

## License

See [LICENSE](LICENSE).

## Verification and releases

Pull requests run Spotless and verify changed source modules and their downstream consumers. Changes outside module source trees run the full suite. Each release runs all tests, Android Lint, and both build variants.

To publish a release, raise both the semantic version and Android version code in `version.properties` and merge to `main`. The release workflow can also be dispatched on `main` to retry. A separate signing job validates the APK package and version, signs with the release environment credentials, checks the pinned certificate, and publishes the APK and its SHA-256 checksum to GitHub Releases. Existing published assets must match on retry.
