const test = require("node:test");
const assert = require("node:assert/strict");
const { RoomError, RoomService } = require("../src/rooms/roomService");

const user = (id, displayName = id) => ({
    id,
    email: `${id}@example.com`,
    displayName
});

test("creates private invite rooms and joins authenticated members by code", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host", "Host"), "host-socket");
    const joined = rooms.join(user("guest", "Guest"), "guest-socket", host.code);

    assert.match(host.code, /^[A-F0-9]{8}$/);
    assert.equal(joined.id, host.id);
    assert.equal(joined.members.length, 2);
    assert.deepEqual(
        joined.members.map((member) => member.isHost),
        [true, false]
    );
    assert.equal(rooms.getRoomIdForSocket("guest-socket"), host.id);
});

test("rejects unknown invite codes and sockets attempting multiple rooms", () => {
    const rooms = new RoomService();
    rooms.create(user("host"), "host-socket");

    assert.throws(
        () => rooms.join(user("guest"), "guest-socket", "00000000"),
        (error) => error instanceof RoomError && error.code === "ROOM_NOT_FOUND"
    );
    assert.throws(
        () => rooms.join(user("host"), "host-socket", "00000000"),
        (error) => error instanceof RoomError && error.code === "ALREADY_IN_ROOM"
    );
});

test("only the host can close a room, and host departure closes it", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket", host.code);

    assert.throws(
        () => rooms.close("guest", host.id),
        (error) => error instanceof RoomError && error.code === "HOST_ONLY"
    );

    const departure = rooms.leave("host-socket");
    assert.equal(departure.roomClosed, true);
    assert.deepEqual(departure.socketIds, ["guest-socket"]);
    assert.throws(
        () => rooms.join(user("another"), "another-socket", host.code),
        (error) => error instanceof RoomError && error.code === "ROOM_NOT_FOUND"
    );
});

test("removes a participant without closing the host room", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket", host.code);

    const departure = rooms.leave("guest-socket");

    assert.equal(departure.roomClosed, false);
    assert.equal(departure.memberRemoved, true);
    assert.deepEqual(departure.room.members.map((member) => member.id), ["host"]);
});

test("cleans up a room and its invite code when its host leaves", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    const departure = rooms.leave("host-socket");

    assert.equal(departure.roomClosed, true);
    assert.equal(rooms.getRoomIdForSocket("host-socket"), null);
    assert.throws(
        () => rooms.join(user("guest"), "guest-socket", host.code),
        (error) => error instanceof RoomError && error.code === "ROOM_NOT_FOUND"
    );
});

test("removes a user from the room only after their last socket leaves", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket-1", host.code);
    rooms.join(user("guest"), "guest-socket-2", host.code);

    const firstDeparture = rooms.leave("guest-socket-1");
    assert.equal(firstDeparture.memberRemoved, false);
    assert.equal(firstDeparture.room.members.length, 2);

    const secondDeparture = rooms.leave("guest-socket-2");
    assert.equal(secondDeparture.memberRemoved, true);
    assert.equal(secondDeparture.room.members.length, 1);
});

test("only the host can update the shared queue", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket", host.code);

    assert.throws(
        () => rooms.setQueue("guest", host.id, ["song-1"]),
        (error) => error instanceof RoomError && error.code === "HOST_ONLY"
    );

    const updated = rooms.setQueue("host", host.id, ["song-1", "song-2"]);
    assert.deepEqual(updated.queue, ["song-1", "song-2"]);
    assert.equal(updated.currentMediaId, "song-1");

    const reordered = rooms.setQueue("host", host.id, ["song-2", "song-1"]);
    assert.deepEqual(reordered.queue, ["song-2", "song-1"]);
    assert.equal(reordered.currentMediaId, "song-1");
});

test("rejects unauthorized and malformed queue updates", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket", host.code);

    assert.throws(
        () => rooms.setQueue("outsider", host.id, ["song-1"]),
        (error) => error instanceof RoomError && error.code === "NOT_A_MEMBER"
    );
    assert.throws(
        () => rooms.setQueue("host", host.id, "song-1"),
        (error) => error instanceof RoomError && error.code === "INVALID_QUEUE"
    );
    assert.throws(
        () => rooms.setQueue("host", host.id, ["song-1", "song-1"]),
        (error) => error instanceof RoomError && error.code === "DUPLICATE_SONG"
    );
    assert.throws(
        () => rooms.setQueue("host", host.id, [" "]),
        (error) => error instanceof RoomError && error.code === "INVALID_QUEUE"
    );
});

