# Revisal for Android

The Android version of Revisal, with the same parts, rules, prompts, providers and data as the iPhone app in [`../ios`](../ios): المنهج (questions written by the student's own linked AI provider), and the التحصيلي and القدرات banks from the repository's [`../bank`](../bank) folder, copied into the app's assets at build time. Kotlin and Jetpack Compose, PdfBox-Android to read a book's pages, `minSdk 26`, `targetSdk 36`. Keys are encrypted with a key in the Android Keystore. The data folder and its backup zip have the same layout as the iPhone app's.

Build a debug APK with `./gradlew assembleDebug` (JDK 17). The release APK is signed with the author's key, which is not in the repository. GitHub Actions builds it and runs its UI tests in an emulator on every push.
