# Kura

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
