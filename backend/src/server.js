"use strict";

const http = require("node:http");
const { Pool } = require("pg");
const {
  ACCESS_TTL_SECONDS, REFRESH_TTL_DAYS, PASSWORD_MIN, PASSWORD_MAX,
  hashPassword, verifyPassword, signAccessToken, issueRefreshToken,
  sha256, bearer, validEmail, validPassword, randomUUID
} = require("./auth");

const PORT = Number.parseInt(process.env.PORT || "10000", 10);
const HOST = "0.0.0.0";
const JWT_SECRET = process.env.JWT_SECRET || "";
const DATABASE_URL = process.env.DATABASE_URL || "";
const BODY_LIMIT = 600 * 1024;
const pool = DATABASE_URL ? new Pool({
  connectionString: DATABASE_URL,
  max: 5,
  idleTimeoutMillis: 30000,
  connectionTimeoutMillis: 5000
}) : null;

const rateBuckets = new Map();
function rateLimit(req, res, key, limit = 12, windowMs = 15 * 60 * 1000) {
  // Render's reverse proxy supplies the originating client address here.
  // Use the first hop, not req.socket.remoteAddress (which is the proxy).
  const forwarded = req.headers["x-forwarded-for"];
  const forwardedValue = Array.isArray(forwarded) ? forwarded[0] : forwarded;
  const clientIp = typeof forwardedValue === "string"
    ? forwardedValue.split(",")[0].trim()
    : "";
  const ip = clientIp || req.socket.remoteAddress || "unknown";
  const now = Date.now();
  const bucketKey = ip + ":" + key;
  let bucket = rateBuckets.get(bucketKey);
  if (!bucket || bucket.resetAt <= now) bucket = { count: 0, resetAt: now + windowMs };
  bucket.count++;
  rateBuckets.set(bucketKey, bucket);
  if (rateBuckets.size > 5000) {
    for (const [k, v] of rateBuckets) if (v.resetAt <= now) rateBuckets.delete(k);
  }
  if (bucket.count > limit) {
    sendJson(res, 429, { error: "rate_limited", message: "Trop de tentatives. Réessaie plus tard." });
    return false;
  }
  return true;
}

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
    "referrer-policy": "no-referrer"
  });
  res.end(body);
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    let data = "";
    req.on("data", chunk => {
      data += chunk;
      if (Buffer.byteLength(data) > BODY_LIMIT) {
        reject(Object.assign(new Error("Payload too large"), { statusCode: 413 }));
        req.destroy();
      }
    });
    req.on("end", () => {
      if (!data) return resolve({});
      try {
        const value = JSON.parse(data);
        if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("Invalid JSON object");
        resolve(value);
      } catch {
        reject(Object.assign(new Error("JSON invalide"), { statusCode: 400 }));
      }
    });
    req.on("error", reject);
  });
}

function requireDatabase(res) {
  if (pool) return true;
  sendJson(res, 503, { error: "database_unavailable", message: "Service de comptes temporairement indisponible." });
  return false;
}

function issueTokens(userId, refreshToken) {
  return {
    tokenType: "Bearer",
    accessToken: signAccessToken(userId, JWT_SECRET),
    expiresIn: ACCESS_TTL_SECONDS,
    refreshToken,
    refreshExpiresIn: REFRESH_TTL_DAYS * 24 * 60 * 60
  };
}

async function createSession(userId) {
  const refreshToken = issueRefreshToken();
  const expiresAt = new Date(Date.now() + REFRESH_TTL_DAYS * 86400000);
  await pool.query(
    "INSERT INTO nawody_sessions (user_id, token_hash, expires_at) VALUES ($1, $2, $3)",
    [userId, sha256(refreshToken), expiresAt]
  );
  return issueTokens(userId, refreshToken);
}

function validEncryptedEnvelope(value) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return false;
  if (value.version !== 1 || value.algorithm !== "AES-256-GCM") return false;
  if (typeof value.nonce !== "string" || typeof value.ciphertext !== "string") return false;
  if (!/^[A-Za-z0-9_-]+$/.test(value.nonce) || !/^[A-Za-z0-9_-]+$/.test(value.ciphertext)) return false;
  const nonce = Buffer.from(value.nonce, "base64url");
  const ciphertext = Buffer.from(value.ciphertext, "base64url");
  return nonce.length === 12 && ciphertext.length >= 16 && ciphertext.length <= 512 * 1024;
}

