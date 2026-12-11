const express = require("express");
const {
    register,
    login,
    getCurrentUser,
    updateCurrentUser,
    updateCurrentUserAvatar,
    refresh,
    logout
} = require("../controllers/authController");
const { requireAuth } = require("../middlewares/auth");
const { uploadProfileImage } = require("../middlewares/uploads");

const router = express.Router();

router.post("/register", register);
router.post("/login", login);
router.get("/me", requireAuth, getCurrentUser);
router.patch("/me", requireAuth, updateCurrentUser);
router.post("/me/avatar", requireAuth, uploadProfileImage, updateCurrentUserAvatar);
router.post("/refresh", refresh);
router.post("/logout", logout);

module.exports = router;
