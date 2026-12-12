

const express = require("express");
const cors = require("cors");

const authRoutes = require("./routes/authRoutes");
const uploadRoutes = require("./routes/uploadRoutes");
const songRoutes = require("./routes/songRoutes");
const favoriteRoutes = require("./routes/favoriteRoutes");
const playlistRoutes = require("./routes/playlistRoutes");
const playbackHistoryRoutes = require("./routes/playbackHistoryRoutes");
const app = express();

// Middleware
app.use(cors());
app.use(express.json());
// app.use("/uploads", express.static("uploads"));
// Make uploaded files accessible
// app.use("/uploads", express.static("uploads"));

app.use("/auth", authRoutes);
app.use("/upload", uploadRoutes);
app.use("/songs", songRoutes);
app.use("/favorites", favoriteRoutes);
app.use("/playlists", playlistRoutes);
app.use("/history", playbackHistoryRoutes);



module.exports = app;