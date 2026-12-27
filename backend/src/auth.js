"use strict";

const {
  createHmac, randomBytes, randomUUID, scrypt, timingSafeEqual, createHash
} = require("node:crypto");
const { promisify } = require("node:util");

const scryptAsync = promisify(scrypt);
const ACCESS_TTL_SECONDS = 15 * 60;
const REFRESH_TTL_DAYS = 30;
const PASSWORD_MIN = 10;
const PASSWORD_MAX = 128;

function b64url(value) {
  return Buffer.from(value).toString("base64url");
}

function sha256(value) {
  return createHash("sha256").update(value).digest("hex");
}

function signAccessToken(userId, secret) {
  const now = Math.floor(Date.now() / 1000);
  const header = b64url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const payload = b64url(JSON.stringify({ sub: userId, iat: now, exp: now + ACCESS_TTL_SECONDS }));
  const input = header + "." + payload;
  return input + "." + createHmac("sha256", secret).update(input).digest("base64url");
}

function verifyAccessToken(token, secret) {
  if (typeof token !== "string" || token.length > 4096) return null;
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  const input = parts[0] + "." + parts[1];
  const expected = createHmac("sha256", secret).update(input).digest();
  let actual;
  try { actual = Buffer.from(parts[2], "base64url"); } catch { return null; }
  if (actual.length !== expected.length || !timingSafeEqual(actual, expected)) return null;
  try {
    const header = JSON.parse(Buffer.from(parts[0], "base64url").toString("utf8"));
    const payload = JSON.parse(Buffer.from(parts[1], "base64url").toString("utf8"));
    const now = Math.floor(Date.now() / 1000);
    if (header.alg !== "HS256" || header.typ !== "JWT" || !payload.sub || !Number.isInteger(payload.exp) || payload.exp <= now) return null;
    return { userId: payload.sub };
  } catch { return null; }
}

async function hashPassword(password) {
  const salt = randomBytes(16);
  const derived = await scryptAsync(password, salt, 64, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  return "scrypt$16384$8$1$" + salt.toString("base64url") + "$" + Buffer.from(derived).toString("base64url");
}

async function verifyPassword(password, stored) {
  const parts = String(stored).split("$");
  if (parts.length !== 6 || parts[0] !== "scrypt" || parts[1] !== "16384" || parts[2] !== "8" || parts[3] !== "1") return false;
  try {
    const salt = Buffer.from(parts[4], "base64url");
    const expected = Buffer.from(parts[5], "base64url");
    const actual = Buffer.from(await scryptAsync(password, salt, expected.length, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 }));
    return actual.length === expected.length && timingSafeEqual(actual, expected);
  } catch { return false; }
}

function issueRefreshToken() {
  return randomBytes(32).toString("base64url");
}

function bearer(req, secret) {
  const value = req.headers.authorization || "";
  const match = /^Bearer ([A-Za-z0-9._~-]+)$/.exec(value);
  return match ? verifyAccessToken(match[1], secret) : null;
}

function validEmail(value) {
  return typeof value === "string" && value.length <= 254 &&
    /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
}

function validPassword(value) {
  return typeof value === "string" && value.length >= PASSWORD_MIN &&
    value.length <= PASSWORD_MAX && !/[\u0000-\u001f]/.test(value);
}

module.exports = {
  ACCESS_TTL_SECONDS, REFRESH_TTL_DAYS, PASSWORD_MIN, PASSWORD_MAX,
  hashPassword, verifyPassword, signAccessToken, verifyAccessToken,
  issueRefreshToken, sha256, bearer, validEmail, validPassword, randomUUID
};
