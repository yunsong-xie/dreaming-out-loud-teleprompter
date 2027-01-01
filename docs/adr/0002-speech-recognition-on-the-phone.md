# Speech recognition on the phone, from one microphone stream

The app opens the microphone once and uses the sound twice: for the video, and for its own speech recognition. Android lets [only one ordinary app hear the microphone at a time](https://developer.android.com/media/platform/sharing-audio-input), so an app that records and also calls the phone's speech service risks losing one of them.

The listener is [X-ASR](https://huggingface.co/GilgameshWind/X-ASR-zh-en), an open Chinese and English model of about 170 MB inside the app, run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). One listener handles Chinese, English, and English words inside Chinese.

## Consequences

- Following works without internet and costs nothing.
- The app file is about 200 MB. The model and the library are too big for git and are downloaded for a build (see `phone_app/README.md`).
- If a phone is too slow for the model, the fallback is a smaller one, then scrolling while the person talks.
