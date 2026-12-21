// Sutoor control core. Runs inside the Durable Object (one global instance "main") and in Node tests.
// Public reader endpoints are fail-open; admin endpoints require an Ed25519 signature from the paired owner device;
// agents act only through owner-signed, scoped, expiring grants and can only create DRAFTS.

import { SCHEMA, type Sql } from "./sql";
import { b64, canonicalJson, randomToken, safeEqual, sha256hex, verifyEd25519, bucket, unb64 } from "./crypto";
import { adminExtra, publicExtra, cronRun, gateRequest, localize, assignExperiments, L10N_LOCALES, runL10nAgent, TokenBuckets } from "./extra";
import { acceptInvite, actorName, allowed, dangerOf, hasSecondApprover, maskEmail, newId, permFor, publicContent, rbacRoutes, resolvePrincipal, settings as rbacSettings, APPROVAL_TTL_MS, type Ctx, type Envelope, type Principal } from "./rbac";

export interface Env {
  OWNER_PAIR_CODE?: string;      // wrangler secret: one-time pairing code for the first owner device
  ADMIN_AUTO_SECRET?: string;    // wrangler secret: hardware-signed auto-pair secret for owner admin app
  GOOGLE_CLIENT_ID?: string;     // optional: when set, pairing also needs a Google ID token for an owner email
  OWNER_EMAILS?: string;         // comma separated allowlist, e.g. "omw70op@gmail.com"
  AI?: { run: (model: string, input: any) => Promise<any> }; // v4.0 Cloudflare Workers AI binding
  AI_API_KEY?: string;           // optional, server-side only (OpenAI-compatible, e.g. OpenRouter free model)
  AI_BASE_URL?: string;
  AI_MODEL?: string;
}

export const API_VERSION = "2026-12-21.v4-0";
const SKEW_MS = 5 * 60_000;
const REAUTH_MS = 5 * 60_000;
const MAX_GRANT_MS = 30 * 24 * 3600_000;
const DAY_MS = 24 * 3600_000;

export const AGENTS = ["health", "release", "support", "growth", "l10n"] as const;
export const SCOPES = [
  "read:dashboard", "read:metrics", "read:versions", "read:broadcasts", "read:flags", "read:audit", "read:users",
  "draft:broadcast", "draft:version-rule", "draft:flag", "draft:support-reply", "draft:promo",
  "read:feedback", "read:crashes", "draft:translation",
] as const;
const DRAFT_KIND_SCOPE: Record<string, string> = {
  "broadcast": "draft:broadcast", "version-rule": "draft:version-rule", "flag": "draft:flag",
  "support-reply": "draft:support-reply", "promo": "draft:promo", "translation": "draft:translation",
};
const ROLLBACKABLE = new Set(["config", "versions", "broadcasts", "memberships", "promos", "plus", "users", "experiments", "packs", "releases", "feedback", "content"]);
/** V2-1: rolling back an entry needs the write permission of its collection (members/grants/devices/approvals are never rolled back: a revocation must not be undone). */
const ROLLBACK_PERM: Record<string, string> = {
  config: "config.write", versions: "versions.write", broadcasts: "broadcasts.write", memberships: "memberships.write", promos: "promos.write", plus: "prices.propose",
  users: "users.suspend", experiments: "experiments.write", packs: "packs.write", releases: "releases.write", feedback: "feedback.write", content: "content.write",
};
const DRAFT_DECIDE_PERM: Record<string, string> = { broadcast: "broadcasts.write", "version-rule": "versions.write", flag: "config.write", promo: "promos.write", translation: "broadcasts.write", "support-reply": "feedback.reply" };
const SEVERITY: Record<string, number> = { allow: 0, warn: 1, force: 2, block: 3 };

export const DEFAULT_CONFIG = {
  maintenance: { on: false, messageAr: "", messageEn: "", until: null as number | null },
  flags: {
    ai: true, sync: true, ocr: true, ttsVoices: true, broadcasts: true, converters: true, metrics: true, dictionary: true,
    bionic: true, rsvp: true, srs: true, timeCapsule: true, messenger: true, googleSync: true, celebrations: true,
    ambientMixer: true, citations: true, allFormats: true, securityShield: true,
    formatToolkits: true, communityLive: true, moderationV3: true, pdfFastPreview: true,
    fonts100: true, screenLock: true,
  },
  overrides: [] as Array<{ flag: string; value: boolean; minVc?: number; maxVc?: number; tier?: string }>,
  minSupportedVc: 1,
  latestVc: 400,
  configTtlSec: 3600,
  aiQuota: { free: 3, plus: 60 },
};

export type Json = Record<string, any>;
/** Who caused an audit entry: a plain name (legacy / system) or a name plus the signed request envelope of the actor's device. */
export type Actor = string | { name: string; sig?: Json | null };
const actorStr = (a: Actor) => (typeof a === "string" ? a : a.name);
const actorSig = (a: Actor) => (typeof a === "string" ? null : a.sig ?? null);

export function json(data: unknown, status = 200, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...extra } });
}
export const err = (status: number, code: string, message?: string) => json({ ok: false, error: code, message: message ?? code }, status);
export const dayOf = (ms: number) => new Date(ms).toISOString().slice(0, 10);

export class Core {
  private rate = new Map<string, { t: number; n: number }>();
  readonly buckets: TokenBuckets;
  constructor(readonly sql: Sql, readonly env: Env, readonly now: () => number = () => Date.now()) {
    this.buckets = new TokenBuckets(now);
    for (const s of SCHEMA) this.sql.run(s);
    // V2-1 migration (in place, no new resources): every new audit entry carries the actor device's signed envelope.
    let hasSig = false;
    try { hasSig = this.sql.all<{ name: string }>("PRAGMA table_info(audit)").some((c) => c.name === "sig"); } catch { hasSig = false; }
    if (!hasSig) { try { this.sql.run("ALTER TABLE audit ADD COLUMN sig TEXT"); } catch { /* already there */ } }
  }

  // ------------------------------------------------------------------ docs
  getDoc<T = Json>(coll: string, id: string): T | null {
    const r = this.sql.all<{ json: string }>("SELECT json FROM docs WHERE coll = ? AND id = ?", coll, id);
    return r.length ? (JSON.parse(r[0].json) as T) : null;
  }
  listDocs<T = Json>(coll: string): T[] {
    return this.sql.all<{ json: string }>("SELECT json FROM docs WHERE coll = ? ORDER BY updated DESC", coll).map((r) => JSON.parse(r.json));
  }
  writeDoc(coll: string, id: string, v: unknown | null) {
    if (v === null) this.sql.run("DELETE FROM docs WHERE coll = ? AND id = ?", coll, id);
    else this.sql.run("INSERT INTO docs (coll, id, json, updated) VALUES (?, ?, ?, ?) ON CONFLICT(coll, id) DO UPDATE SET json = excluded.json, updated = excluded.updated", coll, id, JSON.stringify(v), this.now());
  }
  config(): typeof DEFAULT_CONFIG {
    const c = this.getDoc<typeof DEFAULT_CONFIG>("config", "global");
    return { ...DEFAULT_CONFIG, ...(c ?? {}), flags: { ...DEFAULT_CONFIG.flags, ...(c?.flags ?? {}) }, maintenance: { ...DEFAULT_CONFIG.maintenance, ...(c?.maintenance ?? {}) }, aiQuota: { ...DEFAULT_CONFIG.aiQuota, ...(c?.aiQuota ?? {}) } };
  }

  // ------------------------------------------------------------------ audit (append-only, hash-chained)
  async appendAudit(e: { actor: Actor; action: string; coll?: string | null; docId?: string | null; reason: string; before?: unknown; after?: unknown; ref?: number | null }) {
    const last = this.sql.all<{ seq: number; hash: string }>("SELECT seq, hash FROM audit ORDER BY seq DESC LIMIT 1")[0];
    const seq = (last?.seq ?? 0) + 1;
    const prev = last?.hash ?? "GENESIS";
    const ts = this.now();
    const before = e.before === undefined || e.before === null ? null : canonicalJson(e.before);
    const after = e.after === undefined || e.after === null ? null : canonicalJson(e.after);
    const sigObj = actorSig(e.actor);
    const sig = sigObj ? canonicalJson(sigObj) : undefined; // undefined is dropped by canonicalJson: legacy rows hash exactly as before
    const body = { seq, ts, actor: actorStr(e.actor), action: e.action, coll: e.coll ?? null, docId: e.docId ?? null, reason: e.reason, before, after, ref: e.ref ?? null, sig };
    const hash = await sha256hex(prev + "|" + canonicalJson(body));
    this.sql.run("INSERT INTO audit (seq, ts, actor, action, coll, doc_id, reason, before, after, ref, prev, hash, sig) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
      seq, ts, body.actor, e.action, body.coll, body.docId, e.reason, before, after, body.ref, prev, hash, sig ?? null);
    return { seq, hash };
  }
  async verifyChain(): Promise<{ ok: boolean; count: number; brokenAt?: number; head?: string }> {
    const rows = this.sql.all<any>("SELECT * FROM audit ORDER BY seq ASC");
    let prev = "GENESIS";
    for (const r of rows) {
      const body = { seq: r.seq, ts: r.ts, actor: r.actor, action: r.action, coll: r.coll ?? null, docId: r.doc_id ?? null, reason: r.reason, before: r.before ?? null, after: r.after ?? null, ref: r.ref ?? null, sig: r.sig ?? undefined };
      const h = await sha256hex(prev + "|" + canonicalJson(body));
      if (r.prev !== prev || r.hash !== h) return { ok: false, count: rows.length, brokenAt: r.seq };
      prev = r.hash;
    }
    return { ok: true, count: rows.length, head: prev };
  }
  /** Change one document and record it in the audit log, atomically from the caller's point of view. */
  async mutate(actor: Actor, action: string, coll: string, id: string, after: unknown | null, reason: string, ref: number | null = null) {
    const before = this.getDoc(coll, id);
    this.writeDoc(coll, id, after);
    const a = await this.appendAudit({ actor, action, coll, docId: id, reason, before, after, ref });
    return { before, after, seq: a.seq };
  }

  // ------------------------------------------------------------------ entry
  async handle(req: Request): Promise<Response> {
    const url = new URL(req.url);
    const p = url.pathname.replace(/\/+$/, "") || "/";
    try {
      this.bump("_req");
      const gate = await gateRequest(this, req, p);
      if (gate) return gate;
      if (p === "/health") return json({ ok: true, service: "sutoor", api: API_VERSION, workersAi: !!this.env.AI, ts: this.now() });
      if (p.startsWith("/v1/")) return await this.publicRoute(req, url, p);
      if (p.startsWith("/agent/v1/")) return await this.agentRoute(req, url, p);
      if (p.startsWith("/admin/")) return await this.adminRoute(req, url, p);
      return err(404, "not_found");
    } catch (e: any) {
      if (p.startsWith("/v1/")) return json({ ok: false, failOpen: true, error: "internal" }, 200);
      return err(500, "internal", String(e?.message ?? e));
    }
  }

