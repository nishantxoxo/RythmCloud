const prisma = require("../config/db");

const getPlaybackHistory = async (userId) => {
    const records = await prisma.playbackHistory.findMany({
        where: { userId },
        include: { song: true },
        orderBy: [{ lastPlayedAt: "desc" }, { songId: "asc" }],
        take: 100
    });

    return records.map((record) => ({
        song: record.song,
        positionMs: Number(record.positionMs),
        lastPlayedAt: record.lastPlayedAt
    }));
};

const savePlaybackProgress = async (userId, mediaId, positionMs, markPlayed) => {
    const song = await prisma.song.findUnique({
        where: { mediaId },
        select: { id: true }
    });
    if (!song) {
        return null;
    }

    const now = new Date();
    const record = await prisma.playbackHistory.upsert({
        where: {
            userId_songId: { userId, songId: song.id }
        },
        create: {
            userId,
            songId: song.id,
            positionMs: BigInt(positionMs),
            lastPlayedAt: now
        },
        update: {
            positionMs: BigInt(positionMs),
            ...(markPlayed ? { lastPlayedAt: now } : {})
        }
    });

    return {
        mediaId,
        positionMs: Number(record.positionMs),
        lastPlayedAt: record.lastPlayedAt
    };
};

module.exports = {
    getPlaybackHistory,
    savePlaybackProgress
};
