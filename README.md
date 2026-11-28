# Kura

An Android reader.

## Development

### Requirements

- Android Studio JBR 21 (JDK 21)
- Android SDK (API 35)
- `local.properties` with `sdk.dir` configured

### Build & Test

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleDebug testDebugUnitTest
./gradlew spotlessCheck
```

## License

See [LICENSE](LICENSE).
