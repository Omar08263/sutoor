// Sutoor control — 1.0 additions (Track F round 2): AI gateway (#192), accounts + promo redemption (#193), signed pack
// catalog (#194), feedback inbox (#195), cron (#196), localized what's-new (#197), public API protection (#198),
// self-service account deletion (#199), signed server snapshot (#200), crash breakdown (#180), A/B experiments (#183),
// translation coverage (#184), localisation agent (#185), owner-phone alert polling (#186).
import type { Actor, Core, Json } from "./core";
import { auditOut, dayOf, err, json, optNum, s, sanitizeI18n, verifyGoogleIdToken } from "./core";
import { bucket, canonicalJson, randomToken, safeEqual, sha256hex, verifyEd25519 } from "./crypto";

const DAY_MS = 24 * 3600_000;
/** The 17 UI locales of the reader (Track C, res/xml/locales_config.xml). */
export const L10N_LOCALES = ["ar", "en", "fr", "es", "de", "pt-BR", "tr", "ru", "id", "ms", "hi", "zh-CN", "ja", "fa", "ur", "he", "ckb"] as const;

// ------------------------------------------------------------------ #198 protection: token buckets, size caps, closed CORS
/** In-memory token buckets (the single Durable Object instance owns them; a restart simply refills them). */
export class TokenBuckets {
  private b = new Map<string, { tokens: number; at: number }>();
  constructor(private now: () => number) {}
  /** capacity = burst, perMin = steady refill. Returns false when the caller must be rejected. */
  take(key: string, capacity: number, perMin: number, cost = 1): boolean {
    const t = this.now();
    const cur = this.b.get(key) ?? { tokens: capacity, at: t };
    const tokens = Math.min(capacity, cur.tokens + ((t - cur.at) / 60_000) * perMin);
    if (tokens < cost) { this.b.set(key, { tokens, at: t }); return false; }
    this.b.set(key, { tokens: tokens - cost, at: t });
    if (this.b.size > 50_000) this.b.clear(); // memory guard
    return true;
  }
}

