# CallEarth AI Guide

## Project identity

- This repository is an Android application named **CallEarth**.
- Canonical package, namespace, and application ID: `com.carrot28.callearth`.
- Keep both `namespace` and `applicationId` in `app/build.gradle.kts` set to `com.carrot28.callearth` for every build. Do not rename the Java package or publish/build the app under another ID unless the user explicitly requests a migration.
- Product scope: a worldwide phone directory and calling companion. The directory may contain phone numbers belonging to people in any country, so all phone numbers, names, scripts, country codes, and right-to-left text must be treated as international data.
- Never assume Vietnamese-only phone formats. Preserve leading `+`, country codes, Unicode names, and server-provided formatting.

## Product structure

- The primary tabs are `Phone directory`, `My Contacts`, `Call`, `History`, and `Menu`.
- The directory source is the JSON endpoint `https://admin.carrot28.com/api_CallEarth.php`, implemented at `/Volumes/htdocs/CarrotAdmin/api_CallEarth.php`.
- When the CallEarth contact/user response changes, update and verify both the Android client and the CarrotAdmin endpoint. Do not point the app back to the authenticated admin HTML page or hard-code usernames, passwords, cookies, API keys, or personal data.
- Keep the API split into `?action=list` and `?action=detail&id=<user_id>`. The list response must stay minimal (`id`, `name`, `phone`, and `country`) for fast directory loading. Detail may follow the current `users` schema, but the server and Android client must always remove any field whose name contains `password`.
- Keep `action=list` server-paginated with `page` and `limit`; CallEarth requests 30 users per page and appends the next page near the end of the list. Preserve `total`, `page`, `per_page`, and `has_more` in the response whenever this contract changes.
- Cache only successfully loaded detail responses on-device. A detail cache entry is fresh for 24 hours; opening an expired entry must refresh it from the API. Never let a failed or malformed response replace a valid cached entry.
- Use `ACTION_DIAL` by default so the user confirms calls in the system dialer. Do not switch to direct calling or request `CALL_PHONE` unless explicitly requested.
- Treat contact records and phone numbers as sensitive personal data: do not log, cache, or transmit them outside the configured source without an explicit requirement.

## Android conventions

- Keep the app buildable with the checked-in Gradle wrapper.
- Minimum SDK is 24; target/compile SDK is 36.
- Keep UI strings in resources and maintain accessibility labels and touch targets.
- Verify changes with `./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache test lintDebug assembleDebug` when possible.

## AdMob build configuration

- Use interstitial ads and optional rewarded ads. Do not add banners. Show interstitial ads only at natural breaks and limit their frequency. Never interrupt dialing, delay a call, or pass contact or call data to ad services.
- Count completed contact views on return to the list, including search. Require six views, two minutes after opening the activity and five minutes between full-screen ads before an interstitial. Do not count views during the reward.
- On Email, offer an optional rewarded ad for 30 minutes without interstitials. Persist the expiry across restarts. Open the composer on skip, dismissal or ad failure and go straight to email during the reward.
- Read the local, Git-ignored root file `admob_ads.txt` as key=value pairs. Preserve existing values. For CallEarth Android, use `ADMOB_APP_ID` (ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY) and `ADMOB_INTERSTITIAL_ID` (ca-app-pub-XXXXXXXXXXXXXXXX/YYYYYYYYYY). Never request account credentials or commit production IDs.
- Use a separate `ADMOB_REWARDED_ID` for rewarded ads. Leave rewarded ads disabled in release if blank. Explain the reward before the user opts in and grant it once per earned reward via `onUserEarnedReward`.
- Debug builds must work without the file and use Google's sample Android app ID and test units for interstitial and rewarded ads only. For ad-enabled release builds, validate the app and interstitial IDs plus the rewarded ID if supplied and report missing or invalid keys without printing values. Keep release validation separate from debug builds.
- Before requesting ads, handle applicable consent requirements and respect privacy choices. Keep the app usable when ads are unavailable.

## Command tag: [build]

When the user invokes `[build]` to request a build, automatically produce a signed release Android App Bundle after completing the requested changes. A mention while discussing or editing these instructions does not trigger a build.

1. Use the existing upload keystore `/Users/rot/.android/CallEarth/CallEarth.jks` with alias `kurotsmile`. Check that the key and signing credentials are available before changing the version. Use a secure local credential source or interactive password prompt. Never write passwords into project files, logs, or command arguments. If credentials are unavailable, ask the user to unlock the key locally. Never replace the key or use a debug key.
2. Increment `versionCode` in `app/build.gradle.kts` by exactly 1 once per build request. Keep `versionName` unchanged unless requested. Reuse the same code for retries of that request.
3. Run `./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache testReleaseUnitTest bundleRelease`. Fix in-scope build errors and retry.
4. In `app/build/outputs/bundle/release/`, sign `app-release.aab` using `jarsigner -keystore /Users/rot/.android/CallEarth/CallEarth.jks -sigalg SHA256withRSA -digestalg SHA-256 -signedjar CallEarth-<versionName>-<versionCode>-signed.aab app-release.aab kurotsmile`. Substitute the actual versions in the filename.
5. Verify the signed AAB with `jarsigner -verify` and `bundletool validate`. Check its signer against `/Users/rot/.android/CallEarth/kurotsmile-upload.pem`, its package, version code and production AdMob configuration. Report the old and new version codes, verification results and an absolute clickable link to the signed AAB. Do not upload or publish it without an explicit request.

## Command tag: [apk]

Whenever the user includes the exact tag `[apk]` in a request, automatically build an installable debug APK after completing the requested changes:

```sh
./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache assembleDebug
```

The explicit project-cache location is required because this repository may live on a mounted volume that does not support Gradle's file-locking mechanism.

Then report whether the build succeeded and provide the absolute clickable path to:

`app/build/outputs/apk/debug/app-debug.apk`

If the build fails, diagnose and fix in-scope build errors before replying. Do not sign or publish a release APK unless explicitly requested.
