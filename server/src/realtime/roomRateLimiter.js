const EVENT_RATE_LIMITS = {
    "room:create": { limit: 5, windowMs: 60_000 },
    "room:join": { limit: 12, windowMs: 60_000 },
    "room:leave": { limit: 12, windowMs: 60_000 },
    "room:close": { limit: 5, windowMs: 60_000 },
    "queue:add": { limit: 30, windowMs: 60_000 },
    "queue:remove": { limit: 30, windowMs: 60_000 },
    "queue:reorder": { limit: 30, windowMs: 60_000 },
    "playback:command": { limit: 60, windowMs: 60_000 },
    "playback:position": { limit: 2, windowMs: 1_000 }
};

class RoomRateLimiter {
    constructor(now = () => Date.now()) {
        this.now = now;
        this.buckets = new Map();
    }

    consume(userId, eventName) {
        const limit = EVENT_RATE_LIMITS[eventName];
        if (!limit) {
            return true;
        }

        const key = `${userId}:${eventName}`;
        const now = this.now();
        let bucket = this.buckets.get(key);
        if (!bucket || now - bucket.startedAt >= limit.windowMs) {
            if (bucket) {
                clearTimeout(bucket.cleanupTimer);
            }
            bucket = { startedAt: now, count: 0, cleanupTimer: null };
            bucket.cleanupTimer = setTimeout(() => {
                if (this.buckets.get(key) === bucket) {
                    this.buckets.delete(key);
                }
            }, limit.windowMs);
            bucket.cleanupTimer.unref();
            this.buckets.set(key, bucket);
        }

        if (bucket.count >= limit.limit) {
            return false;
        }
        bucket.count += 1;
        return true;
    }
}

module.exports = {
    EVENT_RATE_LIMITS,
    RoomRateLimiter
};
