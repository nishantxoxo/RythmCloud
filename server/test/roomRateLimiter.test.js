const test = require("node:test");
const assert = require("node:assert/strict");
const { RoomRateLimiter } = require("../src/realtime/roomRateLimiter");

test("limits repeated room creation per user while isolating other users", () => {
    let now = 0;
    const limiter = new RoomRateLimiter(() => now);

    for (let attempt = 0; attempt < 5; attempt += 1) {
        assert.equal(limiter.consume("host", "room:create"), true);
    }
    assert.equal(limiter.consume("host", "room:create"), false);
    assert.equal(limiter.consume("guest", "room:create"), true);

    now = 60_000;
    assert.equal(limiter.consume("host", "room:create"), true);
});

test("limits frequent playback position updates", () => {
    const limiter = new RoomRateLimiter();

    assert.equal(limiter.consume("host", "playback:position"), true);
    assert.equal(limiter.consume("host", "playback:position"), true);
    assert.equal(limiter.consume("host", "playback:position"), false);
    assert.equal(limiter.consume("guest", "playback:position"), true);
});
