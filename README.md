# Xenith

Xenith is an Android focus and wellbeing app built around a simple **45 / 23 Rhythm**: a focused stretch followed by a longer reset. A small mascot appears over other apps when a rest begins, helping make the break part of the routine.

## Screenshots

| Home dashboard | Apps you can track |
| --- | --- |
| ![Xenith home dashboard with focus rhythm and daily stats](website/assets/screenshots/xenith-home.png) | ![Xenith app selection screen](website/assets/screenshots/xenith-apps.png) |
| Settings and timer pair | Social connections and consistency |
| ![Xenith settings with the Modify timer card](website/assets/screenshots/xenith-settings.png) | ![Xenith Social screen with community features](website/assets/screenshots/xenith-community.png) |

## What Xenith does

- Tracks usage for apps you select and shows daily screen time.
- Runs a configurable focus and rest cycle, with an overlay mascot during enforced breaks.
- Supports sleep windows, break history, a consistency score, and an emergency override.
- Lets signed-in users connect with a Xenith ID and share stats after accepting a connection.

## Download

[Download the Android APK](website/downloads/xenith-debug.apk)

This repository includes a directly installable **debug-signed APK** for testing. Android may ask you to allow installs from the browser or file manager. The debug build is not a Play Store release.

## Build the Android app

Open the repository in Android Studio and sync Gradle, or run:

```powershell
.\gradlew.bat :app:assembleDebug
```

The debug APK is created at `app/build/outputs/apk/debug/app-debug.apk`.

## Community backend

The Social tab uses the Xenith Supabase project. Database schema and row-level security migrations are in [`supabase/migrations`](supabase/migrations). Signed-in users can view their own stats; another user's stats become visible after a connection request is accepted.

## Website and Vercel

The static introduction site is in [`website`](website). The root [`vercel.json`](vercel.json) configures Vercel to serve that folder, so importing this repository in Vercel deploys the site without a framework build step.

## Project structure

- `app/` — native Android app (Kotlin and Jetpack Compose)
- `supabase/migrations/` — community tables, policies, and RPCs
- `website/` — static app introduction, screenshots, logo, and APK download
