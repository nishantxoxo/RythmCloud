require("dotenv").config();

const app = require("./app");
const prisma = require("./config/db");
const { createServer } = require("http");
const { createRoomSocket } = require("./realtime/roomSocket");

const PORT = 5000;
const httpServer = createServer(app);
createRoomSocket(httpServer);

async function startServer() {
    try {
        await prisma.$connect();
        console.log("Database connected");

        httpServer.listen(PORT, '0.0.0.0', () => {
            console.log(`Server running on port ${PORT}`);
        });
    } catch (error) {
        console.error("Database connection failed:", error.message);
        process.exitCode = 1;
    }
}

startServer();