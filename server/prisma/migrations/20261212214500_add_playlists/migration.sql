CREATE TABLE "Playlist" (
    "id" TEXT NOT NULL,
    "name" VARCHAR(60) NOT NULL,
    "userId" TEXT NOT NULL,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updatedAt" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "Playlist_pkey" PRIMARY KEY ("id")
);

CREATE TABLE "PlaylistSong" (
    "playlistId" TEXT NOT NULL,
    "songId" INTEGER NOT NULL,
    "position" INTEGER NOT NULL,
    "addedAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "PlaylistSong_pkey" PRIMARY KEY ("playlistId", "songId")
);

CREATE INDEX "Playlist_userId_updatedAt_idx" ON "Playlist"("userId", "updatedAt");
CREATE INDEX "PlaylistSong_playlistId_position_idx" ON "PlaylistSong"("playlistId", "position");
CREATE INDEX "PlaylistSong_songId_idx" ON "PlaylistSong"("songId");

ALTER TABLE "Playlist"
ADD CONSTRAINT "Playlist_userId_fkey"
FOREIGN KEY ("userId") REFERENCES "User"("id")
ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "PlaylistSong"
ADD CONSTRAINT "PlaylistSong_playlistId_fkey"
FOREIGN KEY ("playlistId") REFERENCES "Playlist"("id")
ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "PlaylistSong"
ADD CONSTRAINT "PlaylistSong_songId_fkey"
FOREIGN KEY ("songId") REFERENCES "Song"("id")
ON DELETE CASCADE ON UPDATE CASCADE;
