const express = require("express");
const { requireAuth } = require("../middlewares/auth");
const {
    getPlaybackHistory,
    savePlaybackProgress
} = require("../controllers/playbackHistoryController");

const router = express.Router();

router.use(requireAuth);
router.get("/", getPlaybackHistory);
router.put("/", savePlaybackProgress);

module.exports = router;