const MAX_BODY: Array<[RegExp, number]> = [
  [/^\/v1\/ai$/, 24 * 1024],
  [/^\/v1\//, 8 * 1024],
  [/^\/agent\/v1\//, 32 * 1024],
  [/^\/admin\/(packs|i18n-coverage)$/, 256 * 1024],
  [/^\/admin\//, 64 * 1024],
];

/** Runs before any route: CORS is closed (no browser origin may call the API), bodies are size-capped. */
export async function gateRequest(core: Core, req: Request, p: string): Promise<Response | null> {
  if (req.method === "OPTIONS") return err(403, "cors_closed");
  if (req.headers.get("origin") && p !== "/health") return err(403, "cors_closed", "Browser origins are not allowed.");
  if (req.method !== "GET" && req.method !== "HEAD") {
    const cap = MAX_BODY.find(([r]) => r.test(p))?.[1] ?? 8 * 1024;
    const len = Number(req.headers.get("content-length") ?? 0);
    if (len > cap) return err(413, "too_large");
  }
  if (p.startsWith("/v1/")) {
    const ip = req.headers.get("cf-connecting-ip") ?? "local";
    if (!core.buckets.take("ip:" + ip, 120, 60)) return json({ ok: false, failOpen: true, error: "rate_limited" }, 429);
  }
  return null;
}

async function readJson(req: Request, cap: number): Promise<Json> {
  const raw = await req.text().catch(() => "");
  if (raw.length > cap) throw new HttpError(413, "too_large");
  try { const v = raw ? JSON.parse(raw) : {}; return v && typeof v === "object" ? v : {}; } catch { return {}; }
}
class HttpError extends Error { constructor(readonly status: number, readonly code: string) { super(code); } }
const ih = async (install: string) => (await sha256hex("i:" + install)).slice(0, 24);
const validInstall = (v: unknown): v is string => typeof v === "string" && /^[\w-]{8,64}$/.test(v);

// ------------------------------------------------------------------ localisation helpers (#197)
/** Chooses the device language, falling back to English, then Arabic (FINAL_PLAN #197). */
export function localize(doc: Json, lang: string): { title: string; body: string; notes: string; lang: string } {
  const i18n: Json = doc.i18n ?? {};
  const norm = (l: string) => L10N_LOCALES.find((x) => x.toLowerCase() === l.toLowerCase()) ?? L10N_LOCALES.find((x) => x.slice(0, 2) === l.slice(0, 2).toLowerCase());
  const chain = [norm(lang), "en", "ar"].filter((x): x is string => !!x);
  const base: Record<string, Json> = { ar: { title: doc.titleAr, body: doc.bodyAr, notes: doc.notesAr ?? doc.changelogAr }, en: { title: doc.titleEn, body: doc.bodyEn, notes: doc.notesEn ?? doc.changelogEn } };
  for (const l of chain) {
    const e = { ...(base[l] ?? {}), ...(i18n[l] ?? {}) };
    if (e.title || e.body || e.notes) return { title: e.title ?? "", body: e.body ?? "", notes: e.notes ?? "", lang: l };
  }
  return { title: "", body: "", notes: "", lang: "ar" };
}

// ------------------------------------------------------------------ accounts (Plus sign-in) — sessions
async function session(core: Core, req: Request): Promise<{ user: Json; sid: string } | null> {
  const t = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "");
  const m = t.match(/^sat_([\w-]{6,64})\.([\w-]{20,})$/);
  if (!m) return null;
  const h = await sha256hex(t);
  const sess = core.getDoc<Json>("sessions", h.slice(0, 32));
  if (!sess || !safeEqual(sess.tokenHash, h)) return null;
  const user = core.getDoc<Json>("users", sess.userId);
  if (!user || user.suspended || (user.sessionsEpoch ?? 0) !== sess.epoch) return null;
  if (sess.exp < core.now()) return null;
  return { user, sid: h.slice(0, 32) };
}
function activeMembership(core: Core, userId: string): Json | null {
  const m = core.getDoc<Json>("memberships", userId);
  return m && m.plan && m.plan !== "none" && (m.until == null || m.until > core.now()) ? m : null;
}

// ------------------------------------------------------------------ public routes
export async function publicExtra(core: Core, req: Request, url: URL, p: string): Promise<Response | null> {
  try {
    return await publicRoutes(core, req, url, p);
  } catch (e) {
    if (e instanceof HttpError) return err(e.status, e.code);
    throw e;
  }
}

async function publicRoutes(core: Core, req: Request, url: URL, p: string): Promise<Response | null> {
  const M = req.method;
  // #197 localized what's new
  if (p === "/v1/whatsnew" && M === "GET") {
    const vc = Number(url.searchParams.get("vc") ?? 0) || 0;
    const since = Number(url.searchParams.get("since") ?? 0) || 0;
    const lang = (url.searchParams.get("lang") ?? "ar").slice(0, 8);
    const entries = core.listDocs<Json>("releases").filter((r) => r.vc > since && (!vc || r.vc <= vc)).sort((a, b) => b.vc - a.vc).slice(0, 10)
      .map((r) => { const l = localize(r, lang); return { vc: r.vc, name: r.name ?? "", date: r.date ?? null, notes: l.notes, lang: l.lang }; });
    return json({ ok: true, failOpen: true, entries }, 200, { "cache-control": "public, max-age=3600" });
  }
  // #194 signed pack catalog
  if (p === "/v1/packs" && M === "GET") {
    const doc = core.getDoc<Json>("packs", "manifest");
    if (!doc) return json({ ok: true, failOpen: true, manifest: { version: 0, packs: [] }, sig: null, publicKey: null });
    const dev = core.getDoc<Json>("devices", doc.deviceId);
    return json({ ok: true, failOpen: true, manifest: doc.manifest, sig: doc.sig, publicKey: dev?.publicKey ?? null, signedAt: doc.signedAt }, 200, { "cache-control": "public, max-age=3600" });
  }
  // #180 crash/open-failure breakdown (counters only)
  if (p === "/v1/crash" && M === "POST") {
    const b = await readJson(req, 8 * 1024);
    if (!validInstall(b.install)) return json({ ok: true, accepted: 0 });
    const h = await ih(b.install);
    if (!core.buckets.take("crash:" + h, 20, 2)) return json({ ok: false, error: "rate_limited" }, 429);
    if (!core.config().flags.metrics) return json({ ok: true, accepted: 0, disabled: true });
    const format = String(b.format ?? "").toLowerCase().replace(/[^a-z0-9]/g, "").slice(0, 10) || "unknown";
    const kind = ["crash", "open_fail", "anr", "oom"].includes(b.kind) ? b.kind : "crash";
    const model = String(b.model ?? "").replace(/[^\w .+-]/g, "").slice(0, 40) || "unknown";
    const vc = Math.max(0, Math.min(1e7, Math.floor(Number(b.vc) || 0)));
    const sdk = Math.max(0, Math.min(99, Math.floor(Number(b.sdk) || 0)));
    core.sql.run("INSERT INTO crash (day, format, vc, sdk, model, kind, n) VALUES (?,?,?,?,?,?,1) ON CONFLICT(day, format, vc, sdk, model, kind) DO UPDATE SET n = n + 1", dayOf(core.now()), format, vc, sdk, model, kind);
    core.bump((kind === "open_fail" ? "fail_" : "crash_") + format);
    return json({ ok: true, accepted: 1 });
  }
  // #195 feedback → support inbox
  if (p === "/v1/feedback" && M === "POST") {
    const b = await readJson(req, 8 * 1024);
    if (!validInstall(b.install)) return err(400, "install_required");
    const h = await ih(b.install);
    if (!core.buckets.take("fb:" + h, 3, 0.1)) return json({ ok: false, error: "rate_limited" }, 429);
    // "ai_report" (reader 1.0.0-rc3): in-app report of an AI answer — reason + optional note + the reported answer text only.
    const aiReport = b.category === "ai_report";
    const reason = aiReport ? (["offensive", "wrong", "other"].includes(b.reason) ? b.reason : "other") : undefined;
    const note = s(b.message, 1000).trim();
    const message = aiReport ? `[${reason}] ${note}`.trim() : note;
    if (message.length < 3) return err(400, "message_required");
    const id = "fb_" + randomToken(9).replace(/[^\w]/g, "x");
    const doc: Json = {
      id, ts: core.now(), installHash: h, vc: optNum(b.vc), sdk: optNum(b.sdk), model: s(b.model, 40), format: s(b.format, 10).toLowerCase(),
      lang: s(b.lang, 8), category: aiReport ? "ai_report" : ["bug", "idea", "format", "question", "other"].includes(b.category) ? b.category : "other", message, status: "new",
    };
    if (aiReport) {
      doc.reason = reason;
      doc.task = String(b.task ?? "").toLowerCase().replace(/[^a-z_]/g, "").slice(0, 16) || "unknown";
      doc.answer = s(b.answer, 1000);
    }
    core.writeDoc("feedback", id, doc);
    return json({ ok: true, id });
  }
  // #192 AI gateway — key stays on the server, per-install daily quota, kill switch. Contract used by the reader (Track D):
  //   POST /v1/ai {install, task, system, prompt} → 200 {text, remaining} | 429 quota | 503 paused / not configured.
  if (p === "/v1/ai" && M === "POST") {
    const b = await readJson(req, 24 * 1024);
    if (!validInstall(b.install)) return err(400, "install_required");
    const cfg = core.config();
    const maint = cfg.maintenance.on && (cfg.maintenance.until == null || cfg.maintenance.until > core.now());
    if (!cfg.flags.ai || maint) return err(503, "ai_paused", "AI is paused by the owner.");
    const hasWorkersAi = !!(core.env.AI && typeof core.env.AI.run === "function");
    const hasOpenAi = !!(core.env.AI_API_KEY && core.env.AI_BASE_URL);
    if (!hasWorkersAi && !hasOpenAi) return err(503, "ai_not_configured");
    const h = await ih(b.install);
    if (!core.buckets.take("ai:" + h, 5, 6)) return err(429, "rate_limited");
    const sess = await session(core, req);
    const plus = !!(sess && activeMembership(core, sess.user.id));
    const limit = hasWorkersAi ? Math.max(cfg.aiQuota.plus, 100) : (plus ? cfg.aiQuota.plus : cfg.aiQuota.free);
    const day = dayOf(core.now());
    const used = Number(core.sql.all<{ n: number }>("SELECT n FROM quota WHERE day = ? AND h = ?", day, h)[0]?.n ?? 0);
    if (used >= limit) return json({ ok: false, error: "quota", limit, remaining: 0 }, 429);
    const task = String(b.task ?? "ask").toLowerCase().replace(/[^a-z_]/g, "").slice(0, 24) || "ask";
    const prompt = s(b.prompt, 16_000); const system = s(b.system, 4_000);
    if (!prompt) return err(400, "prompt_required");
    core.sql.run("INSERT INTO quota (day, h, n) VALUES (?, ?, 1) ON CONFLICT(day, h) DO UPDATE SET n = n + 1", day, h);
    core.bump("ai_" + task);
    if (hasWorkersAi) {
      const models = ["@cf/meta/llama-3.3-70b-instruct-fp8-fast", "@cf/zai-org/glm-4.7-flash", "@cf/google/gemma-4-26b-a4b-it"];
      const messages = [...(system ? [{ role: "system", content: system }] : []), { role: "user", content: prompt }];
      for (const m of models) {
        try {
          const out: any = await core.env.AI!.run(m, { messages, max_tokens: 900, temperature: 0.35 });
          const text = String(out?.response ?? out?.choices?.[0]?.message?.content ?? "").trim();
          if (text) return json({ ok: true, text, model: m, remaining: Math.max(0, limit - used - 1), plus: true });
        } catch { /* try next fallback model */ }
      }
      if (!hasOpenAi) { core.bump("ai_err"); return json({ ok: false, error: "upstream_error" }, 502); }
    }
    try {
      const r = await fetch(core.env.AI_BASE_URL!.replace(/\/$/, "") + "/chat/completions", {
        method: "POST",
        headers: { authorization: "Bearer " + core.env.AI_API_KEY!, "content-type": "application/json", "x-title": "Sutoor" },
        body: JSON.stringify({ model: core.env.AI_MODEL ?? "openrouter/auto", max_tokens: 900, messages: [...(system ? [{ role: "system", content: system }] : []), { role: "user", content: prompt }] }),
      });
      if (r.status === 429) return json({ ok: false, error: "upstream_quota" }, 503);
      const j = (await r.json().catch(() => ({}))) as Json;
      const text = String(j?.choices?.[0]?.message?.content ?? "").trim();
      if (!r.ok || !text) { core.bump("ai_err"); return json({ ok: false, error: "upstream_error" }, 502); }
      return json({ ok: true, text, remaining: Math.max(0, limit - used - 1), plus });
    } catch {
      core.bump("ai_err");
      return json({ ok: false, error: "upstream_unreachable" }, 502);
    }
  }
  // Accounts for Plus (Google sign-in verified server-side). Disabled until GOOGLE_CLIENT_ID is configured.
  if (p === "/v1/account/session" && M === "POST") {
    const b = await readJson(req, 8 * 1024);
    if (!core.env.GOOGLE_CLIENT_ID) return err(503, "accounts_not_configured");
    if (!core.buckets.take("signin:" + (req.headers.get("cf-connecting-ip") ?? "local"), 10, 2)) return err(429, "rate_limited");
    const email = await verifyGoogleIdToken(String(b.idToken ?? ""), core.env.GOOGLE_CLIENT_ID, core.now());
    if (!email) return err(401, "bad_id_token");
    const id = "u_" + (await sha256hex("acct:" + email)).slice(0, 16);
    const cur = core.getDoc<Json>("users", id);
    if (cur?.suspended) return err(403, "suspended");
    const user = { id, email, tier: activeMembership(core, id) ? "plus" : "free", devices: (cur?.devices ?? 0) + 1, lastSeen: core.now(), syncBytes: cur?.syncBytes ?? 0, suspended: false, sessionsEpoch: cur?.sessionsEpoch ?? 0, createdAt: cur?.createdAt ?? core.now() };
    core.writeDoc("users", id, user);
    const token = "sat_" + id + "." + randomToken(24);
    const h = await sha256hex(token);
    core.writeDoc("sessions", h.slice(0, 32), { userId: id, tokenHash: h, epoch: user.sessionsEpoch, exp: core.now() + 90 * DAY_MS, createdAt: core.now() });
    return json({ ok: true, token, user: { id, tier: user.tier }, membership: activeMembership(core, id) });
  }
  if (p === "/v1/account/me" && M === "GET") {
    const sess = await session(core, req);
    if (!sess) return err(401, "no_session");
    core.writeDoc("users", sess.user.id, { ...sess.user, lastSeen: core.now() });
    return json({ ok: true, user: { id: sess.user.id, tier: activeMembership(core, sess.user.id) ? "plus" : "free" }, membership: activeMembership(core, sess.user.id) });
  }
  // #193 promo-code redemption (signed-in users). Play purchase verification waits for Omar's billing approval.
  if (p === "/v1/redeem" && M === "POST") {
    const sess = await session(core, req);
    if (!sess) return err(401, "no_session");
    if (!core.buckets.take("redeem:" + sess.user.id, 5, 0.2)) return err(429, "rate_limited");
    const b = await readJson(req, 2 * 1024);
    const code = String(b.code ?? "").toUpperCase().trim();
    const pr = /^[A-Z0-9_-]{3,32}$/.test(code) ? core.getDoc<Json>("promos", code) : null;
    const cur = core.getDoc<Json>("memberships", sess.user.id) ?? { userId: sess.user.id, plan: "none", until: null, redeemed: [] };
    if (pr && (cur.redeemed ?? []).includes(code)) return err(409, "already_redeemed");
    if (!pr || !pr.active || (pr.expiresAt && pr.expiresAt < core.now()) || (pr.used ?? 0) >= pr.maxUses) return err(404, "invalid_code");
    if (cur.plan === "lifetime") return err(409, "already_lifetime");
    const days = pr.plan === "lifetime" ? null : Number(pr.days ?? 30);
    const base = cur.until && cur.until > core.now() ? cur.until : core.now();
    const next = { userId: sess.user.id, plan: pr.plan, until: days == null ? null : base + days * DAY_MS, source: "promo:" + code, redeemed: [...(cur.redeemed ?? []), code].slice(-50) };
    await core.mutate("user:" + sess.user.id.slice(0, 10), "membership.redeem", "memberships", sess.user.id, next, "promo code " + code);
    core.writeDoc("promos", code, { ...pr, used: (pr.used ?? 0) + 1 });
    return json({ ok: true, membership: next });
  }
  if (p === "/v1/play/verify" && M === "POST") return err(501, "billing_not_enabled", "Play Billing is not enabled yet (needs the owner's approval).");
  // #199 / #133 self-service deletion of the account and everything the server holds for it (Play requirement).
  if (p === "/v1/account/delete" && M === "POST") {
    const sess = await session(core, req);
    if (!sess) return err(401, "no_session");
    const b = await readJson(req, 2 * 1024);
    if (b.confirm !== "DELETE") return err(400, "confirm_required");
    const uid = sess.user.id;
    for (const r of core.sql.all<{ id: string; json: string }>("SELECT id, json FROM docs WHERE coll = 'sessions'")) if (JSON.parse(r.json).userId === uid) core.writeDoc("sessions", r.id, null);
    core.writeDoc("users", uid, null); core.writeDoc("memberships", uid, null);
    if (validInstall(b.install)) await forgetInstall(core, b.install);
    const a = await core.appendAudit({ actor: "user:self", action: "user.self_delete", coll: "users", docId: uid, reason: "user requested deletion in the app", before: { emailHash: (await sha256hex(String(sess.user.email ?? ""))).slice(0, 16) }, after: null });
    return json({ ok: true, deleted: true, seq: a.seq });
  }
  // #133 for everyone (no account): forget this install's anonymous counters (hashed ids).
  if (p === "/v1/install/forget" && M === "POST") {
    const b = await readJson(req, 2 * 1024);
    if (!validInstall(b.install)) return err(400, "install_required");
    await forgetInstall(core, b.install);
    return json({ ok: true, forgotten: true });
  }
  return null;
}

async function forgetInstall(core: Core, install: string) {
  const h = await ih(install);
  core.sql.run("DELETE FROM seen WHERE h = ?", h);
  core.sql.run("DELETE FROM bstat WHERE h = ?", h);
  core.sql.run("DELETE FROM quota WHERE h = ?", h);
  for (const f of core.listDocs<Json>("feedback")) if (f.installHash === h) core.writeDoc("feedback", f.id, { ...f, installHash: null });
}

// ------------------------------------------------------------------ #183 experiments
export async function assignExperiments(core: Core, install: string): Promise<Record<string, string>> {
  const out: Record<string, string> = {};
  for (const e of core.listDocs<Json>("experiments")) {
    if (e.status !== "running") continue;
    const b = await bucket(install + ":exp:" + e.id);
    let acc = 0;
    for (const v of e.variants ?? []) { acc += Number(v.pct) || 0; if (b < acc) { out[e.id] = v.name; break; } }
  }
  return out;
}
function sanitizeExperiment(id: string, e: Json) {
  if (!e || !Array.isArray(e.variants) || e.variants.length < 2 || e.variants.length > 6) return null;
  const variants = e.variants.map((v: Json) => ({ name: String(v?.name ?? "").replace(/[^a-z0-9_]/gi, "").toLowerCase().slice(0, 16), pct: Math.max(0, Math.min(100, Math.floor(Number(v?.pct) || 0))) }));
  if (variants.some((v: Json) => !v.name) || new Set(variants.map((v: Json) => v.name)).size !== variants.length) return null;
  if (variants.reduce((a: number, v: Json) => a + v.pct, 0) > 100) return null;
  return {
    id, name: s(e.name, 80), descriptionAr: s(e.descriptionAr, 400), descriptionEn: s(e.descriptionEn, 400), variants,
    status: ["draft", "running", "stopped"].includes(e.status) ? e.status : "draft",
    autoStop: { maxErrRate: Math.max(0.001, Math.min(1, Number(e.autoStop?.maxErrRate ?? 0.05))), minSamples: Math.max(10, Math.min(1e6, Math.floor(Number(e.autoStop?.minSamples ?? 200)))) },
    stoppedReason: e.status === "stopped" ? s(e.stoppedReason, 200) : null, createdAt: Number(e.createdAt) || null,
  };
}
/** ok/err counters per variant from metrics keys exp_<id>_<variant>_ok|err (last 7 days incl. today). */
function experimentStats(core: Core, e: Json) {
  const from = dayOf(core.now() - 6 * DAY_MS);
  const id = String(e.id).toLowerCase().replace(/[^a-z0-9_]/g, "");
  const rows = core.sql.all<{ key: string; n: number }>("SELECT key, SUM(n) AS n FROM metrics WHERE day >= ? AND key LIKE ? GROUP BY key", from, "exp_" + id + "_%");
  const stats: Record<string, { ok: number; err: number; rate: number }> = {};
  for (const v of e.variants ?? []) {
    const ok = Number(rows.find((r) => r.key === `exp_${id}_${v.name}_ok`)?.n ?? 0);
    const er = Number(rows.find((r) => r.key === `exp_${id}_${v.name}_err`)?.n ?? 0);
    stats[v.name] = { ok, err: er, rate: ok + er ? er / (ok + er) : 0 };
  }
  return stats;
}

// ------------------------------------------------------------------ #196 cron (Cron Trigger → Durable Object RPC)
export async function cronRun(core: Core) {
  const now = core.now();
  const out: Json = { ts: now };
  // rollup of yesterday (kept forever, tiny)
  const y = dayOf(now - DAY_MS);
  if (!core.getDoc("rollups", y)) {
    const rows = core.sql.all<{ key: string; n: number }>("SELECT key, n FROM metrics WHERE day = ?", y);
    const dau = Number(core.sql.all<{ n: number }>("SELECT COUNT(*) AS n FROM seen WHERE day = ?", y)[0]?.n ?? 0);
    const crashes = Number(core.sql.all<{ n: number }>("SELECT COALESCE(SUM(n),0) AS n FROM crash WHERE day = ?", y)[0]?.n ?? 0);
    core.writeDoc("rollups", y, { day: y, dau, crashes, counters: Object.fromEntries(rows.map((r) => [r.key, Number(r.n)])) });
    out.rollup = y;
  }
  // pruning (free-plan storage stays small)
  core.sql.run("DELETE FROM nonces WHERE ts < ?", now - 15 * 60_000);
  core.sql.run("DELETE FROM seen WHERE day < ?", dayOf(now - 40 * DAY_MS));
  core.sql.run("DELETE FROM quota WHERE day < ?", dayOf(now - 3 * DAY_MS));
  core.sql.run("DELETE FROM crash WHERE day < ?", dayOf(now - 90 * DAY_MS));
  core.sql.run("DELETE FROM metrics WHERE day < ?", dayOf(now - 120 * DAY_MS));
  for (const r of core.sql.all<{ id: string; json: string }>("SELECT id, json FROM docs WHERE coll = 'sessions'")) if (JSON.parse(r.json).exp < now) core.writeDoc("sessions", r.id, null);
  // alerts evaluation: remember new ones so the owner phone (#186) can be notified once
  const dash = await core.dashboard();
  const fresh: Json[] = [];
  for (const a of dash.alerts as Json[]) {
    const id = dayOf(now) + ":" + a.kind + ":" + a.key;
    if (core.getDoc("alerts", id)) continue;
    const doc = { id, ts: now, ...a };
    core.writeDoc("alerts", id, doc);
    fresh.push(doc);
  }
  for (const r of core.sql.all<{ id: string; json: string }>("SELECT id, json FROM docs WHERE coll = 'alerts'")) if (JSON.parse(r.json).ts < now - 30 * DAY_MS) core.writeDoc("alerts", r.id, null);
  out.newAlerts = fresh.length;
  // A/B auto-stop
  const stopped: string[] = [];
  for (const e of core.listDocs<Json>("experiments")) {
    if (e.status !== "running") continue;
    const st = experimentStats(core, e);
    const bad = Object.entries(st).find(([, v]) => v.ok + v.err >= e.autoStop.minSamples && v.rate > e.autoStop.maxErrRate);
    if (bad) {
      await core.mutate("cron", "experiment.autostop", "experiments", e.id, { ...e, status: "stopped", stoppedReason: `variant ${bad[0]} error rate ${(bad[1].rate * 100).toFixed(1)}% > ${(e.autoStop.maxErrRate * 100).toFixed(1)}%` }, "automatic stop: error rate above threshold");
      stopped.push(e.id);
    }
  }
  out.experimentsStopped = stopped;
  core.writeDoc("security", "cron", { lastRun: now, ...out });
  return out;
}

// ------------------------------------------------------------------ admin routes
export async function adminExtra(core: Core, req: { method: string }, url: URL, p: string, c: { actor: Actor; reason: string; body: Json; deviceId: string }): Promise<Response | null> {
  const M = req.method; const body = c.body;
  const needReason = () => (c.reason.length < 3 ? err(400, "reason_required", "Every change needs a reason (audit log).") : null);
  let m: RegExpMatchArray | null;

  // #186 alerts for the owner phone poller (GET, signed; no re-auth needed)
  if (p === "/admin/alerts" && M === "GET") {
    const since = Number(url.searchParams.get("since") ?? 0) || 0;
    const stored = core.listDocs<Json>("alerts").filter((a) => a.ts > since).sort((a, b) => b.ts - a.ts).slice(0, 20);
    const live = (await core.dashboard()).alerts;
    return json({ ok: true, alerts: stored, live, pendingDrafts: core.listDocs<Json>("drafts").filter((d) => d.status === "pending").length, newFeedback: core.listDocs<Json>("feedback").filter((f) => f.status === "new").length, cron: core.getDoc("security", "cron") });
  }
  // #180 crash breakdown
  if (p === "/admin/crashes" && M === "GET") {
    const days = Math.max(1, Math.min(90, Number(url.searchParams.get("days") ?? 7) || 7));
    const from = dayOf(core.now() - (days - 1) * DAY_MS);
    const rows = core.sql.all<any>("SELECT format, vc, sdk, model, kind, SUM(n) AS n FROM crash WHERE day >= ? GROUP BY format, vc, sdk, model, kind ORDER BY n DESC LIMIT 300", from)
      .map((r) => ({ format: r.format, vc: Number(r.vc), sdk: Number(r.sdk), model: r.model, kind: r.kind, n: Number(r.n) }));
    const by = (k: string) => Object.entries(rows.reduce((a: Record<string, number>, r: Json) => { a[String(r[k])] = (a[String(r[k])] ?? 0) + r.n; return a; }, {})).sort((a, b) => b[1] - a[1]).map(([key, n]) => ({ key, n }));
    return json({ ok: true, days, rows, byFormat: by("format"), byVersion: by("vc"), bySdk: by("sdk"), byModel: by("model") });
  }
  // #183 experiments
  if (p === "/admin/experiments" && M === "GET") return json({ ok: true, experiments: core.listDocs<Json>("experiments").map((e) => ({ ...e, stats: experimentStats(core, e) })) });
  if ((m = p.match(/^\/admin\/experiments\/([a-z0-9_]{2,32})$/))) {
    const r = needReason(); if (r) return r;
    if (M === "PUT") {
      const prev = core.getDoc<Json>("experiments", m[1]);
      const e = sanitizeExperiment(m[1], { ...body.experiment, createdAt: prev?.createdAt ?? core.now() });
      if (!e) return err(400, "bad_experiment", "2–6 variants with unique names, total ≤ 100%.");
      return json({ ok: true, experiment: e, seq: (await core.mutate(c.actor, "experiment.upsert", "experiments", m[1], e, c.reason)).seq });
    }
    if (M === "DELETE") return json({ ok: true, seq: (await core.mutate(c.actor, "experiment.delete", "experiments", m[1], null, c.reason)).seq });
  }
  // #182 pack publisher — the manifest must be signed by a paired owner device
  if (p === "/admin/packs" && M === "GET") return json({ ok: true, doc: core.getDoc("packs", "manifest") });
  if (p === "/admin/packs" && M === "PUT") {
    const r = needReason(); if (r) return r;
    const mf = sanitizeManifest(body.manifest);
    if (!mf) return err(400, "bad_manifest", "Each pack needs id, kind (dict|font|ocr), https url, 64-hex sha256, size and licence.");
    const dev = core.getDoc<Json>("devices", c.deviceId)!;
    if (!(await verifyEd25519(dev.publicKey, "SUTOOR-PACKS-v1\n" + canonicalJson(mf), String(body.sig ?? "")))) return err(401, "bad_manifest_signature");
    const prev = core.getDoc<Json>("packs", "manifest");
    if (prev && mf.version <= prev.manifest.version) return err(409, "version_not_increasing");
    const doc = { manifest: mf, sig: String(body.sig), deviceId: c.deviceId, signedAt: core.now() };
    return json({ ok: true, doc, seq: (await core.mutate(c.actor, "packs.publish", "packs", "manifest", doc, c.reason)).seq });
  }
  // #184 translation coverage (JSON produced by CI: backend/scripts/i18n-coverage.mjs)
  if (p === "/admin/i18n-coverage" && M === "GET") return json({ ok: true, report: core.getDoc("i18n", "coverage") });
  if (p === "/admin/i18n-coverage" && M === "PUT") {
    const r = needReason(); if (r) return r;
    const rep = body.report;
    if (!rep || typeof rep.total !== "number" || !Array.isArray(rep.locales)) return err(400, "bad_report");
    const clean = { generatedAt: s(rep.generatedAt, 40), base: s(rep.base, 8), total: rep.total, locales: rep.locales.slice(0, 40).map((l: Json) => ({ locale: s(l.locale, 12), translated: Number(l.translated) || 0, pct: Number(l.pct) || 0, missing: Array.isArray(l.missing) ? l.missing.slice(0, 200).map((x: unknown) => s(x, 80)) : [] })) };
    return json({ ok: true, report: clean, seq: (await core.mutate(c.actor, "i18n.coverage", "i18n", "coverage", clean, c.reason)).seq });
  }
  // #197 releases / what's new
  if (p === "/admin/releases" && M === "GET") return json({ ok: true, releases: core.listDocs<Json>("releases").sort((a, b) => b.vc - a.vc) });
  if ((m = p.match(/^\/admin\/releases\/(\d{1,7})$/))) {
    const r = needReason(); if (r) return r;
    const id = "vc" + m[1];
    if (M === "PUT") {
      const x = body.release ?? {};
      const rel = { id, vc: Number(m[1]), name: s(x.name, 40), date: optNum(x.date), notesAr: s(x.notesAr, 2000), notesEn: s(x.notesEn, 2000), i18n: sanitizeI18n(x.i18n) };
      if (!rel.notesAr && !rel.notesEn) return err(400, "notes_required");
      return json({ ok: true, release: rel, seq: (await core.mutate(c.actor, "release.upsert", "releases", id, rel, c.reason)).seq });
    }
    if (M === "DELETE") return json({ ok: true, seq: (await core.mutate(c.actor, "release.delete", "releases", id, null, c.reason)).seq });
  }
  // #195 support inbox
  if (p === "/admin/feedback" && M === "GET") return json({ ok: true, feedback: core.listDocs<Json>("feedback").sort((a, b) => b.ts - a.ts).slice(0, 200).map(({ installHash, ...f }) => f) });
  if ((m = p.match(/^\/admin\/feedback\/(fb_[\w-]{6,40})$/)) && M === "POST") {
    const r = needReason(); if (r) return r;
    const f = core.getDoc<Json>("feedback", m[1]); if (!f) return err(404, "not_found");
    const status = ["new", "read", "answered", "closed"].includes(body.status) ? body.status : "read";
    return json({ ok: true, seq: (await core.mutate(c.actor, "feedback." + status, "feedback", m[1], { ...f, status }, c.reason)).seq });
  }
  // #200 full server snapshot (the admin app signs it with the device key and stores it on the phone; no R2 needed)
  if (p === "/admin/backup" && M === "GET") {
    const docs = core.sql.all<any>("SELECT coll, id, json, updated FROM docs WHERE coll NOT IN ('sessions', 'security', 'grant_tokens', 'invite_codes') ORDER BY coll, id")
      .map((r) => { const v = JSON.parse(r.json); if (r.coll === "grants") delete v.tokenHash; return { coll: r.coll, id: r.id, updated: r.updated, v }; });
    const audit = core.sql.all<any>("SELECT * FROM audit ORDER BY seq ASC").map(auditOut);
    const metrics = core.sql.all<any>("SELECT day, key, n FROM metrics ORDER BY day, key");
    const snapshot = { kind: "sutoor-backup", version: 1, ts: core.now(), docs, audit, metrics, chain: await core.verifyChain() };
    return json({ ok: true, snapshot, sha256: await sha256hex(canonicalJson(snapshot)) });
  }
  return null;
}

function sanitizeManifest(mf: Json) {
  if (!mf || !Array.isArray(mf.packs) || mf.packs.length > 200) return null;
  const version = Math.floor(Number(mf.version));
  if (!(version >= 1)) return null;
  const packs = [];
  for (const p of mf.packs) {
    if (!p || !/^[a-z0-9._-]{2,48}$/.test(String(p.id)) || !["dict", "font", "ocr"].includes(p.kind)) return null;
    if (typeof p.url !== "string" || !p.url.startsWith("https://") || p.url.length > 400) return null;
    if (!/^[0-9a-f]{64}$/.test(String(p.sha256))) return null;
    const size = Math.floor(Number(p.size));
    if (!(size > 0 && size < 500 * 1024 * 1024)) return null;
    if (!p.license) return null;
    packs.push({ id: p.id, kind: p.kind, name: s(p.name, 80), lang: s(p.lang, 12), url: p.url, sha256: p.sha256, size, license: s(p.license, 40), source: s(p.source, 200), minVc: optNum(p.minVc) ?? 0 });
  }
  return { version, packs };
}

// ------------------------------------------------------------------ #185 localisation agent (drafts only)
export async function runL10nAgent(core: Core, body: Json): Promise<Response> {
  const now = core.now();
  const g = core.listDocs<Json>("grants").find((x) => x.agent === "l10n" && !x.revoked && x.exp > now && (x.scopes as string[]).includes("draft:translation"));
  if (!g) return err(403, "no_active_grant", "Grant the localisation agent first (draft:translation).");
  const coll = body.target?.coll === "releases" ? "releases" : "broadcasts";
  const doc = core.getDoc<Json>(coll, String(body.target?.id ?? ""));
  if (!doc) return err(404, "target_not_found");
  const src = coll === "broadcasts" ? { title: doc.titleEn || doc.titleAr || "", body: doc.bodyEn || doc.bodyAr || "" } : { notes: doc.notesEn || doc.notesAr || "" };
  const targets = L10N_LOCALES.filter((l) => l !== "ar" && l !== "en" && !(doc.i18n ?? {})[l]);
  let i18n: Record<string, Json> = {};
  let machine = false;
  if (core.env.AI_API_KEY && core.env.AI_BASE_URL && targets.length) {
    try {
      const r = await fetch(core.env.AI_BASE_URL.replace(/\/$/, "") + "/chat/completions", {
        method: "POST", headers: { authorization: "Bearer " + core.env.AI_API_KEY, "content-type": "application/json" },
        body: JSON.stringify({ model: core.env.AI_MODEL ?? "openrouter/auto", max_tokens: 3000, response_format: { type: "json_object" }, messages: [
          { role: "system", content: "Translate the JSON values for a reading app's in-app message. Reply ONLY with JSON {locale: {same keys}} for locales: " + targets.join(", ") + ". Keep it short and friendly; never add content." },
          { role: "user", content: JSON.stringify(src) }] }),
      });
      const j = (await r.json()) as Json;
      const parsed = JSON.parse(String(j?.choices?.[0]?.message?.content ?? "{}"));
      i18n = sanitizeI18n(Object.fromEntries(Object.entries(parsed).map(([k, v]) => [k, { ...(v as Json), review: true }])));
      machine = Object.keys(i18n).length > 0;
    } catch { /* fall through to the honest fallback */ }
  }
  if (!machine) {
    // No AI provider configured: the draft lists the missing locales with the English text marked "review" so
    // nothing untranslated can go live unnoticed; the owner edits each before approving.
    i18n = Object.fromEntries(targets.map((l) => [l, { ...src, review: true }]));
  }
  const d = await core.createDraft("agent:l10n", g.id, "translation", { coll, id: doc.id, i18n, machine, missing: targets }, machine ? `Machine translation for ${Object.keys(i18n).length} locales — review before approving.` : `No AI provider configured: ${targets.length} locales pre-filled with English, marked for review.`);
  return json({ ok: true, agent: "l10n", drafts: [d] });
}
