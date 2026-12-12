const express = require("express");
const { requireAuth } = require("../middlewares/auth");
const {
    getPlaylists,
    createPlaylist,
    getPlaylist,
    renamePlaylist,
    deletePlaylist,
    addSong,
    removeSong,
    reorderSongs
} = require("../controllers/playlistController");

const router = express.Router();

router.use(requireAuth);
router.get("/", getPlaylists);
router.post("/", createPlaylist);
router.get("/:playlistId", getPlaylist);
router.patch("/:playlistId", renamePlaylist);
router.delete("/:playlistId", deletePlaylist);
router.patch("/:playlistId/songs/reorder", reorderSongs);
router.post("/:playlistId/songs", addSong);
router.delete("/:playlistId/songs", removeSong);

module.exports = router;
