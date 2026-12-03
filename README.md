# LabKit Express Android

LabKit Express is a native Android app for borrowing campus electronics and lab equipment. The Android app is written in Kotlin with native Android views; it does not load or bundle a website.

## Open in Android Studio

1. Install Android Studio 2026.1.4 or newer, Android SDK platform 37.2, and JDK 21.
2. In Android Studio choose **Open** and select the `android/` folder.
3. Wait for Gradle sync to finish.
4. Press **Run** to use an emulator or connected Android phone. To make an APK choose **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

The APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`. The GitHub Actions workflow builds the same native app and uploads the APK as `labkit-express-kotlin-debug-apk`.

## Supabase setup

The Supabase project URL and publishable key are in `android/app/src/main/java/com/labkitexpress/app/SupabaseClient.kt`. The publishable key is intended for client apps; no service-role key is included. Keep row level security enabled and never add a service-role key to the Android project.

The schema is in `supabase/migrations/202612020001_labkit_core.sql`; the optional demo equipment catalogue is in `supabase/seed.sql`. Apply the migration to the Supabase project before using the app.

For sign-up confirmation and password reset to return to the app, add this exact URL under **Supabase Dashboard → Authentication → URL Configuration → Redirect URLs**:

```text
labkitexpress://auth-callback
```

Email confirmation is enabled on the current Supabase project. After signing up, open the confirmation email on the Android device, then sign in. The sign-in screen has a **Resend confirmation email** action. The app also supports password reset and returns to the new-password screen through the same app link.

Public sign-up always creates a student role. To enable a trusted staff account, first create it, then promote it from the Supabase SQL editor:

```sql
update public.profiles set role = 'admin' where email = 'staff@your-campus.edu';
```

## App features

- Browse and search the live equipment catalogue, with category filtering and item specifications.
- Sign up, confirm email, sign in, resend confirmation, reset password, and sign out.
- Submit dated equipment requests and review or cancel pending requests.
- Admin screens for reviewing requests, issuing equipment, recording returns, and adding inventory.
- Rental approvals and stock checks run through database RPCs protected by Supabase policies.

This is a debug APK for direct installation and testing. Publishing to the Play Store requires a separately configured release signing key.

