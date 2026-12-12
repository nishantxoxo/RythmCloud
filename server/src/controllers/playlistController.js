const playlistService = require("../services/playlistService");

const validateName = (name) => {
    if (typeof name !== "string" || !name.trim()) {
        return "Playlist name is required";
    }
    if (name.trim().length > 60) {
        return "Playlist name must be 60 characters or fewer";
    }
    return null;
};

const getPlaylists = async (req, res) => {
    try {
        return res.json(await playlistService.getPlaylists(req.user.id));
    } catch (error) {
        console.error("Failed to fetch playlists:", error);
        return res.status(500).json({ message: "Failed to fetch playlists" });
    }
};

const createPlaylist = async (req, res) => {
    const validationError = validateName(req.body.name);
    if (validationError) {
        return res.status(400).json({ message: validationError });
    }

    try {
        const playlist = await playlistService.createPlaylist(
            req.user.id,
            req.body.name.trim()
        );
        return res.status(201).json(playlist);
    } catch (error) {
        console.error("Failed to create playlist:", error);
        return res.status(500).json({ message: "Failed to create playlist" });
    }
};

const getPlaylist = async (req, res) => {
    try {
        const playlist = await playlistService.getPlaylist(req.user.id, req.params.playlistId);
        if (!playlist) {
            return res.status(404).json({ message: "Playlist not found" });
        }
        return res.json(playlist);
    } catch (error) {
        console.error("Failed to fetch playlist:", error);
        return res.status(500).json({ message: "Failed to fetch playlist" });
    }
};

const renamePlaylist = async (req, res) => {
    const validationError = validateName(req.body.name);
    if (validationError) {
        return res.status(400).json({ message: validationError });
    }

    try {
        const playlist = await playlistService.renamePlaylist(
            req.user.id,
            req.params.playlistId,
            req.body.name.trim()
        );
        if (!playlist) {
            return res.status(404).json({ message: "Playlist not found" });
        }
        return res.json(playlist);
    } catch (error) {
        console.error("Failed to rename playlist:", error);
        return res.status(500).json({ message: "Failed to rename playlist" });
    }
};

const deletePlaylist = async (req, res) => {
    try {
        const deleted = await playlistService.deletePlaylist(
            req.user.id,
            req.params.playlistId
        );
        if (!deleted) {
            return res.status(404).json({ message: "Playlist not found" });
        }
        return res.status(204).send();
    } catch (error) {
        console.error("Failed to delete playlist:", error);
        return res.status(500).json({ message: "Failed to delete playlist" });
    }
};

const validateMediaId = (mediaId) => (
    typeof mediaId === "string" && mediaId.trim()
);

const addSong = async (req, res) => {
    if (!validateMediaId(req.body.mediaId)) {
        return res.status(400).json({ message: "Song mediaId is required" });
    }

    try {
        const result = await playlistService.addSong(
            req.user.id,
            req.params.playlistId,
            req.body.mediaId.trim()
        );
        if (result.status === "PLAYLIST_NOT_FOUND") {
            return res.status(404).json({ message: "Playlist not found" });
        }
        if (result.status === "SONG_NOT_FOUND") {
            return res.status(404).json({ message: "Song not found" });
        }
        return res.json(result.playlist);
    } catch (error) {
        console.error("Failed to add song to playlist:", error);
        return res.status(500).json({ message: "Failed to add song to playlist" });
    }
};

const removeSong = async (req, res) => {
    if (!validateMediaId(req.body.mediaId)) {
        return res.status(400).json({ message: "Song mediaId is required" });
    }

    try {
        const result = await playlistService.removeSong(
            req.user.id,
            req.params.playlistId,
            req.body.mediaId.trim()
        );
        if (result.status === "PLAYLIST_NOT_FOUND") {
            return res.status(404).json({ message: "Playlist not found" });
        }
        return res.json(result.playlist);
    } catch (error) {
        console.error("Failed to remove song from playlist:", error);
        return res.status(500).json({ message: "Failed to remove song from playlist" });
    }
};

const reorderSongs = async (req, res) => {
    if (
        !Array.isArray(req.body.mediaIds) ||
        req.body.mediaIds.some((mediaId) => !validateMediaId(mediaId))
    ) {
        return res.status(400).json({ message: "mediaIds must be an array of song IDs" });
    }

    try {
        const result = await playlistService.reorderSongs(
            req.user.id,
            req.params.playlistId,
            req.body.mediaIds
        );
        if (result.status === "PLAYLIST_NOT_FOUND") {
            return res.status(404).json({ message: "Playlist not found" });
        }
        if (result.status === "INVALID_ORDER") {
            return res.status(400).json({
                message: "The order must contain every playlist song exactly once"
            });
        }
        return res.json(result.playlist);
    } catch (error) {
        console.error("Failed to reorder playlist songs:", error);
        return res.status(500).json({ message: "Failed to reorder playlist songs" });
    }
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
