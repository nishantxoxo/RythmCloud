CREATE TABLE "PlaybackHistory" (
    "userId" TEXT NOT NULL,
    "songId" INTEGER NOT NULL,
    "positionMs" BIGINT NOT NULL DEFAULT 0,
    "lastPlayedAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updatedAt" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "PlaybackHistory_pkey" PRIMARY KEY ("userId", "songId")
);

CREATE INDEX "PlaybackHistory_userId_lastPlayedAt_idx"
ON "PlaybackHistory"("userId", "lastPlayedAt");
CREATE INDEX "PlaybackHistory_songId_idx" ON "PlaybackHistory"("songId");

ALTER TABLE "PlaybackHistory"
ADD CONSTRAINT "PlaybackHistory_userId_fkey"
FOREIGN KEY ("userId") REFERENCES "User"("id")
ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "PlaybackHistory"
ADD CONSTRAINT "PlaybackHistory_songId_fkey"
FOREIGN KEY ("songId") REFERENCES "Song"("id")
ON DELETE CASCADE ON UPDATE CASCADE;
