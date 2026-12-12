const prisma = require("../config/db");

const playlistSummary = (playlist) => ({
    id: playlist.id,
    name: playlist.name,
    createdAt: playlist.createdAt,
    updatedAt: playlist.updatedAt,
    songCount: playlist._count.songs
});

const getPlaylists = async (userId) => {
    const playlists = await prisma.playlist.findMany({
        where: { userId },
        include: { _count: { select: { songs: true } } },
        orderBy: [{ updatedAt: "desc" }, { id: "asc" }]
    });

    return playlists.map(playlistSummary);
};

const createPlaylist = async (userId, name) => {
    const playlist = await prisma.playlist.create({
        data: { userId, name },
        include: { _count: { select: { songs: true } } }
    });

    return playlistSummary(playlist);
};

const getPlaylist = async (userId, playlistId) => {
    const playlist = await prisma.playlist.findFirst({
        where: { id: playlistId, userId },
        include: {
            songs: {
                include: { song: true },
                orderBy: [{ position: "asc" }, { addedAt: "asc" }, { songId: "asc" }]
            }
        }
    });

    if (!playlist) {
        return null;
    }

    return {
        id: playlist.id,
        name: playlist.name,
        createdAt: playlist.createdAt,
        updatedAt: playlist.updatedAt,
        songs: playlist.songs.map((playlistSong) => ({
            ...playlistSong.song,
            position: playlistSong.position
        }))
    };
};

const renamePlaylist = async (userId, playlistId, name) => {
    const result = await prisma.playlist.updateMany({
        where: { id: playlistId, userId },
        data: { name }
    });

    if (result.count === 0) {
        return null;
    }

    return getPlaylist(userId, playlistId);
};

const deletePlaylist = async (userId, playlistId) => {
    const result = await prisma.playlist.deleteMany({
        where: { id: playlistId, userId }
    });

    return result.count > 0;
};

const addSong = async (userId, playlistId, mediaId) => {
    return prisma.$transaction(async (transaction) => {
        const playlist = await transaction.playlist.findFirst({
            where: { id: playlistId, userId },
            select: { id: true }
        });
        if (!playlist) {
            return { status: "PLAYLIST_NOT_FOUND" };
        }

        const song = await transaction.song.findUnique({
            where: { mediaId },
            select: { id: true }
        });
        if (!song) {
            return { status: "SONG_NOT_FOUND" };
        }

        const existing = await transaction.playlistSong.findUnique({
            where: {
                playlistId_songId: { playlistId, songId: song.id }
            }
        });
        if (!existing) {
            const count = await transaction.playlistSong.count({
                where: { playlistId }
            });
            await transaction.playlistSong.create({
                data: { playlistId, songId: song.id, position: count }
            });
        }
        return { status: "OK" };
    }).then(async (result) => {
        if (result.status !== "OK") {
            return result;
        }
        return {
            status: "OK",
            playlist: await getPlaylist(userId, playlistId)
        };
    });
};

const removeSong = async (userId, playlistId, mediaId) => {
    return prisma.$transaction(async (transaction) => {
        const playlist = await transaction.playlist.findFirst({
            where: { id: playlistId, userId },
            select: { id: true }
        });
        if (!playlist) {
            return { status: "PLAYLIST_NOT_FOUND" };
        }

        const song = await transaction.song.findUnique({
            where: { mediaId },
            select: { id: true }
        });
        if (song) {
            await transaction.playlistSong.deleteMany({
                where: { playlistId, songId: song.id }
            });
        }

        const remaining = await transaction.playlistSong.findMany({
            where: { playlistId },
            orderBy: [{ position: "asc" }, { addedAt: "asc" }, { songId: "asc" }],
            select: { songId: true }
        });
        for (const [position, playlistSong] of remaining.entries()) {
            await transaction.playlistSong.update({
                where: {
                    playlistId_songId: { playlistId, songId: playlistSong.songId }
                },
                data: { position }
            });
        }
        return { status: "OK" };
    }).then(async (result) => {
        if (result.status !== "OK") {
            return result;
        }
        return {
            status: "OK",
            playlist: await getPlaylist(userId, playlistId)
        };
    });
};

const reorderSongs = async (userId, playlistId, mediaIds) => {
    return prisma.$transaction(async (transaction) => {
        const playlist = await transaction.playlist.findFirst({
            where: { id: playlistId, userId },
            select: { id: true }
        });
        if (!playlist) {
            return { status: "PLAYLIST_NOT_FOUND" };
        }

        const playlistSongs = await transaction.playlistSong.findMany({
            where: { playlistId },
            include: { song: { select: { mediaId: true } } }
        });
        const songIdByMediaId = new Map(
            playlistSongs.map((playlistSong) => [
                playlistSong.song.mediaId,
                playlistSong.songId
            ])
        );
        if (
            mediaIds.length !== playlistSongs.length ||
            new Set(mediaIds).size !== mediaIds.length ||
            mediaIds.some((mediaId) => !songIdByMediaId.has(mediaId))
        ) {
            return { status: "INVALID_ORDER" };
        }

        for (const [position, mediaId] of mediaIds.entries()) {
            await transaction.playlistSong.update({
                where: {
                    playlistId_songId: {
                        playlistId,
                        songId: songIdByMediaId.get(mediaId)
                    }
                },
                data: { position }
            });
        }
        return { status: "OK" };
    }).then(async (result) => {
        if (result.status !== "OK") {
            return result;
        }
        return {
            status: "OK",
            playlist: await getPlaylist(userId, playlistId)
        };
    });
};

module.exports = {
    getPlaylists,
    createPlaylist,
    getPlaylist,
    renamePlaylist,
    deletePlaylist,
    addSong,
    removeSong,
    reorderSongs
};
