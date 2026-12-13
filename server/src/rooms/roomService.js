const { randomBytes, randomUUID } = require("crypto");

const MAX_ROOM_MEMBERS = 20;
const MAX_QUEUE_SIZE = 200;
const MAX_MEDIA_ID_LENGTH = 200;

class RoomError extends Error {
    constructor(code, message) {
        super(message);
        this.code = code;
    }
}

class RoomService {
    constructor() {
        this.roomsById = new Map();
        this.roomIdByCode = new Map();
        this.roomIdBySocketId = new Map();
    }

    create(user, socketId) {
        this.assertSocketNotInRoom(socketId);

        let code;
        do {
            code = randomBytes(4).toString("hex").toUpperCase();
        } while (this.roomIdByCode.has(code));

        const room = {
            id: randomUUID(),
            code,
            hostUserId: user.id,
            createdAt: new Date().toISOString(),
            revision: 0,
            queue: [],
            playback: {
                mediaId: null,
                isPlaying: false,
                positionMs: 0,
                updatedAt: Date.now()
            },
            members: new Map()
        };
        this.addMember(room, user, socketId);
        this.roomsById.set(room.id, room);
        this.roomIdByCode.set(code, room.id);
        return this.toPublicRoom(room);
    }

    join(user, socketId, code) {
        this.assertSocketNotInRoom(socketId);
        const roomId = this.roomIdByCode.get(code);
        const room = roomId ? this.roomsById.get(roomId) : null;
        if (!room) {
            throw new RoomError("ROOM_NOT_FOUND", "Room code was not found");
        }

        const existingMember = room.members.get(user.id);
        if (!existingMember && room.members.size >= MAX_ROOM_MEMBERS) {
            throw new RoomError("ROOM_FULL", "Room has reached its member limit");
        }
        this.addMember(room, user, socketId);
        if (!existingMember) {
            room.revision += 1;
        }
        return this.toPublicRoom(room);
    }

    leave(socketId) {
        const roomId = this.roomIdBySocketId.get(socketId);
        if (!roomId) {
            return { left: false };
        }

        const room = this.roomsById.get(roomId);
        if (!room) {
            this.roomIdBySocketId.delete(socketId);
            return { left: false };
        }

        let removedMember;
        let memberRemoved = false;
        for (const [userId, member] of room.members) {
            if (member.socketIds.delete(socketId)) {
                removedMember = member;
                this.roomIdBySocketId.delete(socketId);
                if (member.socketIds.size === 0) {
                    memberRemoved = true;
                    room.members.delete(userId);
                }
                break;
            }
        }

        if (!removedMember) {
            return { left: false };
        }

        if (memberRemoved) {
            room.revision += 1;
        }

        if (memberRemoved && removedMember.userId === room.hostUserId) {
            const host = room.members.get(room.hostUserId);
            if (!host) {
                const socketIds = this.allSocketIds(room);
                this.deleteRoom(room);
                return {
                    left: true,
                    roomClosed: true,
                    roomId,
                    socketIds,
                    removedUserId: removedMember.userId
                };
            }
        }

        if (room.members.size === 0) {
            this.deleteRoom(room);
            return {
                left: true,
                roomClosed: true,
                roomId,
                socketIds: [],
                removedUserId: removedMember.userId
            };
        }

        return {
            left: true,
            roomClosed: false,
            roomId,
            removedUserId: removedMember.userId,
            memberRemoved,
            room: this.toPublicRoom(room)
        };
    }

    suspend(socketId) {
        const roomId = this.roomIdBySocketId.get(socketId);
        const room = roomId ? this.roomsById.get(roomId) : null;
        if (!room) {
            this.roomIdBySocketId.delete(socketId);
            return { suspended: false };
        }

        for (const member of room.members.values()) {
            if (!member.socketIds.delete(socketId)) {
                continue;
            }
            this.roomIdBySocketId.delete(socketId);
            return {
                suspended: member.socketIds.size === 0,
                roomId,
                userId: member.userId,
                room: this.toPublicRoom(room)
            };
        }
        return { suspended: false };
    }