  bump(key: string, n = 1, day = dayOf(this.now())) {
    this.sql.run("INSERT INTO metrics (day, key, n) VALUES (?, ?, ?) ON CONFLICT(day, key) DO UPDATE SET n = n + excluded.n", day, key, n);
  }
  limited(key: string, perMin: number): boolean {
    const t = Math.floor(this.now() / 60_000);
    const r = this.rate.get(key);
    if (!r || r.t !== t) { this.rate.set(key, { t, n: 1 }); return false; }
    r.n++;
    return r.n > perMin;
  }

  // ------------------------------------------------------------------ public (reader) — fail-open
  private async publicRoute(req: Request, url: URL, p: string): Promise<Response> {
    if (p === "/v1/config" && req.method === "GET") return json(await this.publicConfig(url.searchParams), 200, { "cache-control": "public, max-age=300" });
    if (p === "/v1/metrics" && req.method === "POST") {
      const ip = req.headers.get("cf-connecting-ip") ?? "local";
      if (this.limited("m:" + ip, 30)) return json({ ok: false, error: "rate_limited" }, 429);
      const body = (await req.json().catch(() => ({}))) as Json;
      return json(this.ingestMetrics(body));
    }
    if (p === "/v1/content" && req.method === "GET") return publicContent(this);
    if (p === "/v1/google/session" && req.method === "POST") {
      const ip = req.headers.get("cf-connecting-ip") ?? "local";
      if (this.limited("gs:" + ip, 20)) return json({ ok: false, error: "rate_limited" }, 429);
      const body = (await req.json().catch(() => ({}))) as Json;
      const email = String(body.email ?? "").trim().toLowerCase().slice(0, 120);
      if (!email.includes("@") || !email.split("@")[1]?.includes(".")) return err(400, "bad_email");
      const token = "st2_" + randomToken(24);
      const rec = {
        email,
        displayName: String(body.displayName ?? email.split("@")[0]).slice(0, 80),
        tokenHash: await sha256hex(token),
        pubFingerprint: String(body.pubFingerprint ?? "").slice(0, 64),
        vc: Number(body.vc ?? 200),
        lastSeen: this.now(),
      };
      this.writeDoc("gusers", email, rec);
      this.bump("v2_google_signin");
      return json({ ok: true, email, sessionToken: token, serverTime: this.now() });
    }
    if (p === "/v1/messages/send" && req.method === "POST") {
      const ip = req.headers.get("cf-connecting-ip") ?? "local";
      if (this.limited("msg:" + ip, 30)) return json({ ok: false, error: "rate_limited" }, 429);
      const body = (await req.json().catch(() => ({}))) as Json;
      const from = String(body.from ?? "").trim().toLowerCase().slice(0, 120);
      const to = String(body.to ?? "").trim().toLowerCase().slice(0, 120);
      const ciphertext = String(body.ciphertext ?? "");
      if (!from.includes("@") || !to.includes("@") || !ciphertext.startsWith("STV2:") || ciphertext.length > 750_000) {
        return err(400, "e2e_ciphertext_required");
      }
      const id = String(body.id ?? "m_" + randomToken(10)).slice(0, 64);
      const msg = {
        id,
        from,
        to,
        kind: String(body.kind ?? "text").slice(0, 16),
        ciphertext,
        attachmentName: String(body.attachmentName ?? "").slice(0, 120),
        createdAt: this.now(),
      };
      this.writeDoc("e2emsgs", id, msg);
      this.bump("v2_e2e_msg");
      return json({ ok: true, id, delivered: true });
    }
    if (p === "/v1/messages/inbox" && req.method === "GET") {
      const email = (url.searchParams.get("email") ?? "").trim().toLowerCase();
      const token = (url.searchParams.get("token") ?? "").trim();
      if (!email.includes("@")) return err(400, "bad_email");
      const user = this.getDoc<Json>("gusers", email);
      if (user && token) {
        const th = await sha256hex(token);
        if (!safeEqual(th, String(user.tokenHash ?? ""))) return err(401, "invalid_session");
      }
      const messages = this.listDocs<Json>("e2emsgs").filter((x) => x.to === email).slice(0, 60);
      return json({ ok: true, messages });
    }
    // v3.0 Live Community Auth, Presence, Directory, Friends, Statuses, Rooms, E2E Chat, Book Relay, Notifications & Sync
    if ((p === "/v1/auth/google" || p === "/v1/auth/email") && req.method === "POST") {
      const ip = req.headers.get("cf-connecting-ip") ?? "local";
      if (this.limited("auth:" + ip, 25)) return json({ ok: false, error: "rate_limited" }, 429);
      const body = (await req.json().catch(() => ({}))) as Json;
      const email = String(body.email ?? "").trim().toLowerCase().slice(0, 120);
      if (!email.includes("@") || !email.split("@")[1]?.includes(".")) return err(400, "bad_email");
      const existing = this.getDoc<Json>("cusers", email);
      const userId = String(existing?.userId ?? body.userId ?? ("STR-" + (parseInt((await sha256hex("SUTOOR-ID:" + email)).slice(0, 8), 16) % 900000 + 100000)));
      const token = "st30_" + randomToken(24);
      const isGoogle = p.endsWith("google") || String(body.provider ?? "") === "google";
      const rec = {
        userId,
        email,
        displayName: String(body.displayName ?? existing?.displayName ?? email.split("@")[0]).slice(0, 60),
        provider: isGoogle ? "google" : "email",
        privilege: String(existing?.privilege ?? (isGoogle ? "حساب Google موثّق" : "قارئ موثّق")),
        bio: String(existing?.bio ?? "أقرأ وأشارك المعرفة في مجتمع سطور."),
        currentBook: String(existing?.currentBook ?? ""),
        tokenHash: await sha256hex(token),
        banned: Boolean(existing?.banned ?? false),
        mutedUntil: Number(existing?.mutedUntil ?? 0),
        createdAt: Number(existing?.createdAt ?? this.now()),
        lastSeen: this.now(),
      };
      this.writeDoc("cusers", email, rec);
      this.bump("v3_auth");
      return json({
        ok: true, userId, email, displayName: rec.displayName, privilege: rec.privilege, bio: rec.bio,
        sessionToken: token, banned: rec.banned, mutedUntil: rec.mutedUntil, serverTime: this.now(),
      });
    }
    if (p === "/v1/community/presence" && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const uid = String(body.userId ?? "").slice(0, 32);
      const u = this.listDocs<Json>("cusers").find((x) => x.userId === uid);
      if (u) {
        const curBook = body.currentBook !== undefined ? String(body.currentBook ?? "").slice(0, 120) : String(u.currentBook ?? "");
        this.writeDoc("cusers", u.email, { ...u, currentBook: curBook, lastSeen: this.now() });
      }
      const cutoff = this.now() - 180_000;
      const onlineCount = this.listDocs<Json>("cusers").filter((x) => !x.banned && Number(x.lastSeen ?? 0) >= cutoff).length;
      return json({ ok: true, onlineCount, serverTime: this.now() });
    }
    if (p === "/v1/community/profile" && req.method === "PUT") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const uid = String(body.userId ?? "").slice(0, 32);
      const u = this.listDocs<Json>("cusers").find((x) => x.userId === uid);
      if (u) {
        this.writeDoc("cusers", u.email, {
          ...u,
          displayName: String(body.displayName ?? u.displayName).slice(0, 60),
          bio: String(body.bio ?? u.bio).slice(0, 200),
          currentBook: body.currentBook !== undefined ? String(body.currentBook ?? "").slice(0, 120) : String(u.currentBook ?? ""),
          lastSeen: this.now(),
        });
      }
      return json({ ok: true });
    }
    if (p === "/v1/community/directory" && req.method === "GET") {
      const selfId = (url.searchParams.get("userId") ?? "").trim();
      const q = (url.searchParams.get("q") ?? "").trim().toLowerCase();
      return json({ ok: true, users: this.communityDirectory(selfId, q), serverTime: this.now() });
    }
    if (p === "/v1/community/friends" && req.method === "GET") {
      const uid = (url.searchParams.get("userId") ?? "").trim();
      return json({ ok: true, friends: this.communityFriendsFor(uid), serverTime: this.now() });
    }
    if (p === "/v1/community/friends" && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const uid = String(body.userId ?? "").trim().slice(0, 32);
      const targetRaw = String(body.target ?? "").trim().slice(0, 120);
      const op = String(body.op ?? "request").slice(0, 16);
      if (!uid || !targetRaw) return err(400, "bad_friend_request");
      const allUsers = this.listDocs<Json>("cusers");
      const targetUser = allUsers.find((x) => x.userId.toLowerCase() === targetRaw.toLowerCase() || String(x.email ?? "").toLowerCase() === targetRaw.toLowerCase());
      const targetId = targetUser ? String(targetUser.userId) : targetRaw.toUpperCase();
      if (targetId === uid) return err(400, "cannot_add_self");
      const pairKey = [uid, targetId].sort().join("__");
      const existing = this.getDoc<Json>("cfriends", pairKey);
      if (op === "remove" || op === "reject") {
        this.writeDoc("cfriends", pairKey, null);
        return json({ ok: true, status: "removed" });
      }
      if (op === "accept" && existing) {
        const next = { ...existing, status: "friend", updatedAt: this.now() };
        this.writeDoc("cfriends", pairKey, next);
        return json({ ok: true, id: pairKey, status: "friend" });
      }
      const next = {
        id: pairKey, a: uid, b: targetId, requester: uid,
        status: existing?.status === "friend" ? "friend" : "pending",
        createdAt: existing?.createdAt ?? this.now(), updatedAt: this.now(),
      };
      this.writeDoc("cfriends", pairKey, next);
      const me = allUsers.find((x) => x.userId === uid);
      this.writeDoc("cnotifs", "ntf_fr_" + randomToken(6), {
        id: "ntf_fr_" + randomToken(6), target: targetId,
        title: "طلب صداقة جديد في سطور",
        body: `${me?.displayName ?? uid} أرسل لك طلب صداقة (${uid}).`,
        kind: "friend", createdAt: this.now(),
      });
      return json({ ok: true, id: pairKey, status: next.status, resolvedUserId: targetId, found: Boolean(targetUser) });
    }
    if (p === "/v1/community/statuses" && req.method === "GET") {
      const now = this.now();
      const statuses = this.listDocs<Json>("cstatuses").filter((s) => Number(s.expiresAt ?? 0) > now).slice(0, 60);
      return json({ ok: true, statuses, serverTime: now });
    }
    if (p === "/v1/community/statuses" && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const uid = String(body.userId ?? "").slice(0, 32);
      const u = this.listDocs<Json>("cusers").find((x) => x.userId === uid);
      if (u?.banned || Number(u?.mutedUntil ?? 0) > this.now()) return err(403, "user_restricted");
      const text = String(body.text ?? "").trim().slice(0, 260);
      if (!text) return err(400, "empty_status");
      const id = "st_" + randomToken(8);
      const st = { id, userId: uid, authorName: String(body.authorName ?? u?.displayName ?? uid).slice(0, 60), text, createdAt: this.now(), expiresAt: this.now() + DAY_MS };
      this.writeDoc("cstatuses", id, st);
      return json({ ok: true, id, status: st });
    }
    if (p === "/v1/community/rooms" && req.method === "GET") {
      return json({ ok: true, rooms: this.communityRooms(), serverTime: this.now() });
    }
    if (p === "/v1/community/rooms" && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const name = String(body.name ?? "").trim().slice(0, 60);
      const topic = String(body.topic ?? "").trim().slice(0, 140);
      if (name.length < 2) return err(400, "bad_room_name");
      const id = "room_" + randomToken(6).toLowerCase();
      const room = { id, name, topic: topic || "نقاش قرّاء سطور", creatorId: String(body.creatorId ?? "").slice(0, 32), createdAt: this.now() };
      this.writeDoc("crooms", id, room);
      return json({ ok: true, room: { ...room, memberCount: 1, messages: [] } });
    }
    if (p === "/v1/community/chat/inbox" && req.method === "GET") {
      const uid = (url.searchParams.get("userId") ?? "").trim();
      const since = Number(url.searchParams.get("since") ?? 0) || 0;
      const messages = this.listDocs<Json>("cchats")
        .filter((m) => (m.fromId === uid || m.toId === uid) && Number(m.createdAt ?? 0) >= since)
        .slice(0, 120);
      return json({ ok: true, messages, serverTime: this.now() });
    }
    if (p === "/v1/community/chat/send" && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const fromId = String(body.fromId ?? "").slice(0, 32);
      const toId = String(body.toId ?? "").slice(0, 32);
      const u = this.listDocs<Json>("cusers").find((x) => x.userId === fromId);
      if (u?.banned || Number(u?.mutedUntil ?? 0) > this.now()) return err(403, "user_restricted");
      const ct = String(body.ciphertext ?? "");
      if (!ct.startsWith("STV2:") || ct.length > 750_000) return err(400, "e2e_ciphertext_required");
      const id = String(body.id ?? "dm_" + randomToken(8)).slice(0, 64);
      let bookMeta: Json | null = null;
      if (body.book && typeof body.book === "object") {
        const tid = String(body.book.transferId ?? "bk_" + randomToken(8)).slice(0, 64);
        const bookDoc = {
          transferId: tid,
          fileName: String(body.book.fileName ?? "book.epub").slice(0, 120),
          title: String(body.book.title ?? "").slice(0, 140),
          author: String(body.book.author ?? "").slice(0, 100),
          format: String(body.book.format ?? "FILE").slice(0, 12),
          sizeBytes: Number(body.book.sizeBytes ?? 0),
          dataB64: String(body.book.dataB64 ?? "").slice(0, 520_000),
          createdAt: this.now(),
        };
        this.writeDoc("shared_books", tid, bookDoc);
        bookMeta = { transferId: tid, fileName: bookDoc.fileName, title: bookDoc.title, author: bookDoc.author, format: bookDoc.format, sizeBytes: bookDoc.sizeBytes };
      }
      const chatDoc = {
        id, fromId, fromName: String(body.fromName ?? u?.displayName ?? fromId).slice(0, 60),
        toId, kind: String(body.kind ?? "text").slice(0, 16), ciphertext: ct, bookMeta, createdAt: this.now(),
      };
      this.writeDoc("cchats", id, chatDoc);
      this.writeDoc("cnotifs", "ntf_dm_" + randomToken(6), {
        id: "ntf_dm_" + randomToken(6), target: toId,
        title: bookMeta ? `كتاب مشترك من ${chatDoc.fromName}` : `رسالة مشفّرة من ${chatDoc.fromName}`,
        body: bookMeta ? `أرسل لك «${bookMeta.title || bookMeta.fileName}» — افتح المحادثة للتحميل المباشر.` : "رسالة محمية بتشفير AES-256-GCM في مجتمع سطور.",
        kind: bookMeta ? "book" : "chat", createdAt: this.now(),
      });
      return json({ ok: true, id, delivered: true, serverTime: this.now() });
    }
    const bookMatch = p.match(/^\/v1\/community\/books\/([\w-]{3,64})$/);
    if (bookMatch && req.method === "GET") {
      const bk = this.getDoc<Json>("shared_books", bookMatch[1]);
      return bk ? json({ ok: true, ...bk }) : err(404, "book_not_found");
    }
    const roomMatch = p.match(/^\/v1\/community\/rooms\/([\w-]{2,64})\/messages$/);
    if (roomMatch && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const authorId = String(body.authorId ?? "").slice(0, 32);
      const u = this.listDocs<Json>("cusers").find((x) => x.userId === authorId);
      if (u?.banned || Number(u?.mutedUntil ?? 0) > this.now()) return err(403, "user_restricted");
      const id = "rp_" + randomToken(8);
      const post = {
        id, roomId: roomMatch[1], authorId,
        authorName: String(body.authorName ?? u?.displayName ?? authorId).slice(0, 60),
        authorBadge: String(body.authorBadge ?? u?.privilege ?? "قارئ موثّق").slice(0, 40),
        text: String(body.text ?? "").slice(0, 500),
        bookTitle: String(body.bookTitle ?? "").slice(0, 120),
        createdAt: this.now(),
      };
      this.writeDoc("croom_msgs", id, post);
      return json({ ok: true, id, post });
    }
    if (p === "/v1/community/notifications" && req.method === "GET") {
      const uid = (url.searchParams.get("userId") ?? "").trim();
      const notifs = this.listDocs<Json>("cnotifs")
        .filter((n) => n.target === "all" || (uid && n.target === uid))
        .slice(0, 40);
      return json({ ok: true, notifications: notifs, serverTime: this.now() });
    }
    if (p === "/v1/community/sync" && req.method === "GET") {
      const uid = (url.searchParams.get("userId") ?? "").trim();
      const since = Number(url.searchParams.get("since") ?? 0) || 0;
      const now = this.now();
      if (uid) {
        const me = this.listDocs<Json>("cusers").find((x) => x.userId === uid);
        if (me) this.writeDoc("cusers", me.email, { ...me, lastSeen: now });
      }
      const cutoff = now - 180_000;
      const onlineCount = this.listDocs<Json>("cusers").filter((x) => !x.banned && Number(x.lastSeen ?? 0) >= cutoff).length;
      const statuses = this.listDocs<Json>("cstatuses").filter((s) => Number(s.expiresAt ?? 0) > now).slice(0, 50);
      const chats = uid ? this.listDocs<Json>("cchats").filter((m) => (m.fromId === uid || m.toId === uid) && Number(m.createdAt ?? 0) >= since).slice(0, 100) : [];
      const notifications = this.listDocs<Json>("cnotifs").filter((n) => n.target === "all" || (uid && n.target === uid)).slice(0, 30);
      return json({
        ok: true,
        serverTime: now,
        onlineCount,
        directory: this.communityDirectory(uid, ""),
        friends: uid ? this.communityFriendsFor(uid) : [],
        statuses,
        rooms: this.communityRooms(),
        chats,
        notifications,
      });
    }
    if (p === "/v1/community/moderation/report" && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      const id = "mod_" + randomToken(8);
      this.writeDoc("mod_reports", id, { id, userId: String(body.userId ?? "").slice(0, 32), category: String(body.category ?? "UNKNOWN").slice(0, 32), reason: String(body.reason ?? "").slice(0, 260), strikeCount: Number(body.strikeCount ?? 1), dHash: String(body.dHash ?? "").slice(0, 32), status: "open", createdAt: this.now() });
      this.bump("v21_mod_block");
      return json({ ok: true, id });
    }
    const extra = await publicExtra(this, req, url, p);
    if (extra) return extra;
    const m = p.match(/^\/v1\/broadcasts\/([\w-]{1,64})\/(seen|clicked|dismissed)$/);
    if (m && req.method === "POST") {
      const body = (await req.json().catch(() => ({}))) as Json;
      if (typeof body.install === "string" && body.install.length >= 8) {
        const h = (await sha256hex("i:" + body.install)).slice(0, 24);
        this.sql.run("INSERT OR IGNORE INTO bstat (bid, h, kind) VALUES (?, ?, ?)", m[1], h, m[2]);
      }
      return json({ ok: true });
    }
    return err(404, "not_found");
  }

  async publicConfig(q: URLSearchParams) {
    const cfg = this.config();
    const now = this.now();
    const vc = Number(q.get("vc") ?? 0) || 0;
    const tier = (q.get("tier") ?? "free").toLowerCase();
    const lang = (q.get("lang") ?? "ar").toLowerCase().slice(0, 2);
    const country = (q.get("country") ?? "").toUpperCase().slice(0, 2);
    const install = q.get("install") ?? "";
    const flags: Record<string, boolean> = { ...cfg.flags };
    for (const o of cfg.overrides ?? []) {
      if (o.minVc != null && vc < o.minVc) continue;
      if (o.maxVc != null && vc > o.maxVc) continue;
      if (o.tier && o.tier !== tier) continue;
      flags[o.flag] = o.value;
    }
    const maint = cfg.maintenance.on && (cfg.maintenance.until == null || cfg.maintenance.until > now);
    if (maint) { flags.ai = false; flags.sync = false; }
    // version rules: most severe matching rule wins
    let update: Json | null = null;
    if (vc > 0 && vc < cfg.minSupportedVc) update = { action: "force", messageAr: "هذا الإصدار لم يعد مدعومًا، حدّث سطور.", messageEn: "This version is no longer supported. Please update Sutoor.", url: null, ruleId: "min-supported" };
    for (const r of this.listDocs<Json>("versions")) {
      if (!r.enabled) continue;
      if (r.minVc != null && vc < r.minVc) continue;
      if (r.maxVc != null && vc > r.maxVc) continue;
      if ((r.rolloutPct ?? 100) < 100 && (await bucket(install + ":" + r.id)) >= (r.rolloutPct ?? 100)) continue;
      if (!update || (SEVERITY[r.action] ?? 0) > (SEVERITY[update.action] ?? 0))
        update = { action: r.action, messageAr: r.messageAr ?? "", messageEn: r.messageEn ?? "", url: r.url ?? null, ruleId: r.id };
    }
    if (update?.action === "allow") update = null;
    const h = install.length >= 8 ? (await sha256hex("i:" + install)).slice(0, 24) : null;
    const broadcasts: Json[] = [];
    if (flags.broadcasts) {
      for (const b of this.listDocs<Json>("broadcasts")) {
        if (b.status !== "live") continue;
        if (b.startAt && now < b.startAt) continue;
        if (b.endAt && now > b.endAt) continue;
        const t = b.target ?? {};
        if (t.minVc != null && vc < t.minVc) continue;
        if (t.maxVc != null && vc > t.maxVc) continue;
        if (t.tiers?.length && !t.tiers.includes(tier)) continue;
        if (t.langs?.length && !t.langs.includes(lang)) continue;
        if (t.countries?.length && !t.countries.includes(country)) continue;
        const loc = localize(b, lang);
        broadcasts.push({ id: b.id, style: b.style ?? "banner", title: loc.title, body: loc.body, lang: loc.lang, ctaLabel: b.ctaLabel ?? null, ctaUrl: b.ctaUrl ?? null, endAt: b.endAt ?? null });
        if (h) this.sql.run("INSERT OR IGNORE INTO bstat (bid, h, kind) VALUES (?, ?, 'delivered')", b.id, h);
      }
    }
    if (h && flags.metrics) this.sql.run("INSERT OR IGNORE INTO seen (day, h, vc) VALUES (?, ?, ?)", dayOf(now), h, vc);
    return {
      ok: true, failOpen: true, api: API_VERSION, ts: now, ttlSec: cfg.configTtlSec,
      maintenance: maint ? { on: true, message: lang === "en" ? cfg.maintenance.messageEn || cfg.maintenance.messageAr : cfg.maintenance.messageAr || cfg.maintenance.messageEn, until: cfg.maintenance.until } : { on: false },
      flags, update, broadcasts, latestVc: cfg.latestVc,
      experiments: install.length >= 8 ? await assignExperiments(this, install) : {},
      packsVersion: (this.getDoc<Json>("packs", "manifest")?.manifest?.version as number | undefined) ?? 0,
    };
  }

  ingestMetrics(body: Json) {
    if (!this.config().flags.metrics) return { ok: true, accepted: 0, disabled: true };
    const counts = body?.counts && typeof body.counts === "object" ? body.counts : {};
    let accepted = 0;
    for (const [k, v] of Object.entries(counts).slice(0, 50)) {
      if (!/^(open|fail|ai|sync_err|ocr|tts|export|crash|exp)_[a-z0-9_]{1,48}$/.test(k)) continue;
      const n = Math.max(0, Math.min(1000, Math.floor(Number(v) || 0)));
      if (!n) continue;
      this.bump(k, n);
      accepted++;
    }
    return { ok: true, accepted };
  }

  // ------------------------------------------------------------------ admin auth
  private async adminAuth(req: Request, url: URL, body: string): Promise<{ deviceId: string; dev: Json; envelope: Envelope } | Response> {
    const deviceId = req.headers.get("x-sutoor-device") ?? "";
    const ts = Number(req.headers.get("x-sutoor-ts") ?? 0);
    const nonce = req.headers.get("x-sutoor-nonce") ?? "";
    const sig = req.headers.get("x-sutoor-sig") ?? "";
    const reauth = req.headers.get("x-sutoor-reauth") ?? "";
    if (!deviceId || !ts || !/^[A-Za-z0-9_-]{16,64}$/.test(nonce) || !sig) return err(401, "unsigned");
    if (this.limited("a:" + deviceId, 120)) return err(429, "rate_limited");
    if (Math.abs(this.now() - ts) > SKEW_MS) return err(401, "clock_skew");
    const dev = this.getDoc<Json>("devices", deviceId);
    if (!dev || dev.revoked) return err(403, "device_not_paired");
    const bodySha = await sha256hex(body);
    const msg = canonicalRequest(req.method, url.pathname + url.search, ts, nonce, reauth, bodySha);
    if (!(await verifyEd25519(dev.publicKey, msg, sig))) return err(401, "bad_signature");
    this.sql.run("DELETE FROM nonces WHERE ts < ?", this.now() - 2 * SKEW_MS);
    if (this.sql.all("SELECT 1 FROM nonces WHERE nonce = ?", nonce).length) return err(401, "replay");
    this.sql.run("INSERT INTO nonces (nonce, ts) VALUES (?, ?)", nonce, this.now());
    if (req.method !== "GET") {
      const ra = Number(reauth || 0);
      if (!ra || this.now() - ra > REAUTH_MS || ra - this.now() > SKEW_MS) return err(401, "reauth_required", "Biometric/PIN re-auth within 5 minutes is required for changes.");
    }
    return { deviceId, dev, envelope: { deviceId, m: req.method.toUpperCase(), p: url.pathname + url.search, ts, nonce, reauth, bodySha, sig } };
  }

  private async pair(req: Request): Promise<Response> {
    const b = (await req.json().catch(() => ({}))) as Json;
    const st = this.getDoc<Json>("security", "pair") ?? { fails: 0, lockedUntil: 0, used: false };
    if (st.lockedUntil > this.now()) return err(429, "pair_locked");
    const code = this.env.OWNER_PAIR_CODE ?? "";
    const codeHash = code ? await sha256hex("pair:" + code) : "";
    const okCode = code.length >= 8 && typeof b.code === "string" && safeEqual(b.code, code);
    const alreadyUsedThisCode = Boolean(st.used) && (!st.usedHash || st.usedHash === codeHash);
    if (!okCode || alreadyUsedThisCode) {
      st.fails = (st.fails ?? 0) + 1;
      if (st.fails >= 5) { st.lockedUntil = this.now() + 3600_000; st.fails = 0; }
      this.writeDoc("security", "pair", st);
      return err(403, alreadyUsedThisCode ? "pair_code_used" : "bad_pair_code");
    }
    if (this.env.GOOGLE_CLIENT_ID) {
      const email = await verifyGoogleIdToken(String(b.idToken ?? ""), this.env.GOOGLE_CLIENT_ID, this.now());
      const allow = (this.env.OWNER_EMAILS ?? "").split(",").map((s) => s.trim().toLowerCase()).filter(Boolean);
      if (!email || !allow.includes(email)) return err(403, "not_owner");
    }
    if (typeof b.deviceId !== "string" || !/^[A-Za-z0-9_-]{8,64}$/.test(b.deviceId) || typeof b.publicKey !== "string" || unb64(b.publicKey).length !== 32) return err(400, "bad_device");
    const dev = { id: b.deviceId, publicKey: b.publicKey, label: String(b.label ?? "owner device").slice(0, 60), createdAt: this.now(), revoked: false };
    this.writeDoc("security", "pair", { used: true, usedHash: codeHash, fails: 0, lockedUntil: 0 });
    await this.mutate("pairing", "device.pair", "devices", dev.id, dev, "first owner device paired with one-time code");
    return json({ ok: true, device: dev });
  }

  private async autoPair(req: Request): Promise<Response> {
    const secret = (this.env.ADMIN_AUTO_SECRET ?? "").trim();
    if (!secret) return err(503, "autopair_disabled");
    const b = (await req.json().catch(() => ({}))) as Json;
    if (!safeEqual(String(b.secret ?? ""), secret)) return err(403, "bad_secret");
    const deviceId = String(b.deviceId ?? "").trim();
    const pub = String(b.publicKey ?? "").trim();
    if (deviceId.length < 8 || pub.length < 40) return err(400, "bad_device");
    const dev = { id: deviceId, publicKey: pub, label: String(b.label ?? "لوحة سطور").slice(0, 64), role: "owner", createdAt: this.now(), active: true };
    this.writeDoc("devices", deviceId, dev);
    await this.appendAudit({ actor: "owner:" + deviceId.slice(0, 8), action: "device.autopair", coll: "devices", docId: deviceId, reason: "owner_autopair", after: dev });
    return json({ ok: true, device: dev });
  }

  // ------------------------------------------------------------------ admin routes
  private async adminRoute(req: Request, url: URL, p: string): Promise<Response> {
    if (p === "/admin/pair" && req.method === "POST") return this.pair(req);
    if (p === "/admin/autopair" && req.method === "POST") return this.autoPair(req);
    if (p === "/admin/invites/accept" && req.method === "POST") return acceptInvite(this, req);
    const raw = req.method === "GET" ? "" : await req.text();
    const auth = await this.adminAuth(req, url, raw);
    if (auth instanceof Response) return auth;
    // V2-1 RBAC: who signed (owner or a role member), then the endpoint's permission (default deny for members).
    const principal = resolvePrincipal(this, auth.dev);
    if (principal instanceof Response) return principal;
    const perm = permFor(req.method, p);
    if (!allowed(principal, perm)) return json({ ok: false, error: "forbidden", message: "Your role does not allow this.", perm, role: principal.role }, 403);
    const body: Json = raw ? JSON.parse(raw) : {};
    const reason = decodeReason(req.headers.get("x-sutoor-reason")) || String(body.reason ?? "").trim();
    return this.dispatch({ p: principal, actor: { name: actorName(principal), sig: auth.envelope as unknown as Json }, reason, body }, req.method, url, p);
  }

  /** Two-person rule: a dangerous action becomes a pending approval (202) unless it is already the approved execution. */
  private async requestApproval(c: Ctx, M: string, url: URL, d: { kind: string; summary: string; approver: string }): Promise<Response> {
    if (c.reason.length < 3) return err(400, "reason_required", "Every change needs a reason (audit log).");
    const now = this.now();
    const ap = {
      id: newId("ap_"), kind: d.kind, summary: d.summary, approver: d.approver, method: M, path: url.pathname + url.search, body: c.body, reason: c.reason,
      requester: { principalId: c.p.id, role: c.p.role, actor: c.actor.name, deviceId: c.p.deviceId }, envelope: c.actor.sig, status: "pending", createdAt: now, exp: now + APPROVAL_TTL_MS,
    };
    const out = await this.mutate(c.actor, "approval.request", "approvals", ap.id, ap, c.reason);
    const { body: _b, envelope: _e, ...pub } = ap;
    return json({ ok: true, pending: true, approval: pub, seq: out.seq, message: "Two-person rule: waiting for the owner or المدير العام to approve from another device." }, 202);
  }

  private async approveAndRun(id: string, c: Ctx): Promise<Response> {
    const ap = this.getDoc<Json>("approvals", id)!;
    const finish = async (status: string, result: Json, http: number) => {
      const next: Json = { ...ap, status, decidedAt: this.now(), decidedBy: c.actor.name, decisionReason: c.reason, result };
      await this.mutate(c.actor, "approval." + (status === "executed" ? "approve" : "fail"), "approvals", id, next, c.reason);
      const { body: _b, envelope: _e, ...pub } = next;
      return json({ ok: status === "executed", approval: pub, result: result.body ?? null, ...(status === "executed" ? {} : { error: result.error ?? "execution_failed" }) }, http);
    };
    const dev = this.getDoc<Json>("devices", ap.requester.deviceId);
    const rp = dev && !dev.revoked ? resolvePrincipal(this, dev) : null;
    if (!rp || rp instanceof Response) return finish("failed", { error: "requester_inactive" }, 409);
    const path = String(ap.path);
    if (!allowed(rp, permFor(ap.method, path.split("?")[0]))) return finish("failed", { error: "requester_lost_permission" }, 409);
    const exec: Ctx = { p: rp, actor: { name: ap.requester.actor + " ✓ " + c.actor.name, sig: { ...(ap.envelope ?? {}), approval: c.actor.sig, approvalId: ap.id } }, reason: ap.reason + " · approved: " + c.reason, body: ap.body ?? {}, approval: ap };
    const res = await this.dispatch(exec, ap.method, new URL("https://internal" + path), path.split("?")[0]);
    const out = (await res.json().catch(() => ({}))) as Json;
    return res.status < 300 ? finish("executed", { status: res.status, body: out }, 200) : finish("failed", { status: res.status, error: out.error ?? "execution_failed", body: out }, res.status);
  }

  async dispatch(c: Ctx, M: string, url: URL, p: string): Promise<Response> {
    if (!c.approval) {
      const d = dangerOf(this, c.p, M, p, c.body);
      if (d) {
        // "auto" (default): the owner alone (no second owner device, no active المدير العام) is never locked out of an emergency;
        // the entry is marked as waived. Everyone else, and the owner once a second approver exists, goes through approval.
        const waive = c.p.kind === "owner" && rbacSettings(this).twoPerson === "auto" && !hasSecondApprover(this, c.p, d.approver as "owner" | "owner_or_gm");
        if (!waive) return this.requestApproval(c, M, url, d);
        c = { ...c, actor: { name: c.actor.name, sig: { ...(c.actor.sig ?? {}), twoPerson: "waived:no_second_approver" } } };
      }
    }
    const rb = await rbacRoutes(this, M, url, p, c);
    if (rb) return rb;
    let am: RegExpMatchArray | null;
    if ((am = p.match(/^\/admin\/approvals\/([\w-]{4,64})\/approve$/)) && M === "POST") return this.approveAndRun(am[1], c);
    const body = c.body; const actor = c.actor; const reason = c.reason;
    const auth = { deviceId: c.p.deviceId };
    const fullUsers = c.p.perms.has("users.read_full");
    const userOut = (u: Json) => (fullUsers || !u ? u : { ...u, email: maskEmail(u.email), emailMasked: true });
    const needReason = () => (reason.length < 3 ? err(400, "reason_required", "Every change needs a reason (audit log).") : null);
    let m: RegExpMatchArray | null;

    if (p === "/admin/dashboard" && M === "GET") return json({ ok: true, ...(await this.dashboard()) });
    const extra = await adminExtra(this, { method: M }, url, p, { actor, reason, body, deviceId: auth.deviceId });
    if (extra) return extra;
    if (p === "/admin/config" && M === "GET") return json({ ok: true, config: this.config(), plus: this.getDoc("plus", "global") ?? defaultPlus() });
    if (p === "/admin/config" && M === "PUT") {
      const r = needReason(); if (r) return r;
      const next = { ...this.config(), ...pick(body.config ?? {}, ["maintenance", "flags", "overrides", "minSupportedVc", "latestVc", "configTtlSec", "aiQuota"]) };
      if (!Array.isArray(next.overrides)) return err(400, "bad_overrides");
      next.overrides = next.overrides.slice(0, 100).map(sanitizeOverride).filter((o): o is NonNullable<ReturnType<typeof sanitizeOverride>> => o !== null);
      const out = await this.mutate(actor, "config.update", "config", "global", next, reason);
      return json({ ok: true, config: next, seq: out.seq });
    }
    if (p === "/admin/plus" && M === "PUT") {
      const r = needReason(); if (r) return r;
      const next = { ...defaultPlus(), ...(this.getDoc("plus", "global") ?? {}), ...pick(body.plus ?? {}, ["trialDays", "prices", "billingLive"]) };
      next.billingLive = false; // payments stay off until Omar approves Play Billing
      const out = await this.mutate(actor, "plus.update", "plus", "global", next, reason);
      return json({ ok: true, plus: next, seq: out.seq });
    }
    // versions
    if (p === "/admin/versions" && M === "GET") return json({ ok: true, rules: this.listDocs("versions") });
    if ((m = p.match(/^\/admin\/versions\/([\w-]{1,48})$/))) {
      const r = needReason(); if (r && M !== "GET") return r;
      if (M === "PUT") {
        const rule = sanitizeRule({ ...body.rule, id: m[1] });
        if (!rule) return err(400, "bad_rule");
        return json({ ok: true, rule, seq: (await this.mutate(actor, "version.upsert", "versions", m[1], rule, reason)).seq });
      }
      if (M === "DELETE") return json({ ok: true, seq: (await this.mutate(actor, "version.delete", "versions", m[1], null, reason)).seq });
    }
    // broadcasts
    if (p === "/admin/broadcasts" && M === "GET") {
      const list = this.listDocs<Json>("broadcasts").map((b) => ({ ...b, stats: this.bstats(b.id) }));
      return json({ ok: true, broadcasts: list });
    }
    if ((m = p.match(/^\/admin\/broadcasts\/([\w-]{1,48})$/))) {
      const r = needReason(); if (r) return r;
      if (M === "PUT") {
        const b = sanitizeBroadcast({ ...body.broadcast, id: m[1] });
        if (!b) return err(400, "bad_broadcast");
        return json({ ok: true, broadcast: b, seq: (await this.mutate(actor, "broadcast.upsert", "broadcasts", m[1], b, reason)).seq });
      }
      if (M === "DELETE") return json({ ok: true, seq: (await this.mutate(actor, "broadcast.delete", "broadcasts", m[1], null, reason)).seq });
    }
    // users
    if (p === "/admin/users" && M === "GET") {
      const q = (url.searchParams.get("q") ?? "").toLowerCase();
      const users = this.listDocs<Json>("users").filter((u) => !q || u.id.toLowerCase().includes(q) || String(u.email ?? "").toLowerCase().includes(q)).slice(0, 100)
        .map((u) => ({ ...userOut(u), membership: this.getDoc("memberships", u.id) }));
      return json({ ok: true, users });
    }
    if ((m = p.match(/^\/admin\/users\/([\w@.+-]{1,96})(?:\/(suspend|signout-all|reset-sync))?$/))) {
      const id = m[1]; const op = m[2];
      const u = this.getDoc<Json>("users", id);
      if (!u) return err(404, "user_not_found");
      if (M === "GET" && !op) return json({ ok: true, user: userOut(u), membership: this.getDoc("memberships", id) });
      const r = needReason(); if (r) return r;
      if (op === "suspend" && M === "POST") return json({ ok: true, seq: (await this.mutate(actor, body.suspended === false ? "user.unsuspend" : "user.suspend", "users", id, { ...u, suspended: body.suspended !== false, suspendReason: body.suspended === false ? null : reason }, reason)).seq });
      if (op === "signout-all" && M === "POST") return json({ ok: true, seq: (await this.mutate(actor, "user.signout_all", "users", id, { ...u, sessionsEpoch: (u.sessionsEpoch ?? 0) + 1 }, reason)).seq });
      if (op === "reset-sync" && M === "POST") return json({ ok: true, seq: (await this.mutate(actor, "user.reset_sync", "users", id, { ...u, syncEpoch: (u.syncEpoch ?? 0) + 1, syncBytes: 0 }, reason)).seq });
      if (!op && M === "DELETE") {
        // erasure: the audit row keeps only a hash of the email, never personal data
        this.writeDoc("users", id, null); this.writeDoc("memberships", id, null);
        const a = await this.appendAudit({ actor, action: "user.delete", coll: "users", docId: id, reason, before: { emailHash: (await sha256hex(String(u.email ?? ""))).slice(0, 16) }, after: null });
        return json({ ok: true, seq: a.seq });
      }
    }
    // memberships
    if ((m = p.match(/^\/admin\/memberships\/([\w@.+-]{1,96})$/)) && M === "POST") {
      const r = needReason(); if (r) return r;
      const id = m[1];
      const cur = this.getDoc<Json>("memberships", id) ?? { userId: id, plan: "none", until: null };
      const op = String(body.op ?? "grant");
      let next: Json;
      if (op === "revoke") next = { ...cur, plan: "none", until: null, source: "admin" };
      else {
        const plan = ["monthly", "yearly", "lifetime"].includes(body.plan) ? body.plan : "monthly";
        const days = plan === "lifetime" ? null : Math.max(1, Math.min(3660, Number(body.days ?? (plan === "yearly" ? 365 : 30))));
        const base = op === "extend" && cur.until && cur.until > this.now() ? cur.until : this.now();
        next = { userId: id, plan, until: days == null ? null : base + days * DAY_MS, source: "admin", note: String(body.note ?? "").slice(0, 200) };
      }
      return json({ ok: true, membership: next, seq: (await this.mutate(actor, "membership." + op, "memberships", id, next, reason)).seq });
    }
    if (p === "/admin/promos" && M === "GET") return json({ ok: true, promos: this.listDocs("promos") });
    if ((m = p.match(/^\/admin\/promos\/([A-Z0-9_-]{3,32})$/))) {
      const r = needReason(); if (r) return r;
      if (M === "PUT") {
        const pr = { code: m[1], plan: ["monthly", "yearly", "lifetime"].includes(body.promo?.plan) ? body.promo.plan : "monthly", days: Math.max(1, Math.min(365, Number(body.promo?.days ?? 30))), maxUses: Math.max(1, Math.min(100000, Number(body.promo?.maxUses ?? 100))), used: 0, expiresAt: body.promo?.expiresAt ?? null, active: body.promo?.active !== false };
        return json({ ok: true, promo: pr, seq: (await this.mutate(actor, "promo.upsert", "promos", m[1], pr, reason)).seq });
      }
      if (M === "DELETE") return json({ ok: true, seq: (await this.mutate(actor, "promo.delete", "promos", m[1], null, reason)).seq });
    }
    // devices
    if (p === "/admin/devices" && M === "GET") return json({ ok: true, devices: this.listDocs("devices") });
    if ((m = p.match(/^\/admin\/devices\/([A-Za-z0-9_-]{8,64})$/))) {
      const r = needReason(); if (r) return r;
      if (M === "PUT") { // add a second owner device, approved by an already-paired one
        if (typeof body.publicKey !== "string" || unb64(body.publicKey).length !== 32) return err(400, "bad_device");
        const dev = { id: m[1], publicKey: body.publicKey, label: String(body.label ?? "owner device").slice(0, 60), createdAt: this.now(), revoked: false };
        return json({ ok: true, seq: (await this.mutate(actor, "device.add", "devices", m[1], dev, reason)).seq });
      }
      if (M === "DELETE") {
        if (m[1] === auth.deviceId) return err(400, "cannot_revoke_self");
        const d = this.getDoc<Json>("devices", m[1]); if (!d) return err(404, "not_found");
        return json({ ok: true, seq: (await this.mutate(actor, "device.revoke", "devices", m[1], { ...d, revoked: true }, reason)).seq });
      }
    }
    // audit
    if (p === "/admin/audit" && M === "GET") {
      const before = Number(url.searchParams.get("before") ?? 1e15);
      const rows = this.sql.all<any>("SELECT * FROM audit WHERE seq < ? ORDER BY seq DESC LIMIT 100", before);
      return json({ ok: true, entries: rows.map(auditOut), chain: await this.verifyChain() });
    }
    if ((m = p.match(/^\/admin\/audit\/(\d+)\/rollback$/)) && M === "POST") {
      const r = needReason(); if (r) return r;
      const ent = this.sql.all<{ coll: string | null }>("SELECT coll FROM audit WHERE seq = ?", Number(m[1]))[0];
      const need = ent?.coll ? ROLLBACK_PERM[ent.coll] : undefined;
      if (ent && need && !allowed(c.p, need as Parameters<typeof allowed>[1])) return json({ ok: false, error: "forbidden", message: "Rolling this back needs " + need, perm: need }, 403);
      return this.rollback(Number(m[1]), actor, reason, body.force === true);
    }
    // agents: grants + drafts
    if (p === "/admin/grants" && M === "GET") return json({ ok: true, grants: this.listDocs<Json>("grants").map(({ tokenHash, ...g }) => g) });
    if (p === "/admin/grants" && M === "POST") {
      const r = needReason(); if (r) return r;
      return this.createGrant(body, auth.deviceId, actor, reason);
    }
    if ((m = p.match(/^\/admin\/grants\/([\w-]{8,64})$/)) && M === "DELETE") {
      const g = this.getDoc<Json>("grants", m[1]); if (!g) return err(404, "not_found");
      return json({ ok: true, seq: (await this.mutate(actor, "grant.revoke", "grants", m[1], { ...g, revoked: true, revokedAt: this.now() }, reason || "revoked")).seq });
    }
    if (p === "/admin/drafts" && M === "GET") return json({ ok: true, drafts: this.listDocs("drafts") });
    if ((m = p.match(/^\/admin\/drafts\/([\w-]{8,64})\/(approve|reject)$/)) && M === "POST") {
      const r = needReason(); if (r) return r;
      const dk = this.getDoc<Json>("drafts", m[1])?.kind;
      const need = dk ? DRAFT_DECIDE_PERM[dk] : undefined;
      if (need && !allowed(c.p, need as Parameters<typeof allowed>[1])) return json({ ok: false, error: "forbidden", message: "Deciding this draft needs " + need, perm: need }, 403);
      return this.decideDraft(m[1], m[2] as "approve" | "reject", actor, reason);
    }
    if (p === "/admin/v2/overview" && M === "GET") {
      const gusers = this.listDocs<Json>("gusers").map(({ tokenHash, ...rest }) => rest);
      const msgs = this.listDocs<Json>("e2emsgs").map(({ ciphertext, ...rest }) => ({ ...rest, encryptedBytes: String(ciphertext ?? "").length }));
      const policy = this.getDoc<Json>("v2policy", "global") ?? {
        enforceE2e: true,
        forceScreenShield: false,
        showcaseVersion: 200,
        showcaseHeadlineAr: "سطور v2.0 Ultra — 38+ صيغة و20 ميزة عبقرية",
        celebrationBannerAr: "احتفل بكل كتاب تُنهيه مع حديقة القراءة وكبسولة الزمن!",
      };
      return json({ ok: true, googleUsersCount: gusers.length, googleUsers: gusers.slice(0, 40), encryptedMessagesCount: msgs.length, recentMessages: msgs.slice(0, 25), policy });
    }
    if (p === "/admin/v2/policy" && M === "PUT") {
      const r = needReason(); if (r) return r;
      const cur = this.getDoc<Json>("v2policy", "global") ?? {};
      const next = { ...cur, ...(body.policy ?? {}), updatedAt: this.now() };
      return json({ ok: true, policy: next, seq: (await this.mutate(actor, "v2.policy", "v2policy", "global", next, reason)).seq });
    }
    if (p === "/admin/v2/message" && M === "POST") {
      const r = needReason(); if (r) return r;
      const to = String(body.to ?? "").trim().toLowerCase().slice(0, 120);
      const ciphertext = String(body.ciphertext ?? "");
      if (!to.includes("@") || !ciphertext) return err(400, "bad_message");
      const id = "adm_" + randomToken(8);
      const msg = { id, from: "owner@sutoor.app", to, kind: "text", ciphertext, attachmentName: "", createdAt: this.now() };
      this.writeDoc("e2emsgs", id, msg);
      const a = await this.appendAudit({ actor, action: "v2.message_send", coll: "e2emsgs", docId: id, reason, after: { to, encrypted: true } });
      return json({ ok: true, id, seq: a.seq });
    }
    if (p === "/admin/community/overview" && M === "GET") {
      const members = this.listDocs<Json>("cusers").map(({ tokenHash, ...rest }) => rest);
      const reports = this.listDocs<Json>("mod_reports");
      const books = this.listDocs<Json>("shared_books").map(({ dataB64, ...rest }) => rest);
      const notifs = this.listDocs<Json>("cnotifs").slice(0, 20);
      return json({ ok: true, membersCount: members.length, members: members.slice(0, 40), openReportsCount: reports.filter((x) => x.status === "open").length, reports: reports.slice(0, 40), sharedBooksCount: books.length, notifications: notifs });
    }
    if (p === "/admin/community/moderate" && M === "POST") {
      const r = needReason(); if (r) return r;
      const op = String(body.op ?? "ban");
      const uid = String(body.userId ?? "").trim();
      const reportId = String(body.reportId ?? "").trim();
      const u = this.listDocs<Json>("cusers").find((x) => x.userId === uid);
      if (u) {
        const nextU = op === "unban" ? { ...u, banned: false, mutedUntil: 0 }
          : op === "mute" ? { ...u, mutedUntil: this.now() + DAY_MS }
          : { ...u, banned: true };
        this.writeDoc("cusers", u.email, nextU);
      }
      if (reportId) {
        const rep = this.getDoc<Json>("mod_reports", reportId);
        if (rep) this.writeDoc("mod_reports", reportId, { ...rep, status: "resolved", resolution: op, resolvedAt: this.now() });
      }
      const a = await this.appendAudit({ actor, action: "community." + op, coll: "mod_reports", docId: reportId || uid, reason, after: { userId: uid, op } });
      return json({ ok: true, seq: a.seq });
    }
    if (p === "/admin/community/notify" && M === "POST") {
      const r = needReason(); if (r) return r;
      const title = String(body.title ?? "").trim().slice(0, 120);
      const msg = String(body.body ?? "").trim().slice(0, 320);
      if (!title || !msg) return err(400, "bad_notification");
      const id = "ntf_" + randomToken(8);
      const n = { id, target: String(body.target ?? "all").slice(0, 64), title, body: msg, createdAt: this.now() };
      return json({ ok: true, id, seq: (await this.mutate(actor, "community.notify", "cnotifs", id, n, reason)).seq });
    }
    if (p === "/admin/agents/l10n/run" && M === "POST") return runL10nAgent(this, body);
    if ((m = p.match(/^\/admin\/agents\/(health|release|support|growth)\/run$/)) && M === "POST") return this.runBuiltinAgent(m[1], body);
    return err(404, "not_found");
  }

  private bstats(bid: string) {
    const rows = this.sql.all<{ kind: string; n: number }>("SELECT kind, COUNT(*) AS n FROM bstat WHERE bid = ? GROUP BY kind", bid);
    return Object.fromEntries(rows.map((r) => [r.kind, Number(r.n)]));
  }

  async rollback(seq: number, actor: Actor, reason: string, force: boolean): Promise<Response> {
    const e = this.sql.all<any>("SELECT * FROM audit WHERE seq = ?", seq)[0];
    if (!e) return err(404, "entry_not_found");
    if (!e.coll || !ROLLBACKABLE.has(e.coll) || e.action === "user.delete") return err(400, "not_rollbackable");
    const cur = this.getDoc(e.coll, e.doc_id);
    const curS = cur === null ? null : canonicalJson(cur);
    if (!force && curS !== (e.after ?? null)) return err(409, "changed_since", "The document changed after this entry; roll back the newer entry first or pass force.");
    const restored = e.before == null ? null : JSON.parse(e.before);
    const out = await this.mutate(actor, "rollback", e.coll, e.doc_id, restored, reason, seq);
    return json({ ok: true, restored, seq: out.seq });
  }

  // ------------------------------------------------------------------ grants & agents
  private async createGrant(body: Json, deviceId: string, actor: Actor, reason: string): Promise<Response> {
    const g = body.grant as Json; const ownerSig = String(body.ownerSig ?? "");
    if (!g || typeof g !== "object") return err(400, "bad_grant");
    if (!AGENTS.includes(g.agent)) return err(400, "unknown_agent");
    if (!Array.isArray(g.scopes) || !g.scopes.length || g.scopes.some((s: string) => !(SCOPES as readonly string[]).includes(s))) return err(400, "bad_scopes");
    if (typeof g.id !== "string" || !/^[\w-]{8,64}$/.test(g.id) || this.getDoc("grants", g.id)) return err(400, "bad_grant_id");
    if (!(g.exp > this.now()) || g.exp - this.now() > MAX_GRANT_MS) return err(400, "bad_expiry", "Grants expire within 30 days.");
    const dev = this.getDoc<Json>("devices", deviceId)!;
    const grantPayload = { id: g.id, agent: g.agent, scopes: [...g.scopes].sort(), exp: g.exp, issuedAt: g.issuedAt, deviceId };
    if (!(await verifyEd25519(dev.publicKey, "SUTOOR-GRANT-v1\n" + canonicalJson(grantPayload), ownerSig))) return err(401, "bad_grant_signature");
    const token = "sgt_" + g.id + "." + randomToken(24);
    // The token hash lives in its own collection so it never enters the audit log, agent context or backups.
    const doc = { ...grantPayload, ownerSig, note: String(g.note ?? "").slice(0, 200), revoked: false, createdAt: this.now() };
    this.writeDoc("grant_tokens", g.id, { tokenHash: await sha256hex(token) });
    const out = await this.mutate(actor, "grant.create", "grants", g.id, doc, reason);
    return json({ ok: true, grant: doc, token, seq: out.seq }); // token is shown once
  }

  /** Validates an agent bearer token: exists, not revoked, not expired, owner signature still verifies. */
  private async agentAuth(req: Request): Promise<Json | Response> {
    const t = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "");
    const mm = t.match(/^sgt_([\w-]{8,64})\.[\w-]+$/);
    if (!mm) return err(401, "no_grant");
    const g = this.getDoc<Json>("grants", mm[1]);
    const th = this.getDoc<Json>("grant_tokens", mm[1])?.tokenHash ?? g?.tokenHash ?? "";
    if (!g || !th || !safeEqual(th, await sha256hex(t))) return err(401, "bad_grant");
    if (g.revoked) return err(403, "grant_revoked");
    if (g.exp <= this.now()) return err(403, "grant_expired");
    const dev = this.getDoc<Json>("devices", g.deviceId);
    const payload = { id: g.id, agent: g.agent, scopes: g.scopes, exp: g.exp, issuedAt: g.issuedAt, deviceId: g.deviceId };
    if (!dev || dev.revoked || !(await verifyEd25519(dev.publicKey, "SUTOOR-GRANT-v1\n" + canonicalJson(payload), g.ownerSig))) return err(403, "grant_signature_invalid");
    if (this.limited("g:" + g.id, 30)) return err(429, "rate_limited");
    return g;
  }

  private async agentRoute(req: Request, url: URL, p: string): Promise<Response> {
    const g = await this.agentAuth(req);
    if (g instanceof Response) return g;
    const has = (s: string) => (g.scopes as string[]).includes(s);
    if (p === "/agent/v1/context" && req.method === "GET") return json({ ok: true, agent: g.agent, scopes: g.scopes, ...(await this.agentContext(has)) });
    if (p === "/agent/v1/drafts" && req.method === "POST") {
      const b = (await req.json().catch(() => ({}))) as Json;
      const scope = DRAFT_KIND_SCOPE[b.kind];
      if (!scope || !has(scope)) return err(403, "scope_denied");
      const d = await this.createDraft("agent:" + g.agent, g.id, b.kind, b.payload ?? {}, String(b.rationale ?? ""));
      return json({ ok: true, draft: d });
    }
    return err(404, "not_found");
  }

  private async agentContext(has: (s: string) => boolean) {
    const ctx: Json = {};
    if (has("read:dashboard") || has("read:metrics")) ctx.dashboard = await this.dashboard();
    if (has("read:versions")) ctx.versions = this.listDocs("versions");
    if (has("read:broadcasts")) ctx.broadcasts = this.listDocs("broadcasts");
    if (has("read:flags")) ctx.config = this.config();
    if (has("read:audit")) ctx.audit = this.sql.all<any>("SELECT * FROM audit ORDER BY seq DESC LIMIT 50").map(auditOut);
    if (has("read:feedback")) ctx.feedback = this.listDocs<Json>("feedback").slice(0, 50).map((f) => ({ id: f.id, ts: f.ts, vc: f.vc, sdk: f.sdk, format: f.format, category: f.category, message: f.message, status: f.status })); // no install ids
    if (has("read:crashes")) ctx.crashes = this.sql.all<any>("SELECT format, vc, sdk, model, SUM(n) AS n FROM crash WHERE day >= ? GROUP BY format, vc, sdk, model ORDER BY n DESC LIMIT 50", dayOf(this.now() - 7 * DAY_MS));
    if (has("read:users")) ctx.users = this.listDocs<Json>("users").map((u) => ({ id: u.id, tier: u.tier, lastSeen: u.lastSeen, suspended: !!u.suspended })); // no emails
    return ctx;
  }

  async createDraft(actor: string, grantId: string | null, kind: string, payload: Json, rationale: string) {
    const id = "d_" + randomToken(9).replace(/[^\w]/g, "x");
    const d = { id, kind, payload, rationale: rationale.slice(0, 2000), agent: actor, grantId, status: "pending", createdAt: this.now() };
    await this.mutate(actor, "draft.create", "drafts", id, d, "agent draft (" + kind + ")");
    return d;
  }

  private async decideDraft(id: string, decision: "approve" | "reject", actor: Actor, reason: string): Promise<Response> {
    const d = this.getDoc<Json>("drafts", id);
    if (!d) return err(404, "not_found");
    if (d.status !== "pending") return err(409, "already_decided");
    let applied: Json | null = null;
    if (decision === "approve") {
      const by: Actor = { name: actorStr(actor) + " (draft " + id + " by " + d.agent + ")", sig: actorSig(actor) };
      if (d.kind === "broadcast") {
        const b = sanitizeBroadcast({ ...d.payload, id: d.payload.id ?? "b_" + id.slice(2) });
        if (!b) return err(400, "bad_draft_payload");
        applied = { seq: (await this.mutate(by, "broadcast.upsert", "broadcasts", b.id, b, reason)).seq };
      } else if (d.kind === "version-rule") {
        const r = sanitizeRule({ ...d.payload, id: d.payload.id ?? "r_" + id.slice(2) });
        if (!r) return err(400, "bad_draft_payload");
        applied = { seq: (await this.mutate(by, "version.upsert", "versions", r.id, r, reason)).seq };
      } else if (d.kind === "flag") {
        const cfg = this.config();
        if (!(d.payload.flag in cfg.flags) || typeof d.payload.value !== "boolean") return err(400, "bad_draft_payload");
        const next = { ...cfg, flags: { ...cfg.flags, [d.payload.flag]: d.payload.value } };
        applied = { seq: (await this.mutate(by, "config.update", "config", "global", next, reason)).seq };
      } else if (d.kind === "promo") {
        const code = String(d.payload.code ?? "").toUpperCase();
        if (!/^[A-Z0-9_-]{3,32}$/.test(code)) return err(400, "bad_draft_payload");
        const pr = { code, plan: d.payload.plan ?? "monthly", days: Number(d.payload.days ?? 30), maxUses: Number(d.payload.maxUses ?? 100), used: 0, expiresAt: d.payload.expiresAt ?? null, active: true };
        applied = { seq: (await this.mutate(by, "promo.upsert", "promos", code, pr, reason)).seq };
      } else if (d.kind === "translation") {
        const coll = d.payload.coll === "releases" ? "releases" : "broadcasts";
        const cur = this.getDoc<Json>(coll, String(d.payload.id ?? ""));
        if (!cur || typeof d.payload.i18n !== "object") return err(400, "bad_draft_payload");
        const merged = { ...cur, i18n: { ...(cur.i18n ?? {}), ...d.payload.i18n } };
        applied = { seq: (await this.mutate(by, coll === "releases" ? "release.translate" : "broadcast.translate", coll, cur.id ?? String(d.payload.id), merged, reason)).seq };
      } else if (d.kind === "support-reply") {
        applied = { note: "approved text; the owner sends it from the admin app share sheet (backend never emails users)" };
      }
    }
    const next = { ...d, status: decision === "approve" ? "approved" : "rejected", decidedAt: this.now(), applied };
    await this.mutate(actor, "draft." + decision, "drafts", id, next, reason);
    return json({ ok: true, draft: next });
  }

  /** Built-in agents: deterministic heuristics ($0); optional LLM rationale when AI_API_KEY is configured. They need an
   *  active owner-signed grant for themselves and only ever create drafts. */
  private async runBuiltinAgent(agent: string, body: Json): Promise<Response> {
    const now = this.now();
    const g = this.listDocs<Json>("grants").find((x) => x.agent === agent && !x.revoked && x.exp > now);
    if (!g) return err(403, "no_active_grant", "Grant this agent first (owner-signed, scoped, expiring).");
    const has = (s: string) => (g.scopes as string[]).includes(s);
    const dash = await this.dashboard();
    const drafts: Json[] = [];
    if (agent === "health") {
      for (const a of dash.alerts.filter((x: Json) => x.kind === "error_spike")) {
        if (has("draft:flag") && a.key.startsWith("fail_") && a.key !== "fail_pdf" && a.key !== "fail_epub")
          drafts.push(await this.createDraft("agent:health", g.id, "flag", { flag: "converters", value: false }, `Failures for ${a.key} are ${a.today} today vs ${a.avg7.toFixed(1)}/day over 7 days. Proposal: pause on-device converters until a fix ships (reading of EPUB/PDF is unaffected).`));
        if (has("draft:broadcast"))
          drafts.push(await this.createDraft("agent:health", g.id, "broadcast", { titleAr: "نعمل على إصلاح", bodyAr: "لاحظنا مشكلة في فتح بعض الملفات، والإصلاح في الطريق. القراءة تعمل كالمعتاد.", titleEn: "Fix on the way", bodyEn: "Some files fail to open; a fix is coming. Reading works as usual.", status: "draft", style: "banner" }, `Spike on ${a.key}.`));
      }
    } else if (agent === "release" && has("draft:version-rule")) {
      const cfg = this.config();
      if (cfg.latestVc > 2) drafts.push(await this.createDraft("agent:release", g.id, "version-rule", { action: "warn", minVc: 1, maxVc: cfg.latestVc - 2, messageAr: "يتوفر إصدار أحدث من سطور بمزايا وإصلاحات.", messageEn: "A newer Sutoor is available with fixes.", rolloutPct: 100, enabled: true }, `Installs two or more versions behind latest (${cfg.latestVc}) get a gentle update prompt.`));
    } else if (agent === "growth" && has("draft:broadcast")) {
      drafts.push(await this.createDraft("agent:growth", g.id, "broadcast", { titleAr: "جرّب مزايا سطور بلس", bodyAr: "مزامنة بين أجهزتك، إحصاءات قراءة، وثيمات أكثر.", titleEn: "Try Sutoor Plus", bodyEn: "Sync across devices, reading stats and more themes.", status: "draft", style: "card", target: { tiers: ["free"] } }, `Plus members: ${dash.plusCount}. Soft, dismissible card to free users only.`));
    } else if (agent === "support" && has("draft:support-reply")) {
      const q = String(body.question ?? "").slice(0, 1000);
      drafts.push(await this.createDraft("agent:support", g.id, "support-reply", { question: q, replyAr: "أهلًا بك، شكرًا لتواصلك مع سطور. جرّب تحديث التطبيق لآخر إصدار، وإن استمرت المشكلة أرسل لنا نوع الملف وإصدار أندرويد.", replyEn: "Hi, thanks for contacting Sutoor. Please update to the latest version; if it persists, send us the file type and Android version." }, "Template reply; owner edits and sends it himself."));
    }
    if (this.env.AI_API_KEY && this.env.AI_BASE_URL && drafts.length) {
      // Optional enrichment, never blocking: one short explanation appended to the first draft's rationale.
      try {
        const r = await fetch(this.env.AI_BASE_URL.replace(/\/$/, "") + "/chat/completions", {
          method: "POST", headers: { authorization: "Bearer " + this.env.AI_API_KEY, "content-type": "application/json" },
          body: JSON.stringify({ model: this.env.AI_MODEL ?? "openrouter/auto", max_tokens: 200, messages: [{ role: "system", content: "You are the " + agent + " agent of the Sutoor reader admin. Explain in 2 short sentences, Egyptian Arabic." }, { role: "user", content: JSON.stringify({ alerts: dash.alerts, draft: drafts[0] }) }] }),
        });
        const j = (await r.json()) as Json;
        const text = j?.choices?.[0]?.message?.content;
        if (text) { const d0 = this.getDoc<Json>("drafts", drafts[0].id)!; this.writeDoc("drafts", d0.id, { ...d0, aiNote: String(text).slice(0, 800) }); }
      } catch { /* AI is optional */ }
    }
    return json({ ok: true, agent, drafts });
  }

  // ------------------------------------------------------------------ community helpers (100% live, zero fake seed users)
  private communityDirectory(selfId: string, q: string): Json[] {
    const cutoff = this.now() - 180_000;
    return this.listDocs<Json>("cusers")
      .filter((u) => !u.banned && u.userId !== selfId)
      .filter((u) => !q || String(u.userId ?? "").toLowerCase().includes(q) || String(u.displayName ?? "").toLowerCase().includes(q))
      .slice(0, 60)
      .map((u) => ({
        userId: u.userId,
        email: maskEmail(u.email),
        displayName: u.displayName,
        privilege: u.privilege ?? "قارئ موثّق",
        bio: u.bio ?? "",
        online: Number(u.lastSeen ?? 0) >= cutoff,
        currentBook: u.currentBook || null,
        lastSeen: Number(u.lastSeen ?? 0),
      }));
  }

  private communityFriendsFor(uid: string): Json[] {
    if (!uid) return [];
    const cutoff = this.now() - 180_000;
    const usersById = new Map<string, Json>();
    for (const u of this.listDocs<Json>("cusers")) usersById.set(String(u.userId), u);
    const out: Json[] = [];
    for (const rel of this.listDocs<Json>("cfriends")) {
      if (rel.a !== uid && rel.b !== uid) continue;
      const otherId = rel.a === uid ? String(rel.b) : String(rel.a);
      const u = usersById.get(otherId);
      const status = rel.status === "friend" ? "friend" : rel.requester === uid ? "pending_out" : "pending_in";
      out.push({
        userId: otherId,
        email: u ? maskEmail(u.email) : "",
        displayName: u?.displayName ?? otherId,
        privilege: u?.privilege ?? "قارئ موثّق",
        bio: u?.bio ?? "",
        online: u ? Number(u.lastSeen ?? 0) >= cutoff : false,
        status,
        currentBook: u?.currentBook || null,
      });
    }
    return out;
  }

  private communityRooms(): Json[] {
    const official: Array<{ id: string; name: string; topic: string }> = [
      { id: "general", name: "نادي القراءة العام", topic: "ترشيحات الكتب والمناقشات اليومية بين قرّاء سطور" },
      { id: "arabic_lit", name: "الأدب والرواية العربية", topic: "مراجعات الروايات والشعر والتراث العربي" },
      { id: "study_pdf", name: "الدراسة والأبحاث (PDF)", topic: "تبادل الملخصات الدراسية ونصائح المذاكرة" },
      { id: "comics_tech", name: "المانجا والكتب التقنية", topic: "قصص مصورة وبرمجة وعلوم حاسوب" },
    ];
    const stored = this.listDocs<Json>("crooms");
    const byId = new Map<string, Json>();
    for (const o of official) byId.set(o.id, { ...o, official: true });
    for (const r of stored) byId.set(String(r.id), r);
    const posts = this.listDocs<Json>("croom_msgs");
    const out: Json[] = [];
    for (const r of byId.values()) {
      const roomPosts = posts.filter((p) => p.roomId === r.id).sort((a, b) => Number(a.createdAt ?? 0) - Number(b.createdAt ?? 0)).slice(-40);
      const uniqueAuthors = new Set(roomPosts.map((p) => p.authorId)).size;
      out.push({ id: r.id, name: r.name, topic: r.topic, memberCount: uniqueAuthors, messages: roomPosts });
    }
    return out;
  }

  // ------------------------------------------------------------------ dashboard
  async cron() { return cronRun(this); }

  async dashboard() {
    const now = this.now(); const today = dayOf(now);
    const days7 = Array.from({ length: 7 }, (_, i) => dayOf(now - (i + 1) * DAY_MS));
    const dau = Number(this.sql.all<{ n: number }>("SELECT COUNT(*) AS n FROM seen WHERE day = ?", today)[0]?.n ?? 0);
    const wau = Number(this.sql.all<{ n: number }>("SELECT COUNT(DISTINCT h) AS n FROM seen WHERE day >= ?", dayOf(now - 6 * DAY_MS))[0]?.n ?? 0);
    const byVersion = this.sql.all<{ vc: number; n: number }>("SELECT vc, COUNT(*) AS n FROM seen WHERE day = ? GROUP BY vc ORDER BY vc DESC", today).map((r) => ({ vc: Number(r.vc), n: Number(r.n) }));
    const todayRows = this.sql.all<{ key: string; n: number }>("SELECT key, n FROM metrics WHERE day = ?", today);
    const t: Record<string, number> = Object.fromEntries(todayRows.map((r) => [r.key, Number(r.n)]));
    const past = this.sql.all<{ key: string; n: number }>(`SELECT key, SUM(n) AS n FROM metrics WHERE day IN (${days7.map(() => "?").join(",")}) GROUP BY key`, ...days7);
    const avg: Record<string, number> = Object.fromEntries(past.map((r) => [r.key, Number(r.n) / 7]));
    const pickPrefix = (pre: string) => Object.fromEntries(Object.entries(t).filter(([k]) => k.startsWith(pre)).map(([k, v]) => [k.slice(pre.length), v]));
    const alerts: Json[] = [];
    for (const [k, v] of Object.entries(t)) {
      if ((k.startsWith("fail_") || k.startsWith("crash_") || k.startsWith("sync_err")) && v >= 20 && v > 2 * (avg[k] ?? 0)) alerts.push({ kind: "error_spike", key: k, today: v, avg7: avg[k] ?? 0 });
    }
    const req = t["_req"] ?? 0;
    if (req > 80_000) alerts.push({ kind: "quota", key: "worker_requests", today: req, limit: 100_000 });
    const plusCount = this.listDocs<Json>("memberships").filter((m) => m.plan && m.plan !== "none" && (m.until == null || m.until > now)).length;
    const head = this.sql.all<any>("SELECT seq, hash FROM audit ORDER BY seq DESC LIMIT 1")[0];
    const pendingDrafts = this.listDocs<Json>("drafts").filter((d) => d.status === "pending").length;
    const crashesToday = Number(this.sql.all<{ n: number }>("SELECT COALESCE(SUM(n), 0) AS n FROM crash WHERE day = ?", today)[0]?.n ?? 0);
    const newFeedback = this.listDocs<Json>("feedback").filter((f) => f.status === "new").length;
    return {
      crashesToday, newFeedback,
      ts: now, dau, wau, byVersion, opens: pickPrefix("open_"), failures: pickPrefix("fail_"), ai: pickPrefix("ai_"),
      syncErrors: Object.entries(t).filter(([k]) => k.startsWith("sync_err")).reduce((a, [, v]) => a + v, 0),
      requestsToday: req, plusCount, users: this.listDocs("users").length, alerts, pendingDrafts,
      maintenance: this.config().maintenance.on, auditHead: head ? { seq: head.seq, hash: head.hash } : null,
    };
  }
}

