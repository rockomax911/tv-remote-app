# TV Remote

A simple remote for Android TVs and Google TVs on the same Wi-Fi, in English and Marathi. Made for people who don't want to learn an app: it is always just the remote.

**[Download the app](https://github.com/rockomax911/tv-remote-app/releases/latest/download/tv-remote.apk)** (Android 8 or newer). Open the file on your phone and allow the install. After that, the app tells you when there is a new version.

- Finds the TV by itself; you type the code it shows once.
- Turns the TV off and on. A TV that shuts down completely needs "Wake on LAN" turned on in its network settings.
- Speak or type to search YouTube, in Marathi or English.
- Plays YouTube links and saved videos shared from the phone.
- Remembers several TVs, for more than one home.

## Building it

The app is in `native`: Kotlin and Compose, with Google's TV remote protocol in `GoogleRemote.java`. It needs the Android SDK, JDK 17 or newer and Gradle 9.9.

```
cd native
gradle testDebugUnitTest assembleRelease
```

Without the signing key, which isn't here, the release APK comes out unsigned and won't install over the published app. `publish.sh` puts a new version where phones find it.

The typeface is [Atkinson Hyperlegible](https://www.brailleinstitute.org/freefont/) by the Braille Institute, under the SIL Open Font License. YouTube and Netflix are trademarks of their owners; this app is not connected to them.