    expireSuspendedMember(roomId, userId) {
        const room = this.roomsById.get(roomId);
        const member = room?.members.get(userId);
        if (!room || !member || member.socketIds.size > 0) {
            return { expired: false };
        }

        room.members.delete(userId);
        if (userId === room.hostUserId) {
            const socketIds = this.allSocketIds(room);
            this.deleteRoom(room);
            return { expired: true, roomClosed: true, roomId, socketIds };
        }

        if (room.members.size === 0) {
            this.deleteRoom(room);
            return { expired: true, roomClosed: true, roomId, socketIds: [] };
        }

        room.revision += 1;
        return {
            expired: true,
            roomClosed: false,
            roomId,
            removedUserId: userId,
            room: this.toPublicRoom(room)
        };
    }

    close(userId, roomId, expectedRevision) {
        const room = this.roomsById.get(roomId);
        if (!room) {
            throw new RoomError("ROOM_NOT_FOUND", "Room was not found");
        }
        if (room.hostUserId !== userId) {
            throw new RoomError("HOST_ONLY", "Only the room host can close the room");
        }
        this.assertRevision(room, expectedRevision);

        const socketIds = this.allSocketIds(room);
        this.deleteRoom(room);
        return { roomId, socketIds };
    }

    setQueue(userId, roomId, mediaIds, expectedRevision) {
        this.assertHost(userId, roomId);
        const room = this.roomsById.get(roomId);
        this.assertRevision(room, expectedRevision);
        this.validateMediaIds(mediaIds);

        const previousPlayback = room.playback;
        room.queue = [...mediaIds];
        if (room.queue.length === 0) {
            room.playback = {
                mediaId: null,
                isPlaying: false,
                positionMs: 0,
                updatedAt: Date.now()
            };
        } else if (!room.queue.includes(previousPlayback.mediaId)) {
            room.playback = {
                mediaId: room.queue[0],
                isPlaying: previousPlayback.isPlaying,
                positionMs: 0,
                updatedAt: Date.now()
            };
        }
        room.revision += 1;
        return this.toPublicRoom(room);
    }

    setPlayback(userId, roomId, { action, mediaId, positionMs } = {}, expectedRevision) {
        this.assertHost(userId, roomId);
        const room = this.roomsById.get(roomId);
        this.assertRevision(room, expectedRevision);
        if (room.queue.length === 0) {
            throw new RoomError("QUEUE_EMPTY", "Add a song to the shared queue first");
        }
        if (mediaId !== undefined && (
            typeof mediaId !== "string" ||
            !mediaId.trim() ||
            mediaId !== mediaId.trim() ||
            mediaId.length > MAX_MEDIA_ID_LENGTH
        )) {
            throw new RoomError("INVALID_SONG", "Song mediaId is invalid");
        }

        const previous = room.playback;
        let nextMediaId = previous.mediaId || room.queue[0];
        let nextPositionMs = previous.positionMs;
        let isPlaying = previous.isPlaying;

        if (action === "play") {
            nextMediaId = mediaId || nextMediaId;
            if (!room.queue.includes(nextMediaId)) {
                throw new RoomError("SONG_NOT_IN_QUEUE", "Song is not in the shared queue");
            }
            nextPositionMs = positionMs
                ?? (nextMediaId === previous.mediaId ? previous.positionMs : 0);
            isPlaying = true;
        } else if (action === "pause") {
            nextPositionMs = positionMs ?? previous.positionMs;
            isPlaying = false;
        } else if (action === "seek") {
            nextPositionMs = positionMs;
        } else if (action === "next" || action === "previous") {
            const currentIndex = room.queue.indexOf(nextMediaId);
            const offset = action === "next" ? 1 : -1;
            const targetIndex = Math.max(
                0,
                Math.min(room.queue.length - 1, currentIndex + offset)
            );
            nextMediaId = room.queue[targetIndex];
            if (nextMediaId !== previous.mediaId || action === "previous") {
                nextPositionMs = 0;
            }
        } else {
            throw new RoomError("INVALID_PLAYBACK_ACTION", "Unsupported playback action");
        }

        if (!Number.isSafeInteger(nextPositionMs) || nextPositionMs < 0) {
            throw new RoomError("INVALID_POSITION", "Playback position must be a non-negative integer");
        }

        room.playback = {
            mediaId: nextMediaId,
            isPlaying,
            positionMs: nextPositionMs,
            updatedAt: Date.now()
        };
        room.revision += 1;
        return this.toPublicRoom(room);
    }

