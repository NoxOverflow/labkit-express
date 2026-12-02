# LabKit Express

Campus hardware rentals for engineering students. The repository contains a responsive React application and a Supabase PostgreSQL backend with row level security, atomic stock checks and controlled rental transitions.

## Requirements

- Node.js 20+
- A Supabase project
- Supabase CLI (for migrations and seed data)

## Run locally

1. Install dependencies: `npm install`
2. Optional: copy `.env.example` to `.env.local` to override the public Supabase client settings for another project. The checked-in `src/lib/supabase-public.ts` contains this project's publishable client configuration so web and Android builds work without local secrets.
3. Apply the schema: `supabase db push` (or `supabase migration up` from a linked project).
4. Optional demonstration catalogue: `supabase db execute --file supabase/seed.sql`.
5. Start the UI: `npm run dev`.

The seed contains equipment listings only. It does not fabricate students, requests or rental history. When Supabase is not configured the public catalogue uses clearly illustrative in-memory examples; protected areas and all writes require Supabase.

## Android Studio and APK

The `android/` folder is the native Android Studio project. The Android screens, navigation, forms, session handling, and Supabase REST client are written in Kotlin and use Android native views. The browser website remains the separate React/TypeScript app in `src/`.

- Install Android Studio 2026.1.4 or newer with Android SDK platform 37.2, then open this project's `android/` folder.
- Let Android Studio sync Gradle. The Android project uses Java 21 and the Gradle wrapper included in `android/`.
- To create an installable debug APK, choose **Build → Build Bundle(s) / APK(s) → Build APK(s)**. The output is `android/app/build/outputs/apk/debug/app-debug.apk`.
- The GitHub Actions workflow builds this native Kotlin APK and attaches it to each successful run as `labkit-express-kotlin-debug-apk`.

The public Supabase URL and publishable key are used by the Android client. `.env.local` stays excluded from Git. A debug APK is for direct installation/testing; a Play Store release needs a release signing key configured separately.

For Android password recovery, add `labkitexpress://auth-callback` to the allowed redirect URLs in Supabase **Authentication → URL Configuration**. The browser app continues to use its website reset route.

The web app remains available through the Vite workflow below; Android Studio builds the Kotlin Android app directly.

## Trusted admin provisioning

Public sign-up always creates a `student` profile through the `on_auth_user_created` trigger. Never accept role from public metadata. After creating a trusted staff account, promote it using the Supabase SQL editor or a privileged server-side process:

```sql
update public.profiles set role = 'admin' where email = 'staff@your-campus.edu';
```

Do not expose the service role key to the browser. Admin checks are repeated in database RPCs and RLS policies.

## Rental workflow

- Student requests are created by `create_rental_request`; pending requests do not reserve stock.
- Admin approval calls `approve_rental_request`, locks the request and equipment rows, and rechecks inclusive date overlap inside one transaction.
- `issue_rental` records handover and sets the request Active.
- `return_rental` records condition and returned accessories. A damaged/missing quantity is added to `equipment.unavailable_quantity` and therefore remains out of availability.
- `refresh_overdue_rentals` marks rentals overdue. Invoke it from a trusted scheduler (Supabase Cron/pg_cron) on a regular schedule.
- Students can cancel only their own Pending requests.

Availability is calculated as total quantity minus unavailable quantity and quantities in Approved, Active or Overdue rentals overlapping the requested inclusive dates. Pending requests do not count.

## Storage

The migration creates a public-read `equipment-images` bucket with a 5 MB limit and JPEG, PNG and WebP allowlist. Only admins can insert, update or delete objects. The current application expects `image_paths` to contain bucket paths or displayable image URLs; image upload controls can be added without changing the data model.

## Deployment

Build with `npm run build`; deploy the generated `dist/` directory to Vercel. Set the two `VITE_` variables in Vercel project settings. Configure the Supabase Auth site URL and redirect URLs for the deployed domain, including `/reset-password`. Apply migrations before enabling the frontend. Add an authenticated scheduled call to `refresh_overdue_rentals` for overdue processing.

## Current implementation notes

The public catalogue, equipment detail, authentication, password recovery, student request submission/dashboard, and admin request approval/rejection/inventory listing are connected to Supabase. Backend RPCs also provide issue and return lifecycle operations, although the current admin UI does not yet expose issue/return forms, image uploads or editable equipment/category forms. Profile editing, notification read controls, richer reports, multi-line item requests and an automated cron setup remain follow-on work. See the migration for the implemented security boundary; the anon key is safe for the client only because RLS is enabled.

