const jwt = require("jsonwebtoken");
const { getJwtSecret } = require("../services/authService");
const prisma = require("../config/db");
const { RoomError, RoomService } = require("../rooms/roomService");
const { RoomRateLimiter } = require("./roomRateLimiter");

const ROOM_EVENT_PREFIX = "listening-room:";

const getAcknowledgement = (args) => (
    typeof args[args.length - 1] === "function"
        ? args[args.length - 1]
        : () => {}
);

const createRoomSocket = (httpServer) => {
    const { Server } = require("socket.io");
    const io = new Server(httpServer, {
        cors: { origin: "*" },
        maxHttpBufferSize: 64 * 1024
    });
    const roomService = new RoomService();
    const rateLimiter = new RoomRateLimiter();
    const suspendedMemberTimers = new Map();
    const RECONNECT_GRACE_PERIOD_MS = 30_000;

    io.use(async (socket, next) => {
        const token = socket.handshake.auth?.token;
        if (typeof token !== "string" || !token) {
            return next(new Error("Authentication required"));
        }

        try {
            const payload = jwt.verify(token, getJwtSecret());
            if (typeof payload !== "object" || typeof payload.sub !== "string") {
                return next(new Error("Invalid authentication token"));
            }

            const user = await prisma.user.findUnique({
                where: { id: payload.sub },
                select: { id: true, email: true, displayName: true }
            });
            if (!user) {
                return next(new Error("User no longer exists"));
            }

            socket.data.accessToken = token;
            socket.data.user = user;
            return next();
        } catch (error) {
            return next(new Error(
                error.name === "TokenExpiredError"
                    ? "Authentication token expired"
                    : "Invalid authentication token"
            ));
        }
    });

    const emitRoomState = (room) => {
        io.to(`${ROOM_EVENT_PREFIX}${room.id}`).emit("room:state", room);
    };

    const resolveActiveRoom = (socket) => {
        const roomId = roomService.getRoomIdForSocket(socket.id);
        if (!roomId) {
            throw new RoomError("NOT_IN_ROOM", "Join a listening room first");
        }
        return roomId;
    };

    const getExpectedRevision = (payload) => {
        const revision = payload.expectedRevision;
        if (revision === undefined) {
            throw new RoomError(
                "INVALID_REVISION",
                "Room revision is required for this command"
            );
        }
        if (
            !Number.isSafeInteger(revision) ||
            revision < 0
        ) {
            throw new RoomError("INVALID_REVISION", "Room revision is invalid");
        }
        return revision;
    };

    const validateSongIds = async (mediaIds) => {
        roomService.validateMediaIds(mediaIds);
        const songs = await prisma.song.findMany({
            where: { mediaId: { in: mediaIds } },
            select: { mediaId: true }
        });
        const validIds = new Set(songs.map((song) => song.mediaId));
        if (mediaIds.some((mediaId) => !validIds.has(mediaId))) {
            throw new RoomError("SONG_NOT_FOUND", "Queue contains a song that does not exist");
        }
        return mediaIds;
    };

    const emitClosed = (roomId, socketIds, reason) => {
        const socketRoom = `${ROOM_EVENT_PREFIX}${roomId}`;
        const timerPrefix = `${roomId}:`;
        for (const [key, timer] of suspendedMemberTimers) {
            if (key.startsWith(timerPrefix)) {
                clearTimeout(timer);
                suspendedMemberTimers.delete(key);
            }
        }
        io.to(socketRoom).emit("room:closed", { roomId, reason });
        io.in(socketRoom).socketsLeave(socketRoom);
        for (const socketId of socketIds) {
            const socket = io.sockets.sockets.get(socketId);
            if (socket) {
                socket.data.roomId = null;
            }
        }
    };

    const disconnectTimerKey = (roomId, userId) => `${roomId}:${userId}`;
    const clearDisconnectTimer = (roomId, userId) => {
        const key = disconnectTimerKey(roomId, userId);
        const timer = suspendedMemberTimers.get(key);
        if (timer) {
            clearTimeout(timer);
            suspendedMemberTimers.delete(key);
        }
    };
    const scheduleMemberExpiry = (roomId, userId) => {
        clearDisconnectTimer(roomId, userId);
        const timer = setTimeout(() => {
            suspendedMemberTimers.delete(disconnectTimerKey(roomId, userId));
            const result = roomService.expireSuspendedMember(roomId, userId);
            if (!result.expired) {
                return;
            }
            if (result.roomClosed) {
                emitClosed(roomId, result.socketIds, "host_disconnected");
                return;
            }
            const socketRoom = `${ROOM_EVENT_PREFIX}${roomId}`;
            io.to(socketRoom).emit("room:member_left", { userId });
            emitRoomState(result.room);
        }, RECONNECT_GRACE_PERIOD_MS);
        timer.unref();
        suspendedMemberTimers.set(disconnectTimerKey(roomId, userId), timer);
    };

    io.on("connection", (socket) => {
        const runAuthenticated = (eventName, handler) => {
            socket.on(eventName, async (...args) => {
                const acknowledge = getAcknowledgement(args);
                const payload = args[0] && typeof args[0] === "object"
                    ? args[0]
                    : {};
                try {
                    const verified = jwt.verify(
                        socket.data.accessToken,
                        getJwtSecret()
                    );
                    if (verified.sub !== socket.data.user.id) {
                        throw new RoomError(
                            "AUTHENTICATION_REQUIRED",
                            "Authentication required"
                        );
                    }
                    if (!rateLimiter.consume(socket.data.user.id, eventName)) {
                        throw new RoomError(
                            "RATE_LIMITED",
                            "Too many room commands; try again shortly"
                        );
                    }
                    const result = await handler(payload);
                    acknowledge({ ok: true, ...result });
                } catch (error) {
                    const code = error instanceof RoomError
                        ? error.code
                        : error.name === "TokenExpiredError"
                            ? "TOKEN_EXPIRED"
                            : "ROOM_ERROR";
                    const message = error instanceof RoomError
                        ? error.message
                        : code === "TOKEN_EXPIRED"
                            ? "Authentication token expired"
                            : "Room operation failed";
                    let currentRoom;
                    if (
                        code === "STALE_REVISION" &&
                        roomService.getRoomIdForSocket(socket.id)
                    ) {
                        currentRoom = roomService.getRoomForSocket(socket.id);
                    }
                    acknowledge({
                        ok: false,
                        error: { code, message },
                        ...(currentRoom ? { room: currentRoom } : {})
                    });
                    socket.emit("room:error", { code, message });
                    if (code === "TOKEN_EXPIRED") {
                        socket.disconnect(true);
                    } else if (!(error instanceof RoomError)) {
                        console.error(`Room event ${eventName} failed:`, error);
                    }
                }
            });
        };

        runAuthenticated("room:create", () => {
            const room = roomService.create(socket.data.user, socket.id);
            socket.data.roomId = room.id;
            socket.join(`${ROOM_EVENT_PREFIX}${room.id}`);
            emitRoomState(room);
            return { room };
        });

        runAuthenticated("room:join", ({ code } = {}) => {
            if (typeof code !== "string" || !/^[A-Fa-f0-9]{8}$/.test(code.trim())) {
                throw new RoomError("INVALID_CODE", "Enter a valid 8-character room code");
            }
            const room = roomService.join(
                socket.data.user,
                socket.id,
                code.trim().toUpperCase()
            );
            clearDisconnectTimer(room.id, socket.data.user.id);
            socket.data.roomId = room.id;
            socket.join(`${ROOM_EVENT_PREFIX}${room.id}`);
            emitRoomState(room);
            return { room };
        });

        runAuthenticated("room:leave", () => {
            const result = roomService.leave(socket.id);
            if (!result.left) {
                socket.data.roomId = null;
                return { left: false };
            }

            const socketRoom = `${ROOM_EVENT_PREFIX}${result.roomId}`;
            if (result.roomClosed) {
                emitClosed(result.roomId, result.socketIds, "host_left");
            } else {
                socket.leave(socketRoom);
                if (result.memberRemoved) {
                    io.to(socketRoom).emit("room:member_left", {
                        userId: result.removedUserId
                    });
                }
                emitRoomState(result.room);
            }
            socket.data.roomId = null;
            return { left: true };
        });

        runAuthenticated("room:close", (payload = {}) => {
            const { roomId } = payload;
            if (typeof roomId !== "string" || roomId !== socket.data.roomId) {
                throw new RoomError("NOT_A_MEMBER", "You are not in this room");
            }
            const result = roomService.close(
                socket.data.user.id,
                roomId,
                getExpectedRevision(payload)
            );
            emitClosed(roomId, result.socketIds, "host_closed");
            return { closed: true };
        });

        runAuthenticated("queue:add", async (payload = {}) => {
            const { mediaId } = payload;
            const roomId = resolveActiveRoom(socket);
            roomService.assertHost(socket.data.user.id, roomId);
            if (typeof mediaId !== "string" || !mediaId.trim()) {
                throw new RoomError("INVALID_SONG", "Song mediaId is required");
            }
            const expectedRevision = getExpectedRevision(payload);
            const room = roomService.getRoomForSocket(socket.id);
            const mediaIds = [...room.queue, mediaId.trim()];
            await validateSongIds(mediaIds);
            const updatedRoom = roomService.setQueue(
                socket.data.user.id,
                roomId,
                mediaIds,
                expectedRevision
            );
            emitRoomState(updatedRoom);
            return { room: updatedRoom };
        });

        runAuthenticated("queue:remove", async (payload = {}) => {
            const { mediaId } = payload;
            const roomId = resolveActiveRoom(socket);
            roomService.assertHost(socket.data.user.id, roomId);
            if (typeof mediaId !== "string" || !mediaId.trim()) {
                throw new RoomError("INVALID_SONG", "Song mediaId is required");
            }
            const expectedRevision = getExpectedRevision(payload);
            const room = roomService.getRoomForSocket(socket.id);
            if (!room.queue.includes(mediaId.trim())) {
                throw new RoomError("SONG_NOT_IN_QUEUE", "Song is not in the shared queue");
            }
            const mediaIds = room.queue.filter((queuedId) => queuedId !== mediaId.trim());
            const updatedRoom = roomService.setQueue(
                socket.data.user.id,
                roomId,
                mediaIds,
                expectedRevision
            );
            emitRoomState(updatedRoom);
            return { room: updatedRoom };
        });

        runAuthenticated("queue:reorder", async (payload = {}) => {
            const { mediaIds } = payload;
            const roomId = resolveActiveRoom(socket);
            roomService.assertHost(socket.data.user.id, roomId);
            const expectedRevision = getExpectedRevision(payload);
            const room = roomService.getRoomForSocket(socket.id);
            await validateSongIds(mediaIds);
            if (
                mediaIds.length !== room.queue.length ||
                mediaIds.some((mediaId) => !room.queue.includes(mediaId))
            ) {
                throw new RoomError(
                    "INVALID_ORDER",
                    "Reorder must include every queued song exactly once"
                );
            }
            const updatedRoom = roomService.setQueue(
                socket.data.user.id,
                roomId,
                mediaIds,
                expectedRevision
            );
            emitRoomState(updatedRoom);
            return { room: updatedRoom };
        });

        runAuthenticated("playback:command", (payload = {}) => {
            const { action, mediaId, positionMs } = payload;
            const roomId = resolveActiveRoom(socket);
            const expectedRevision = getExpectedRevision(payload);
            if (
                !["play", "pause", "seek", "next", "previous"].includes(action)
            ) {
                throw new RoomError(
                    "INVALID_PLAYBACK_ACTION",
                    "Unsupported playback action"
                );
            }
            if (
                positionMs !== undefined &&
                (!Number.isSafeInteger(positionMs) || positionMs < 0)
            ) {
                throw new RoomError(
                    "INVALID_POSITION",
                    "Playback position must be a non-negative integer"
                );
            }
            if (action === "seek" && positionMs === undefined) {
                throw new RoomError("INVALID_POSITION", "Seek requires a playback position");
            }
            if (mediaId !== undefined && typeof mediaId !== "string") {
                throw new RoomError("INVALID_SONG", "Song mediaId must be a string");
            }

            const room = roomService.setPlayback(
                socket.data.user.id,
                roomId,
                { action, mediaId, positionMs },
                expectedRevision
            );
            emitRoomState(room);
            return { room };
        });

        runAuthenticated("playback:position", (payload = {}) => {
            const { positionMs } = payload;
            const roomId = resolveActiveRoom(socket);
            const expectedRevision = getExpectedRevision(payload);
            if (!Number.isSafeInteger(positionMs) || positionMs < 0) {
                throw new RoomError(
                    "INVALID_POSITION",
                    "Playback position must be a non-negative integer"
                );
            }
            const room = roomService.setPlaybackPosition(
                socket.data.user.id,
                roomId,
                positionMs,
                expectedRevision
            );
            emitRoomState(room);
            return { room };
        });

        socket.on("disconnect", (reason) => {
            if (
                reason === "client namespace disconnect" ||
                reason === "server namespace disconnect"
            ) {
                const result = roomService.leave(socket.id);
                if (!result.left) {
                    return;
                }
                if (result.roomClosed) {
                    emitClosed(result.roomId, result.socketIds, "host_disconnected");
                } else {
                    if (result.memberRemoved) {
                        io.to(`${ROOM_EVENT_PREFIX}${result.roomId}`).emit(
                            "room:member_left",
                            { userId: result.removedUserId }
                        );
                    }
                    emitRoomState(result.room);
                }
                return;
            }

            const result = roomService.suspend(socket.id);
            if (result.suspended) {
                scheduleMemberExpiry(result.roomId, result.userId);
            }
        });
    });

    return io;
};

module.exports = {
    createRoomSocket
};
