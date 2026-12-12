const prisma = require("../config/db");

const getFavorites = async (userId) => {
    const favorites = await prisma.favorite.findMany({
        where: { userId },
        include: { song: true },
        orderBy: { createdAt: "desc" }
    });

    return favorites.map((favorite) => favorite.song);
};

const addFavorite = async (userId, mediaId) => {
    const song = await prisma.song.findUnique({
        where: { mediaId }
    });

    if (!song) {
        return null;
    }

    await prisma.favorite.upsert({
        where: {
            userId_songId: {
                userId,
                songId: song.id
            }
        },
        create: {
            userId,
            songId: song.id
        },
        update: {}
    });

    return song;
};

const removeFavorite = async (userId, mediaId) => {
    const song = await prisma.song.findUnique({
        where: { mediaId },
        select: { id: true }
    });

    if (!song) {
        return;
    }

    await prisma.favorite.deleteMany({
        where: {
            userId,
            songId: song.id
        }
    });
};

module.exports = {
    getFavorites,
    addFavorite,
    removeFavorite
};
