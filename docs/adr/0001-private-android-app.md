# A private Android app for one person

While you film yourself, you can't see your face and the script on the same screen. This app films you, shows your own face, and scrolls the script to the line you are saying, in Chinese, English or both mixed.

It is a native Android app (Android 13 or newer, arm64) for its owner's own phone. It has no accounts, no ads and no running costs. Its name is **Teleprompter**.

## Considered options

- **A paid teleprompter app**: does the job, but costs more than the owner wants to pay.
- **A web page**: rejected. The browser gives less control over video quality, needs a large first download, and listened about three times slower in our test. Phone browsers also can't pass the page's own sound to their built-in speech recognition.

## Consequences

- The app is installed from a file, not from a store. Updates must be signed with the same key, or the old app has to be removed first. The key stays out of git.
- On a Samsung phone, Auto Blocker must be off during the install.
- iPhone and the Play Store are out of scope. Other people can build the app for their own phone (0015), but it is designed for one owner per phone.