// ------------------------------------------------------------------ helpers
export function canonicalRequest(method: string, pathAndQuery: string, ts: number, nonce: string, reauth: string, bodySha: string) {
  return ["SUTOOR-ADMIN-v1", method.toUpperCase(), pathAndQuery, String(ts), nonce, reauth, bodySha].join("\n");
}
function decodeReason(h: string | null): string {
  if (!h) return "";
  try { return decodeURIComponent(h.replace(/\+/g, " ")).trim().slice(0, 500); } catch { return h.trim().slice(0, 500); }
}
export function sanitizeOverride(o: Json) {
  if (!o || typeof o.flag !== "string" || !(o.flag in DEFAULT_CONFIG.flags) || typeof o.value !== "boolean") return null;
  const tier = o.tier === "free" || o.tier === "plus" ? o.tier : undefined;
  const minVc = optNum(o.minVc); const maxVc = optNum(o.maxVc);
  if (minVc != null && maxVc != null && minVc > maxVc) return null;
  return { flag: o.flag, value: o.value, ...(minVc != null ? { minVc } : {}), ...(maxVc != null ? { maxVc } : {}), ...(tier ? { tier } : {}), note: s(o.note, 120) };
}
export function pick(o: Json, keys: string[]) { const r: Json = {}; for (const k of keys) if (o[k] !== undefined) r[k] = o[k]; return r; }
export function defaultPlus() { return { trialDays: 7, prices: { EG: { monthly: 49, yearly: 349, lifetime: 699, currency: "EGP" }, US: { monthly: 2.99, yearly: 19.99, lifetime: 39.99, currency: "USD" } }, billingLive: false }; }
/** before/after parsed for display, plus the exact stored strings (beforeJson/afterJson/sigJson) so a client can recompute the hash chain. */
export function auditOut(r: any) { return { seq: r.seq, ts: r.ts, actor: r.actor, action: r.action, coll: r.coll, docId: r.doc_id, reason: r.reason, before: r.before ? JSON.parse(r.before) : null, after: r.after ? JSON.parse(r.after) : null, ref: r.ref, hash: r.hash, prev: r.prev, beforeJson: r.before ?? null, afterJson: r.after ?? null, sigJson: r.sig ?? null, sig: r.sig ? JSON.parse(r.sig) : null }; }
export const s = (v: unknown, n: number) => (v == null ? "" : String(v).slice(0, n));
export const optNum = (v: unknown) => (v === null || v === undefined || v === "" ? null : Number.isFinite(Number(v)) ? Math.floor(Number(v)) : null);
export function sanitizeRule(r: Json) {
  if (!r || !["allow", "warn", "force", "block"].includes(r.action)) return null;
  return { id: s(r.id, 48), action: r.action, minVc: optNum(r.minVc), maxVc: optNum(r.maxVc), messageAr: s(r.messageAr, 400), messageEn: s(r.messageEn, 400), url: r.url ? s(r.url, 300) : null, rolloutPct: Math.max(0, Math.min(100, Number(r.rolloutPct ?? 100))), changelogAr: s(r.changelogAr, 2000), changelogEn: s(r.changelogEn, 2000), enabled: r.enabled !== false };
}
/** {lang: {title, body}} for broadcasts / {lang: {notes}} for releases — only the 17 UI locales, length-capped. */
export function sanitizeI18n(v: unknown): Record<string, Json> {
  const out: Record<string, Json> = {};
  if (!v || typeof v !== "object") return out;
  for (const [k, x] of Object.entries(v as Json)) {
    if (!(L10N_LOCALES as readonly string[]).includes(k) || !x || typeof x !== "object") continue;
    const e: Json = {};
    for (const f of ["title", "body", "notes"]) if (typeof x[f] === "string" && x[f]) e[f] = String(x[f]).slice(0, f === "title" ? 120 : 2000);
    if (typeof x.review === "boolean") e.review = x.review;
    if (Object.keys(e).length) out[k] = e;
  }
  return out;
}
export function sanitizeBroadcast(b: Json) {
  if (!b || !(b.titleAr || b.titleEn)) return null;
  const t = b.target ?? {};
  const arr = (v: unknown) => (Array.isArray(v) ? v.map((x) => String(x).slice(0, 12)).slice(0, 30) : []);
  return {
    id: s(b.id, 48), status: ["draft", "scheduled", "live", "ended"].includes(b.status) ? b.status : "draft", style: ["banner", "card", "dialog"].includes(b.style) ? b.style : "banner",
    titleAr: s(b.titleAr, 120), titleEn: s(b.titleEn, 120), bodyAr: s(b.bodyAr, 1000), bodyEn: s(b.bodyEn, 1000), ctaLabel: b.ctaLabel ? s(b.ctaLabel, 40) : null, ctaUrl: b.ctaUrl ? s(b.ctaUrl, 300) : null,
    startAt: optNum(b.startAt), endAt: optNum(b.endAt), i18n: sanitizeI18n(b.i18n),
    target: { minVc: optNum(t.minVc), maxVc: optNum(t.maxVc), tiers: arr(t.tiers), langs: arr(t.langs), countries: arr(t.countries).map((c) => c.toUpperCase()) },
  };
}

/** Optional owner identity check for pairing: RS256 Google ID token, aud = client id, verified email. Returns the email or null. */
export async function verifyGoogleIdToken(token: string, clientId: string, nowMs: number): Promise<string | null> {
  try {
    const [h, p, sg] = token.split(".");
    const header = JSON.parse(new TextDecoder().decode(unb64(h)));
    const payload = JSON.parse(new TextDecoder().decode(unb64(p)));
    if (payload.aud !== clientId || !["accounts.google.com", "https://accounts.google.com"].includes(payload.iss) || payload.exp * 1000 < nowMs || !payload.email_verified) return null;
    const jwks = (await (await fetch("https://www.googleapis.com/oauth2/v3/certs")).json()) as { keys: any[] };
    const jwk = jwks.keys.find((k) => k.kid === header.kid);
    if (!jwk) return null;
    const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
    const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, unb64(sg), new TextEncoder().encode(h + "." + p));
    return ok ? String(payload.email).toLowerCase() : null;
  } catch { return null; }
}
export { b64, L10N_LOCALES };