test("rejects stale room revisions without applying the command", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    const initialRevision = host.revision;

    const updated = rooms.setQueue(
        "host",
        host.id,
        ["song-1"],
        initialRevision
    );
    assert.equal(updated.revision, initialRevision + 1);
    const playing = rooms.setPlayback(
        "host",
        host.id,
        { action: "play" },
        updated.revision
    );
    assert.equal(playing.revision, updated.revision + 1);
    assert.throws(
        () => rooms.setQueue("host", host.id, ["song-2"], initialRevision),
        (error) => error instanceof RoomError && error.code === "STALE_REVISION"
    );
    assert.deepEqual(rooms.getRoomForSocket("host-socket").queue, ["song-1"]);
    assert.throws(
        () => rooms.setPlaybackPosition(
            "host",
            host.id,
            1_000,
            updated.revision
        ),
        (error) => error instanceof RoomError && error.code === "STALE_REVISION"
    );
    assert.throws(
        () => rooms.setPlayback("host", host.id, { action: "play" }, -1),
        (error) => error instanceof RoomError && error.code === "INVALID_REVISION"
    );
});

test("host playback commands update the authoritative track and position", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.setQueue("host", host.id, ["song-1", "song-2", "song-3"]);

    const playing = rooms.setPlayback("host", host.id, {
        action: "play",
        mediaId: "song-2",
        positionMs: 1200
    });
    assert.deepEqual(playing.playback, {
        mediaId: "song-2",
        isPlaying: true,
        positionMs: 1200,
        updatedAt: playing.playback.updatedAt
    });
    const positionUpdate = rooms.setPlaybackPosition("host", host.id, 3200);
    assert.equal(positionUpdate.playback.positionMs, 3200);

    const paused = rooms.setPlayback("host", host.id, {
        action: "pause",
        positionMs: 2400
    });
    assert.equal(paused.playback.isPlaying, false);
    assert.equal(paused.playback.positionMs, 2400);

    const sought = rooms.setPlayback("host", host.id, {
        action: "seek",
        positionMs: 8000
    });
    assert.equal(sought.playback.positionMs, 8000);

    const next = rooms.setPlayback("host", host.id, { action: "next" });
    assert.equal(next.currentMediaId, "song-3");
    assert.equal(next.playback.positionMs, 0);

    const previous = rooms.setPlayback("host", host.id, { action: "previous" });
    assert.equal(previous.currentMediaId, "song-2");
});

test("rejects guest playback commands, missing tracks, and playback without a queue", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket", host.code);

    assert.throws(
        () => rooms.setPlayback("host", host.id, { action: "play" }),
        (error) => error instanceof RoomError && error.code === "QUEUE_EMPTY"
    );

    rooms.setQueue("host", host.id, ["song-1"]);
    assert.throws(
        () => rooms.setPlayback("guest", host.id, { action: "pause" }),
        (error) => error instanceof RoomError && error.code === "HOST_ONLY"
    );
    assert.throws(
        () => rooms.setPlaybackPosition("guest", host.id, 1000),
        (error) => error instanceof RoomError && error.code === "HOST_ONLY"
    );
    assert.throws(
        () => rooms.setPlayback("host", host.id, {
            action: "play",
            mediaId: "not-queued"
        }),
        (error) => error instanceof RoomError && error.code === "SONG_NOT_IN_QUEUE"
    );
    assert.throws(
        () => rooms.setPlayback("host", host.id, {
            action: "seek",
            positionMs: -1
        }),
        (error) => error instanceof RoomError && error.code === "INVALID_POSITION"
    );
});

test("keeps a disconnected host recoverable until the grace period expires", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket", host.code);

    const suspended = rooms.suspend("host-socket");
    assert.equal(suspended.suspended, true);
    assert.equal(suspended.roomId, host.id);

    const rejoined = rooms.join(user("host"), "host-reconnected-socket", host.code);
    assert.equal(rejoined.members.find((member) => member.id === "host").isHost, true);
    assert.equal(
        rooms.expireSuspendedMember(host.id, "host").expired,
        false
    );
    assert.equal(rooms.getRoomIdForSocket("host-reconnected-socket"), host.id);
});

test("expires disconnected guests and closes rooms when the host grace period expires", () => {
    const rooms = new RoomService();
    const host = rooms.create(user("host"), "host-socket");
    rooms.join(user("guest"), "guest-socket", host.code);

    rooms.suspend("guest-socket");
    const guestExpired = rooms.expireSuspendedMember(host.id, "guest");
    assert.equal(guestExpired.expired, true);
    assert.equal(guestExpired.roomClosed, false);
    assert.deepEqual(guestExpired.room.members.map((member) => member.id), ["host"]);

    rooms.suspend("host-socket");
    const hostExpired = rooms.expireSuspendedMember(host.id, "host");
    assert.equal(hostExpired.expired, true);
    assert.equal(hostExpired.roomClosed, true);
    assert.deepEqual(hostExpired.socketIds, []);
});
