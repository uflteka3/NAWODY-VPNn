"use strict";

const http = require("node:http");

const PORT = Number.parseInt(process.env.PORT || "10000", 10);
const HOST = "0.0.0.0";

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store",
    "x-content-type-options": "nosniff"
  });
  res.end(body);
}

const server = http.createServer((req, res) => {
  const url = new URL(req.url || "/", "http://localhost");

  if (req.method === "GET" && url.pathname === "/health") {
    return sendJson(res, 200, {
      status: "ok",
      service: "nawody-api",
      timestamp: new Date().toISOString()
    });
  }

  if (req.method === "GET" && url.pathname === "/api/v1/info") {
    return sendJson(res, 200, {
      name: "NAWODY VPN API",
      apiVersion: 1,
      stage: "foundation",
      capabilities: {
        health: true,
        publicCatalog: false,
        userAccounts: false,
        profileSync: false,
        vpnRelay: false
      },
      notice: "This API manages app metadata only. It is not a VPN server or traffic relay."
    });
  }

  return sendJson(res, 404, {
    error: "not_found",
    message: "Endpoint not found"
  });
});

server.listen(PORT, HOST, () => {
  console.log(`NAWODY API listening on ${HOST}:${PORT}`);
});

function shutdown(signal) {
  console.log(`Received ${signal}; shutting down`);
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(1), 10000).unref();
}

process.on("SIGTERM", () => shutdown("SIGTERM"));
process.on("SIGINT", () => shutdown("SIGINT"));
