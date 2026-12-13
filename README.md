# RythmCloud

RythmCloud is an Android music streaming app built with Kotlin and Jetpack Compose, backed by a Node.js/Express API. It combines foreground-service playback, collaborative listening rooms, playlists, and offline-first downloads and library sync.

## Features

- **Music playback:** Stream tracks with ExoPlayer and continue playback in the background through a foreground service and MediaSession. The player provides queue navigation, play/pause, seek, next/previous, and media notifications.
- **Catalog and navigation:** Browse songs and search by title or artist/subtitle with 350 ms debouncing. The home screen includes a navigation drawer for Downloads, History, and Playlists, with quick access to listening Rooms and Profile.
- **Personal library:** Add or remove favorites, create and reorder playlists, and view playback history with saved positions and resume playback.
- **Collaborative listening:** Create or join authenticated listening rooms with invite codes, participant and host indicators, shared queue add/remove/reorder, synchronized play/pause/seek/next/previous, drift correction, reconnection handling, and leave/close controls.
- **Offline-first listening:** Cache catalog metadata and library state in Room. Download tracks to app-private storage with progress, constraints, cancellation, retry, removal, storage usage, and recovery after interruption or restart. Play valid local files offline, or stream when available.
- **Deferred library sync:** Apply favorite and playback-history changes locally first, then sync through user-scoped WorkManager jobs when connected. The outbox retains actions until server confirmation, uses idempotent updates, survives account changes, and exposes pending work and recoverable authentication failures.
- **Accounts and profiles:** Register and log in, refresh and revoke sessions, update profile details, and upload a profile picture. Session tokens are stored using Android encrypted preferences.
- **Backend storage:** Store account and music metadata in PostgreSQL with Prisma, and audio/artwork in Supabase Storage.

## Offline library

Room stores cached song metadata, download state, per-user favorites and playback history, and pending sync actions. This keeps cached catalog and library data available without a network connection. Favorite/history changes are written locally with an outbox record; unique, network-constrained WorkManager jobs send actions for the active account and acknowledge them only after the server confirms them. Failed authentication leaves actions queued for the user to retry after signing in.

The **Downloads & library** screen shows downloaded and failed tracks, download errors, pending sync state, and offline audio storage usage. Users can cancel or retry transfers, remove individual tracks, or clear all downloaded audio without deleting their favorites or history. Downloads use unique WorkManager jobs and app-private files. Incomplete files are cleaned up and queued for retry after interruption; completed download metadata survives app restarts. Playback uses a valid local file first, then streams when possible; playing an unavailable, non-downloaded track without a connection reports that network access is required.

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
- Room, Retrofit, OkHttp, Coroutines, ViewModels
- Socket.IO client, Hilt, Glide, AndroidX Security Crypto

### Backend

- Node.js, Express 5
- PostgreSQL, Prisma 7
- Supabase Storage
- Socket.IO, Multer, bcrypt, JWT, dotenv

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
   The same HTTP server hosts Socket.IO for listening rooms. Room membership, the shared queue, and playback state are currently in memory: rooms close when the host leaves intentionally, the host stays disconnected beyond the 30-second reconnect grace period, or the server restarts.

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

### Listening-room Socket.IO events

Socket connections authenticate with the access token in the Socket.IO `auth` payload:

```json
{ "token": "<access-token>" }
```

The app and server currently support:

| Client event | Payload | Result |
| --- | --- | --- |
| `room:create` | `{}` | Creates a room; acknowledgement returns the room and invite code |
| `room:join` | `{ "code": "8-character-code" }` | Joins an existing room |
| `room:leave` | `{}` | Leaves the current room |
| `room:close` | `{ "roomId": "...", "expectedRevision": 3 }` | Host-only room closure |
| `queue:add` | `{ "mediaId": "...", "expectedRevision": 3 }` | Host adds a catalog song to the shared queue |
| `queue:remove` | `{ "mediaId": "...", "expectedRevision": 3 }` | Host removes a song from the shared queue |
| `queue:reorder` | `{ "mediaIds": ["..."], "expectedRevision": 3 }` | Host reorders every song in the shared queue |
| `playback:command` | `{ "action": "play|pause|seek|next|previous", "expectedRevision": 3, ... }` | Host controls shared playback; `seek` also requires `positionMs`, and `play` may include a queued `mediaId` |
| `playback:position` | `{ "positionMs": 12345, "expectedRevision": 3 }` | Host reports playback progress while playing so joining listeners and active clients can resynchronize |

Members receive `room:state` updates with the shared queue, authoritative playback state (`mediaId`, `isPlaying`, `positionMs`, and `updatedAt`), and a monotonically increasing `revision`. Host close, queue, and playback commands must include the latest `expectedRevision`; stale commands are rejected with the current room snapshot so clients can refresh. Queue and playback controls are host-only. Queue updates are limited to 200 unique, valid catalog songs. Per-user Socket.IO limits include 5 room creations, 12 joins, 30 queue operations, and 60 playback commands per minute, plus 2 playback position updates per second. Android clients apply play, pause, seek, next, and previous updates to ExoPlayer and restore the catalog queue after leaving. The host broadcasts a playback position every two seconds while playing; clients estimate transit time and correct drift when updates arrive. Socket.IO reconnects automatically, rejoins the room by invite code, and forces a playback resync. A disconnected member is retained for 30 seconds; host disconnect expiry closes the room. Rooms and invite codes are removed when the host leaves or expires, and room state remains in memory.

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

The offline-library instrumentation tests cover interrupted downloads and partial-file cleanup, download/failure persistence across a database reopen, expired refresh authentication, sign-out/account isolation, and stale sync acknowledgements.

Run server tests from the `server` directory:

```powershell
npm test
```