async function handle(req, res) {
  const url = new URL(req.url || "/", "http://localhost");
  const path = url.pathname;

  if (req.method === "GET" && path === "/health") {
    let database = false;
    if (pool) {
      try { await pool.query("SELECT 1"); database = true; } catch {}
    }
    return sendJson(res, 200, { status: "ok", service: "nawody-api", database, timestamp: new Date().toISOString() });
  }

  if (req.method === "GET" && path === "/api/v1/info") {
    return sendJson(res, 200, {
      name: "NAWODY VPN API",
      apiVersion: 1,
      stage: "accounts-and-encrypted-profile-sync",
      capabilities: { health: true, userAccounts: Boolean(pool), profileSync: Boolean(pool), clientSideEncryptionRequired: true, vpnRelay: false },
      notice: "This API is not a VPN server or traffic relay. Profile payloads must be encrypted by the client before upload."
    });
  }

  if (path.startsWith("/api/v1/auth/") && !rateLimit(req, res, path, path.endsWith("/login") ? 8 : 12)) return;
  if (!requireDatabase(res) && path.startsWith("/api/v1/")) return;
  if (!JWT_SECRET || Buffer.byteLength(JWT_SECRET) < 32) {
    if (path.startsWith("/api/v1/")) return sendJson(res, 503, { error: "server_misconfigured", message: "Authentification indisponible." });
  }

  if (req.method === "POST" && path === "/api/v1/auth/register") {
    const body = await readBody(req);
    const email = typeof body.email === "string" ? body.email.trim().toLowerCase() : "";
    if (!validEmail(email)) return sendJson(res, 400, { error: "invalid_email", message: "Adresse e-mail invalide." });
    if (!validPassword(body.password)) return sendJson(res, 400, { error: "invalid_password", message: "Le mot de passe doit contenir entre " + PASSWORD_MIN + " et " + PASSWORD_MAX + " caractères." });
    const passwordHash = await hashPassword(body.password);
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      const inserted = await client.query(
        "INSERT INTO nawody_users (email, password_hash) VALUES ($1, $2) ON CONFLICT (email) DO NOTHING RETURNING id, email, created_at",
        [email, passwordHash]
      );
      if (!inserted.rowCount) {
        await client.query("ROLLBACK");
        return sendJson(res, 409, { error: "account_exists", message: "Un compte existe déjà pour cette adresse." });
      }
      const user = inserted.rows[0];
      const refreshToken = issueRefreshToken();
      await client.query(
        "INSERT INTO nawody_sessions (user_id, token_hash, expires_at) VALUES ($1, $2, $3)",
        [user.id, sha256(refreshToken), new Date(Date.now() + REFRESH_TTL_DAYS * 86400000)]
      );
      await client.query("COMMIT");
      return sendJson(res, 201, { user: { id: user.id, email: user.email, createdAt: user.created_at }, ...issueTokens(user.id, refreshToken) });
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
    } finally { client.release(); }
  }

  if (req.method === "POST" && path === "/api/v1/auth/login") {
    const body = await readBody(req);
    const email = typeof body.email === "string" ? body.email.trim().toLowerCase() : "";
    if (!validEmail(email) || typeof body.password !== "string" || body.password.length > PASSWORD_MAX) {
      return sendJson(res, 401, { error: "invalid_credentials", message: "Adresse e-mail ou mot de passe incorrect." });
    }
    const result = await pool.query("SELECT id, email, password_hash, created_at FROM nawody_users WHERE email = $1", [email]);
    const user = result.rows[0];
    const valid = user ? await verifyPassword(body.password, user.password_hash) : false;
    if (!valid) return sendJson(res, 401, { error: "invalid_credentials", message: "Adresse e-mail ou mot de passe incorrect." });
    const tokens = await createSession(user.id);
    return sendJson(res, 200, { user: { id: user.id, email: user.email, createdAt: user.created_at }, ...tokens });
  }

  if (req.method === "POST" && path === "/api/v1/auth/refresh") {
    const body = await readBody(req);
    if (typeof body.refreshToken !== "string" || body.refreshToken.length > 128) return sendJson(res, 401, { error: "invalid_refresh_token" });
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      const old = await client.query(
        "SELECT id, user_id FROM nawody_sessions WHERE token_hash = $1 AND revoked_at IS NULL AND expires_at > NOW() FOR UPDATE",
        [sha256(body.refreshToken)]
      );
      if (!old.rowCount) {
        await client.query("ROLLBACK");
        return sendJson(res, 401, { error: "invalid_refresh_token" });
      }
      const nextToken = issueRefreshToken();
      await client.query("UPDATE nawody_sessions SET revoked_at = NOW() WHERE id = $1", [old.rows[0].id]);
      await client.query(
        "INSERT INTO nawody_sessions (user_id, token_hash, expires_at) VALUES ($1, $2, $3)",
        [old.rows[0].user_id, sha256(nextToken), new Date(Date.now() + REFRESH_TTL_DAYS * 86400000)]
      );
      await client.query("COMMIT");
      return sendJson(res, 200, issueTokens(old.rows[0].user_id, nextToken));
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
    } finally { client.release(); }
  }

  if (req.method === "POST" && path === "/api/v1/auth/logout") {
    const body = await readBody(req);
    if (typeof body.refreshToken === "string" && body.refreshToken.length <= 128) {
      await pool.query("UPDATE nawody_sessions SET revoked_at = NOW() WHERE token_hash = $1 AND revoked_at IS NULL", [sha256(body.refreshToken)]);
    }
    return sendJson(res, 200, { status: "ok" });
  }

  if (req.method === "GET" && path === "/api/v1/me") {
    const auth = bearer(req, JWT_SECRET);
    if (!auth) return sendJson(res, 401, { error: "unauthorized" });
    const result = await pool.query("SELECT id, email, created_at FROM nawody_users WHERE id = $1", [auth.userId]);
    if (!result.rowCount) return sendJson(res, 401, { error: "unauthorized" });
    const user = result.rows[0];
    return sendJson(res, 200, { user: { id: user.id, email: user.email, createdAt: user.created_at } });
  }

  if (path.startsWith("/api/v1/profiles")) {
    const auth = bearer(req, JWT_SECRET);
    if (!auth) return sendJson(res, 401, { error: "unauthorized" });
    if (req.method === "GET" && path === "/api/v1/profiles") {
      const result = await pool.query(
        "SELECT id, encrypted_payload, updated_at FROM nawody_profiles WHERE user_id = $1 ORDER BY updated_at DESC LIMIT 128",
        [auth.userId]
      );
      return sendJson(res, 200, { profiles: result.rows.map(row => ({ id: row.id, encryptedProfile: row.encrypted_payload, updatedAt: row.updated_at })) });
    }
    const match = /^\/api\/v1\/profiles\/([0-9a-f-]{36})$/.exec(path);
    if (match && req.method === "PUT") {
      const body = await readBody(req);
      if (!validEncryptedEnvelope(body.encryptedProfile)) {
        return sendJson(res, 400, { error: "invalid_encrypted_profile", message: "Profil chiffré invalide. AES-256-GCM requis." });
      }
      const id = match[1];
      const count = await pool.query("SELECT COUNT(*)::int AS count FROM nawody_profiles WHERE user_id = $1", [auth.userId]);
      const exists = await pool.query("SELECT 1 FROM nawody_profiles WHERE id = $1 AND user_id = $2", [id, auth.userId]);
      if (!exists.rowCount && count.rows[0].count >= 128) return sendJson(res, 409, { error: "profile_limit_reached" });
      const result = await pool.query(
        "INSERT INTO nawody_profiles (id, user_id, encrypted_payload) VALUES ($1, $2, $3::jsonb) ON CONFLICT (id) DO UPDATE SET encrypted_payload = EXCLUDED.encrypted_payload, updated_at = NOW() WHERE nawody_profiles.user_id = EXCLUDED.user_id RETURNING id, updated_at",
        [id, auth.userId, JSON.stringify(body.encryptedProfile)]
      );
      if (!result.rowCount) return sendJson(res, 404, { error: "profile_not_found" });
      return sendJson(res, 200, { id: result.rows[0].id, updatedAt: result.rows[0].updated_at });
    }
    if (match && req.method === "DELETE") {
      const result = await pool.query("DELETE FROM nawody_profiles WHERE id = $1 AND user_id = $2 RETURNING id", [match[1], auth.userId]);
      return result.rowCount ? sendJson(res, 200, { status: "deleted" }) : sendJson(res, 404, { error: "profile_not_found" });
    }
  }

  return sendJson(res, 404, { error: "not_found", message: "Endpoint not found" });
}

