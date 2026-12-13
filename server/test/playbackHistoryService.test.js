const test = require("node:test");
const assert = require("node:assert/strict");
const Module = require("node:module");

const prismaPath = require.resolve("../src/config/db");
const servicePath = require.resolve("../src/services/playbackHistoryService");

test("replayed offline progress uses the same server-side play timestamp", async () => {
    const previousPrismaModule = require.cache[prismaPath];
    const previousServiceModule = require.cache[servicePath];
    const upsertCalls = [];
    const prismaModule = new Module(prismaPath);
    prismaModule.filename = prismaPath;
    prismaModule.loaded = true;
    prismaModule.exports = {
        song: {
            findUnique: async () => ({ id: "database-song-id" })
        },
        playbackHistory: {
            upsert: async (args) => {
                upsertCalls.push(args);
                return {
                    positionMs: args.create.positionMs,
                    lastPlayedAt: args.update.lastPlayedAt ??
                        args.create.lastPlayedAt
                };
            }
        }
    };

    require.cache[prismaPath] = prismaModule;
    delete require.cache[servicePath];

    try {
        const { savePlaybackProgress } = require("../src/services/playbackHistoryService");
        const lastPlayedAt = "2026-12-13T10:00:00.000Z";
        await savePlaybackProgress("user-1", "track-1", 5000, true, lastPlayedAt);
        await savePlaybackProgress("user-1", "track-1", 5000, true, lastPlayedAt);

        assert.equal(upsertCalls.length, 2);
        assert.deepEqual(
            upsertCalls.map((call) => call.where.userId_songId),
            [
                { userId: "user-1", songId: "database-song-id" },
                { userId: "user-1", songId: "database-song-id" }
            ]
        );
        assert.equal(upsertCalls[0].create.lastPlayedAt.toISOString(), lastPlayedAt);
        assert.equal(upsertCalls[0].update.lastPlayedAt.toISOString(), lastPlayedAt);
        assert.equal(upsertCalls[1].create.lastPlayedAt.toISOString(), lastPlayedAt);
        assert.equal(upsertCalls[1].update.lastPlayedAt.toISOString(), lastPlayedAt);
    } finally {
        delete require.cache[servicePath];
        if (previousServiceModule) require.cache[servicePath] = previousServiceModule;
        if (previousPrismaModule) require.cache[prismaPath] = previousPrismaModule;
        else delete require.cache[prismaPath];
    }
});
