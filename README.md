# RythmCloud

RythmCloud is an Android music streaming app backed by a Node.js/Express API. It supports account registration and login, searchable song browsing, audio streaming, album artwork, and background playback.

## Features

- Stream songs with ExoPlayer.
- Continue playback in the background using a foreground service and MediaSession, with queue controls and media notifications.
- Browse and search songs by title or subtitle.
- Like songs and browse a personal favorites list.
- Create and manage personal playlists, including song ordering.
- View recently played songs and resume playback from saved positions.
- Register, log in, refresh sessions, update a display name, and log out.
- Store audio and artwork in Supabase Storage.
- Store song and account metadata in PostgreSQL using Prisma.

## Screenshots

<table>
  <tr>
    <td><img src="https://github.com/user-attachments/assets/4534687e-30ba-4570-a558-881075169a07" width="300" /></td>
    <td><img src="https://github.com/user-attachments/assets/07568f36-0fc2-44a0-9d10-a9a9d5a93b05" width="300" /></td>
  </tr>
  <tr>
    <td><img src="https://github.com/user-attachments/assets/a9cec59b-2ecf-4ce8-b2ff-72a6b4c92095" width="300" /></td>
    <td><img src="https://github.com/user-attachments/assets/9c6e5ba0-9794-4d86-9f21-0388c4efba98" width="300" /></td>
  </tr>
</table>
<img width="300"  alt="WhatsApp Image 2026-12-02 at 9 12 44 PM" src="https://github.com/user-attachments/assets/c0fa123b-68a5-4dc1-bb27-307ed578fd4e" />








## Tech stack

### Android

- Kotlin, Jetpack Compose, Material 3
- Android SDK 24+ (compile/target SDK 36) 
- ExoPlayer, AndroidX MediaSession and MediaBrowser
- Retrofit, OkHttp, Coroutines, ViewModels
- Hilt, Glide, AndroidX Security Crypto

### Backend

- Node.js, Express 5
- PostgreSQL, Prisma 7
- Supabase Storage
- Multer, bcrypt, JWT, dotenv

## Requirements

- Android Studio and JDK 17
- Node.js and npm
- PostgreSQL database
- Supabase project with a Storage bucket
- Android emulator or physical Android device

## Run the backend

1. In Supabase, create a bucket for media. The current upload API returns public URLs, so configure the bucket for public reads.
2. Create `server/.env` with the following values:

   ```dotenv
   DATABASE_URL="postgresql://USER:PASSWORD@HOST:PORT/DATABASE?schema=public"
   JWT_SECRET="replace-with-a-long-random-secret"
   SUPABASE_URL="https://YOUR_PROJECT.supabase.co"
   SUPABASE_SERVICE_ROLE_KEY="your-server-side-service-role-key"
   SUPABASE_STORAGE_BUCKET="your-bucket-name"
   ```

   Keep the service-role key and JWT secret private. Do not commit `server/.env` or put the service-role key in the Android app.

3. Install dependencies, apply database migrations, and start the API from the repository root:

   ```powershell
   cd server
   npm install
   npx prisma migrate deploy
   node src/server.js
   ```

   The API listens on port `5000`. Prisma migrations are in `server/prisma/migrations`.

## Run the Android app

1. Open the repository in Android Studio and allow Gradle sync to finish.
2. The app requires Firebase's `google-services.json` because the Google Services Gradle plugin is enabled. Use the configuration for your own Firebase project; do not share or commit private project credentials unintentionally.
3. Set the API base URL in `RetrofitInstance.kt` to the machine running the backend:
   - Android Studio emulator: use `http://10.0.2.2:5000/`.
   - Physical device: use the computer's LAN IP and ensure both devices can reach each other.
4. Run the `app` configuration on an emulator or device.

The base URL is currently a source constant in `app/src/main/java/com/example/rythmcloud/data/remote/RetrofitInstance.kt`; update it when switching networks or deployment environments.

## API endpoints

The backend exposes 25 endpoints:

| Method | Endpoint | Description |
| --- | --- | --- |
| `POST` | `/auth/register` | Register with email, password, and optional display name |
| `POST` | `/auth/login` | Log in and receive access and refresh tokens |
| `GET` | `/auth/me` | Get the authenticated user's profile |
| `PATCH` | `/auth/me` | Update the authenticated user's display name |
| `POST` | `/auth/me/avatar` | Upload/update the authenticated user's profile picture (multipart field `image`) |
| `POST` | `/auth/refresh` | Rotate a refresh token and issue a new session |
| `POST` | `/auth/logout` | Revoke the supplied refresh token |
| `GET` | `/songs` | List songs; optional `query` searches title and subtitle |
| `POST` | `/songs` | Create a song record |
| `DELETE` | `/songs` | Delete all song records |
| `GET` | `/favorites` | List the authenticated user's favorite songs |
| `POST` | `/favorites` | Add a song to favorites using `{ "mediaId": "..." }` |
| `DELETE` | `/favorites` | Remove a song from favorites using `{ "mediaId": "..." }` |
| `GET` | `/playlists` | List the authenticated user's playlists |
| `POST` | `/playlists` | Create a playlist using `{ "name": "..." }` |
| `GET` | `/playlists/:playlistId` | Get a playlist and its ordered songs |
| `PATCH` | `/playlists/:playlistId` | Rename a playlist |
| `DELETE` | `/playlists/:playlistId` | Delete a playlist |
| `POST` | `/playlists/:playlistId/songs` | Add a song using `{ "mediaId": "..." }` |
| `DELETE` | `/playlists/:playlistId/songs` | Remove a song using `{ "mediaId": "..." }` |
| `PATCH` | `/playlists/:playlistId/songs/reorder` | Reorder songs using `{ "mediaIds": ["..."] }` |
| `GET` | `/history` | List the authenticated user's recently played songs and saved positions |
| `PUT` | `/history` | Save playback progress using `{ "mediaId": "...", "positionMs": 12345, "markPlayed": false }` |
| `POST` | `/upload/audio` | Upload one audio file as multipart field `audio` |
| `POST` | `/upload/image` | Upload one image as multipart field `image` |

Protected profile requests, profile-picture uploads, favorites, playlists, and playback-history endpoints use `Authorization: Bearer <access-token>`. Playlist operations enforce ownership and song ordering is stored per playlist. Playback history is private to each user and stores the last playback position for each song. Audio uploads are limited to 50 MB and image uploads to 10 MB. The general song create/delete and media upload routes currently do not have authentication or role checks; restrict these routes before exposing the API publicly.

## Data model

Song records contain `id`, `mediaId`, `title`, `subtitle`, `songUrl`, `imageUrl`, `createdAt`, and `updatedAt`. Users have a many-to-many relationship with songs through the `Favorite` table; the user/song pair is unique, and favorites are deleted when their user or song is deleted. Users own playlists, and playlist songs store a position for ordering. `PlaybackHistory` stores one user's last position and last-played time per song. User records contain an email, password hash, optional display name and avatar URL, and role. Refresh tokens are stored as hashes and associated with users.

## Tests

Run Android unit tests from the repository root:

```powershell
.\gradlew.bat test
```

Run Android instrumentation tests on a connected device or emulator:

```powershell
.\gradlew.bat connectedAndroidTest
```

The server does not currently have an automated test suite configured.
