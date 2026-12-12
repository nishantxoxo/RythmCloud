CREATE TABLE "Favorite" (
    "userId" TEXT NOT NULL,
    "songId" INTEGER NOT NULL,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "Favorite_pkey" PRIMARY KEY ("userId", "songId")
);

CREATE INDEX "Favorite_songId_idx" ON "Favorite"("songId");

ALTER TABLE "Favorite"
ADD CONSTRAINT "Favorite_userId_fkey"
FOREIGN KEY ("userId") REFERENCES "User"("id")
ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "Favorite"
ADD CONSTRAINT "Favorite_songId_fkey"
FOREIGN KEY ("songId") REFERENCES "Song"("id")
ON DELETE CASCADE ON UPDATE CASCADE;
