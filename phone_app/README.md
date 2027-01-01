# Teleprompter app

What it does and why: [docs/adr](../docs/adr/README.md).

## Build

1. You need Gradle 9.6 or newer, JDK 21 and Android SDK 36.
2. Download what is too big for git:
   - `app/libs/sherpa-onnx-1.12.21.aar` from [sherpa-onnx-libs](https://huggingface.co/csukuangfj/sherpa-onnx-libs) (android/aar)
   - `app/src/release/assets/model/` with `encoder.int8.onnx`, `decoder.onnx`, `joiner.int8.onnx` and `tokens.txt` from [this model](https://huggingface.co/lorneluo/sherpa-onnx-x-asr-480ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05)

   `./get-speech-files.sh` gets all of them, about 210 MB, and checks them.
3. Make your own signing key, once. Keep both files safe: updates need the same key. Git ignores them. This refuses to replace a key or password that is already there:
   ```bash
   (set -C; umask 077; openssl rand -hex 24 > signing-key.password) &&
   keytool -genkeypair -keystore signing-key.jks -storepass:file signing-key.password -alias prompter -keyalg RSA -keysize 3072 -validity 10000 -dname CN=Teleprompter
   ```
4. `gradle assembleRelease`. The app is `app/build/outputs/apk/release/app-release.apk`. Without a key, it isn't signed and won't install.

## Release

Only the owner can do this, because it needs the owner's key. Raise `versionCode` and `versionName` in `app/build.gradle.kts` in a pull request first. Then, from a clean copy of `main`:

1. Run the tests, and build with the owner's key: `PROMPTER_KEY=<path to signing-key.jks> gradle testDebugUnitTest assembleRelease`.
2. Check with `apksigner verify --print-certs` that the certificate is the one in [docs/setup.md](../docs/setup.md), and try the app on a phone.
3. Name the file `teleprompter-<version>.apk` and make `teleprompter-<version>.apk.sha256` with `sha256sum`.
4. Publish a GitHub release with the tag `v<version>` and both files. Say in the notes which phones it was tried on.

`app/src/main/assets/LICENSES.txt` goes into the app with the licenses of everything inside. Update it when a library or the model changes.

## Test

`gradle testDebugUnitTest`. Some tests are skipped until you give them what they need:

| Test | Needs |
|---|---|
| `LinkTest`: phone and computer together | `RECEIVER=<full path to ../mcp>`, after `uv sync` there |
| `RealReadingTest`: what the listener heard in real readings | `private/readings/` with `script_en.txt`, `script_zh.txt`, `en_big.json`, `zh_big.json` |
| `ListenerTest`: real sound through the real model | The same scripts, `LISTEN_LIB` (sherpa-onnx's Linux x64 JNI libraries, 1.12.21) and `LISTEN_WAVS` (`en.pcm`, `zh.pcm`: 48 kHz, 16 bit, mono) |

Debug builds leave the model out. In an emulator, copy it to the app's `files/model` folder; `files/reading.pcm` then replaces the microphone for the listener.

## Files

| File | What it does |
|---|---|
| `Follow.kt` | Matches speech to the script, and the spoken commands |
| `Listener.kt` | Speech to text |
| `Recorder.kt` | Camera, microphone and video file |
| `Band.kt` | The script on screen |
| `Library.kt` | Scripts and their videos |
| `Link.kt` | The paired computer. The only file that uses the network |
| `Carry.kt` | Keeps a copy going while the app is off the screen, with its notification |
| `Scanner.kt` | Reads the pairing code |
| `Settings.kt` | Settings, and what the cameras can do |
| `MainActivity.kt` | Screens and the recording report |
