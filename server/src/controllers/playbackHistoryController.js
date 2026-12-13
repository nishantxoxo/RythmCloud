const playbackHistoryService = require("../services/playbackHistoryService");

const getPlaybackHistory = async (req, res) => {
    try {
        return res.json(await playbackHistoryService.getPlaybackHistory(req.user.id));
    } catch (error) {
        console.error("Failed to fetch playback history:", error);
        return res.status(500).json({
            message: "Failed to fetch playback history"
        });
    }
};

const savePlaybackProgress = async (req, res) => {
    const { mediaId, positionMs, markPlayed = false, lastPlayedAt } = req.body;
    if (typeof mediaId !== "string" || !mediaId.trim()) {
        return res.status(400).json({ message: "Song mediaId is required" });
    }
    if (
        !Number.isSafeInteger(positionMs) ||
        positionMs < 0 ||
        positionMs > Number.MAX_SAFE_INTEGER
    ) {
        return res.status(400).json({
            message: "positionMs must be a non-negative safe integer"
        });
    }
    if (typeof markPlayed !== "boolean") {
        return res.status(400).json({ message: "markPlayed must be a boolean" });
    }
    if (
        lastPlayedAt !== undefined &&
        (typeof lastPlayedAt !== "string" ||
            Number.isNaN(Date.parse(lastPlayedAt)))
    ) {
        return res.status(400).json({
            message: "lastPlayedAt must be a valid date string"
        });
    }

    try {
        const record = await playbackHistoryService.savePlaybackProgress(
            req.user.id,
            mediaId.trim(),
            positionMs,
            markPlayed,
            lastPlayedAt
        );
        if (!record) {
            return res.status(404).json({ message: "Song not found" });
        }
        return res.json(record);
    } catch (error) {
        console.error("Failed to save playback progress:", error);
        return res.status(500).json({
            message: "Failed to save playback progress"
        });
    }
};

module.exports = {
    getPlaybackHistory,
    savePlaybackProgress
};
