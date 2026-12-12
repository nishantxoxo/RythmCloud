const favoriteService = require("../services/favoriteService");

const getFavorites = async (req, res) => {
    try {
        const songs = await favoriteService.getFavorites(req.user.id);
        return res.json(songs);
    } catch (error) {
        console.error("Failed to fetch favorites:", error);
        return res.status(500).json({
            message: "Failed to fetch favorites"
        });
    }
};

const addFavorite = async (req, res) => {
    const { mediaId } = req.body;
    if (typeof mediaId !== "string" || !mediaId.trim()) {
        return res.status(400).json({
            message: "Song mediaId is required"
        });
    }

    try {
        const song = await favoriteService.addFavorite(req.user.id, mediaId.trim());
        if (!song) {
            return res.status(404).json({
                message: "Song not found"
            });
        }
        return res.status(200).json({
            mediaId: song.mediaId,
            isFavorite: true
        });
    } catch (error) {
        console.error("Failed to add favorite:", error);
        return res.status(500).json({
            message: "Failed to add favorite"
        });
    }
};

const removeFavorite = async (req, res) => {
    const { mediaId } = req.body;
    if (typeof mediaId !== "string" || !mediaId.trim()) {
        return res.status(400).json({
            message: "Song mediaId is required"
        });
    }

    try {
        await favoriteService.removeFavorite(req.user.id, mediaId.trim());
        return res.json({
            mediaId: mediaId.trim(),
            isFavorite: false
        });
    } catch (error) {
        console.error("Failed to remove favorite:", error);
        return res.status(500).json({
            message: "Failed to remove favorite"
        });
    }
};

module.exports = {
    getFavorites,
    addFavorite,
    removeFavorite
};