async function initializeDatabase() {
  if (!pool) return;
  await pool.query(`
    CREATE TABLE IF NOT EXISTS nawody_users (
      id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
      email text NOT NULL UNIQUE,
      password_hash text NOT NULL,
      created_at timestamptz NOT NULL DEFAULT NOW()
    );
    CREATE TABLE IF NOT EXISTS nawody_sessions (
      id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
      user_id uuid NOT NULL REFERENCES nawody_users(id) ON DELETE CASCADE,
      token_hash char(64) NOT NULL UNIQUE,
      expires_at timestamptz NOT NULL,
      revoked_at timestamptz,
      created_at timestamptz NOT NULL DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS nawody_sessions_user_idx ON nawody_sessions(user_id);
    CREATE TABLE IF NOT EXISTS nawody_profiles (
      id uuid PRIMARY KEY,
      user_id uuid NOT NULL REFERENCES nawody_users(id) ON DELETE CASCADE,
      encrypted_payload jsonb NOT NULL,
      created_at timestamptz NOT NULL DEFAULT NOW(),
      updated_at timestamptz NOT NULL DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS nawody_profiles_user_idx ON nawody_profiles(user_id, updated_at DESC);
  `);
}

const server = http.createServer((req, res) => {
  handle(req, res).catch(error => {
    if (!res.headersSent) sendJson(res, error.statusCode || 500, {
      error: error.statusCode ? "bad_request" : "internal_error",
      message: error.statusCode ? error.message : "Erreur interne."
    });
    if (!error.statusCode) console.error("Request failed:", error.message);
  });
});

server.listen(PORT, HOST, async () => {
  console.log(`NAWODY API listening on ${HOST}:${PORT}`);
  try {
    await initializeDatabase();
    console.log(pool ? "Database schema ready" : "DATABASE_URL not configured; account endpoints disabled");
  } catch (error) {
    console.error("Database initialization failed:", error.message);
  }
});

function shutdown(signal) {
  console.log(`Received ${signal}; shutting down`);
  server.close(async () => {
    if (pool) await pool.end().catch(() => {});
    process.exit(0);
  });
  setTimeout(() => process.exit(1), 10000).unref();
}
process.on("SIGTERM", () => shutdown("SIGTERM"));
process.on("SIGINT", () => shutdown("SIGINT"));
