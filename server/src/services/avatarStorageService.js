const { randomUUID } = require("crypto");
const { supabase, bucketName } = require("../config/supabase");

const extensionForMimeType = {
    "image/jpeg": "jpg",
    "image/png": "png",
    "image/webp": "webp"
};

const isValidAvatar = (file) => {
    const buffer = file.buffer;
    switch (file.mimetype) {
        case "image/jpeg":
            return buffer.length >= 3 &&
                buffer[0] === 0xff &&
                buffer[1] === 0xd8 &&
                buffer[2] === 0xff;
        case "image/png":
            return buffer.length >= 8 &&
                buffer.subarray(0, 8).equals(
                    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])
                );
        case "image/webp":
            return buffer.length >= 12 &&
                buffer.toString("ascii", 0, 4) === "RIFF" &&
                buffer.toString("ascii", 8, 12) === "WEBP";
        default:
            return false;
    }
};

const uploadAvatar = async (file, userId) => {
    const extension = extensionForMimeType[file.mimetype];
    if (!extension) {
        throw new Error("Unsupported profile image type");
    }

    const storagePath = `avatars/${userId}/${randomUUID()}.${extension}`;
    const { error } = await supabase.storage
        .from(bucketName)
        .upload(storagePath, file.buffer, {
            contentType: file.mimetype,
            cacheControl: "3600",
            upsert: false
        });

    if (error) {
        throw error;
    }

    const { data } = supabase.storage
        .from(bucketName)
        .getPublicUrl(storagePath);

    return {
        storagePath,
        url: data.publicUrl
    };
};

const deleteAvatar = async (storagePath) => {
    const { error } = await supabase.storage
        .from(bucketName)
        .remove([storagePath]);

    if (error) {
        throw error;
    }
};

module.exports = {
    isValidAvatar,
    uploadAvatar,
    deleteAvatar
};
