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
- Minimum SDK is 23; target/compile SDK is 35.
- Keep UI strings in resources and maintain accessibility labels and touch targets.
- Verify changes with `./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache test lintDebug assembleDebug` when possible.

## Command tag: [apk]

Whenever the user includes the exact tag `[apk]` in a request, automatically build an installable debug APK after completing the requested changes:

```sh
./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache assembleDebug
```

The explicit project-cache location is required because this repository may live on a mounted volume that does not support Gradle's file-locking mechanism.

Then report whether the build succeeded and provide the absolute clickable path to:

`app/build/outputs/apk/debug/app-debug.apk`

If the build fails, diagnose and fix in-scope build errors before replying. Do not sign or publish a release APK unless explicitly requested.