    setPlaybackPosition(userId, roomId, positionMs, expectedRevision) {
        this.assertHost(userId, roomId);
        const room = this.roomsById.get(roomId);
        this.assertRevision(room, expectedRevision);
        if (!room.playback.isPlaying || !room.playback.mediaId) {
            throw new RoomError("PLAYBACK_NOT_ACTIVE", "Room playback is not active");
        }
        if (!Number.isSafeInteger(positionMs) || positionMs < 0) {
            throw new RoomError("INVALID_POSITION", "Playback position must be a non-negative integer");
        }

        room.playback = {
            ...room.playback,
            positionMs,
            updatedAt: Date.now()
        };
        room.revision += 1;
        return this.toPublicRoom(room);
    }

    getRoomIdForSocket(socketId) {
        return this.roomIdBySocketId.get(socketId) || null;
    }

    getRoomForSocket(socketId) {
        const roomId = this.getRoomIdForSocket(socketId);
        const room = roomId ? this.roomsById.get(roomId) : null;
        if (!room) {
            throw new RoomError("NOT_IN_ROOM", "Join a listening room first");
        }
        return this.toPublicRoom(room);
    }

    assertHost(userId, roomId) {
        const room = this.roomsById.get(roomId);
        if (!room || !room.members.has(userId)) {
            throw new RoomError("NOT_A_MEMBER", "You are not a member of this room");
        }
        if (room.hostUserId !== userId) {
            throw new RoomError("HOST_ONLY", "Only the room host can edit the shared queue");
        }
    }

    toPublicRoom(room) {
        return {
            id: room.id,
            code: room.code,
            hostUserId: room.hostUserId,
            createdAt: room.createdAt,
            revision: room.revision,
            queue: [...room.queue],
            currentMediaId: room.playback.mediaId,
            playback: { ...room.playback },
            members: Array.from(room.members.values()).map((member) => ({
                id: member.userId,
                displayName: member.displayName,
                isHost: member.userId === room.hostUserId
            }))
        };
    }

    addMember(room, user, socketId) {
        let member = room.members.get(user.id);
        if (!member) {
            member = {
                userId: user.id,
                displayName: user.displayName || user.email.split("@")[0],
                socketIds: new Set()
            };
            room.members.set(user.id, member);
        }
        member.socketIds.add(socketId);
        this.roomIdBySocketId.set(socketId, room.id);
    }

    assertSocketNotInRoom(socketId) {
        if (this.roomIdBySocketId.has(socketId)) {
            throw new RoomError(
                "ALREADY_IN_ROOM",
                "Leave the current room before joining another"
            );
        }
    }

    assertRevision(room, expectedRevision) {
        if (
            expectedRevision !== undefined &&
            (!Number.isSafeInteger(expectedRevision) || expectedRevision < 0)
        ) {
            throw new RoomError("INVALID_REVISION", "Room revision is invalid");
        }
        if (expectedRevision !== undefined && expectedRevision !== room.revision) {
            throw new RoomError(
                "STALE_REVISION",
                "Room state has changed; refresh and try again"
            );
        }
    }

    validateMediaIds(mediaIds) {
        if (!Array.isArray(mediaIds)) {
            throw new RoomError("INVALID_QUEUE", "Queue must be a list of song IDs");
        }
        if (mediaIds.length > MAX_QUEUE_SIZE) {
            throw new RoomError("QUEUE_LIMIT", `A room queue can contain at most ${MAX_QUEUE_SIZE} songs`);
        }
        if (mediaIds.some((mediaId) => (
            typeof mediaId !== "string" ||
            !mediaId.trim() ||
            mediaId !== mediaId.trim() ||
            mediaId.length > MAX_MEDIA_ID_LENGTH
        ))) {
            throw new RoomError("INVALID_QUEUE", "Queue contains an invalid song ID");
        }
        if (new Set(mediaIds).size !== mediaIds.length) {
            throw new RoomError("DUPLICATE_SONG", "A song can only appear once in the room queue");
        }
    }

    allSocketIds(room) {
        return Array.from(room.members.values())
            .flatMap((member) => Array.from(member.socketIds));
    }

    deleteRoom(room) {
        this.roomsById.delete(room.id);
        this.roomIdByCode.delete(room.code);
        for (const socketId of this.allSocketIds(room)) {
            this.roomIdBySocketId.delete(socketId);
        }
    }
}

module.exports = {
    RoomError,
    RoomService
};
