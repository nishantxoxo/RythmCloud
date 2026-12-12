const express = require("express");
const { requireAuth } = require("../middlewares/auth");
const {
    getFavorites,
    addFavorite,
    removeFavorite
} = require("../controllers/favoriteController");

const router = express.Router();

router.use(requireAuth);
router.get("/", getFavorites);
router.post("/", addFavorite);
router.delete("/", removeFavorite);

module.exports = router;
