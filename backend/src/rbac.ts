// Sutoor 2.0 — V2-1: RBAC (owner + 5 roles), scoped expiring grants, one-time device-bound invites, the two-person rule
// (pending approvals), and signature verification of the audit log. Runs inside the same SQLite Durable Object as core.ts;
// everything lives in the existing `docs` table (new collections) plus one nullable `sig` column on `audit`.
//
// Collections: members, staff_grants, invites, invite_codes (hash → invite id, never exported), approvals, refunds,
// content, rbac/settings. Member devices live in `devices` next to the owner's, tagged {role:"member", memberId}.
import type { Core, Json } from "./core";
import { canonicalRequest, err, json } from "./core";
import { canonicalJson, randomToken, sha256hex, unb64, verifyEd25519 } from "./crypto";

const HOUR = 3600_000;
const DAY = 24 * HOUR;
export const MAX_STAFF_GRANT_MS = 90 * DAY;
export const APPROVAL_TTL_MS = 72 * HOUR;

// ------------------------------------------------------------------ catalogue
export const ROLES = ["owner", "gm", "sales", "content", "support", "analyst"] as const;
export type Role = (typeof ROLES)[number];
export const MEMBER_ROLES = ["gm", "sales", "content", "support", "analyst"] as const;
export const ROLE_NAMES: Record<Role, { ar: string; en: string }> = {
  owner: { ar: "المالك", en: "Owner" },
  gm: { ar: "المدير العام", en: "General manager" },
  sales: { ar: "مدير العضويات والمبيعات", en: "Memberships & sales manager" },
  content: { ar: "مدير المحتوى والحزم", en: "Content & packs manager" },
  support: { ar: "الدعم الفني", en: "Technical support" },
  analyst: { ar: "المحلل (قراءة فقط)", en: "Analyst (read-only)" },
};

export const PERMS = [
  "dashboard.read", "alerts.read", "crashes.read", "export.anon",
  "config.read", "config.write", "prices.write", "prices.propose",
  "versions.read", "versions.write", "releases.read", "releases.write", "experiments.read", "experiments.write",
  "broadcasts.read", "broadcasts.write",
  "users.read", "users.read_full", "users.suspend", "users.signout", "users.reset_sync", "users.delete",
  "memberships.write", "promos.read", "promos.write", "refunds.read", "refunds.write",
  "packs.read", "packs.write", "i18n.read", "i18n.write", "content.read", "content.write",
  "feedback.read", "feedback.write", "feedback.reply",
  "devices.read", "devices.manage", "audit.read", "audit.rollback",
  "agents.read", "agents.grant", "agents.run", "drafts.decide", "backup.full",
  "members.read", "members.manage", "grants.manage", "approvals.read", "approvals.decide", "rbac.settings",
] as const;
export type Perm = (typeof PERMS)[number];

/** Never held by anyone but the owner, never grantable (keys, prices, deletion, full personal data, device trust). */
export const OWNER_ONLY: ReadonlySet<string> = new Set(["devices.manage", "agents.grant", "backup.full", "users.delete", "users.read_full", "prices.write", "rbac.settings"]);
/** Team management: only the general manager (besides the owner) may hold these. */
export const GM_ONLY: ReadonlySet<string> = new Set(["members.manage", "grants.manage", "approvals.decide"]);

export const ROLE_PERMS: Record<Exclude<Role, "owner">, readonly Perm[]> = {
  gm: [
    "dashboard.read", "alerts.read", "crashes.read", "export.anon", "config.read", "config.write",
    "versions.read", "versions.write", "releases.read", "releases.write", "experiments.read", "experiments.write",
    "broadcasts.read", "broadcasts.write", "users.read", "users.suspend", "users.signout", "users.reset_sync",
    "promos.read", "refunds.read", "packs.read", "i18n.read", "content.read", "feedback.read",
    "devices.read", "audit.read", "audit.rollback", "agents.read", "agents.run", "drafts.decide",
    "members.read", "members.manage", "grants.manage", "approvals.read", "approvals.decide",
  ],
  sales: ["dashboard.read", "config.read", "prices.propose", "promos.read", "promos.write", "memberships.write", "refunds.read", "refunds.write", "users.read", "broadcasts.read", "approvals.read"],
  content: ["packs.read", "packs.write", "releases.read", "releases.write", "i18n.read", "i18n.write", "content.read", "content.write", "broadcasts.read", "approvals.read"],
  support: ["feedback.read", "feedback.write", "feedback.reply", "users.read", "users.reset_sync", "approvals.read"],
  analyst: ["dashboard.read", "alerts.read", "crashes.read", "experiments.read", "export.anon"],
};

/** What each role may never get, even through a grant (V2_PLAN §3 "ممنوع عليه"), on top of OWNER_ONLY / GM_ONLY. */
export const ROLE_FORBIDDEN: Record<Exclude<Role, "owner">, readonly string[]> = {
  gm: [], // prices, deletion, owner rank: all OWNER_ONLY
  sales: [], // base prices only through prices.propose → owner approval
  content: ["users.read", "users.suspend", "users.signout", "users.reset_sync", "memberships.write", "refunds.read", "refunds.write", "feedback.read", "feedback.write", "feedback.reply"],
  support: [], // full e-mail / private content: users.read_full and backup.full are OWNER_ONLY
  analyst: PERMS.filter((p) => !p.endsWith(".read") && p !== "export.anon"),
};

export function grantable(role: Role): Set<string> {
  if (role === "owner") return new Set();
  return new Set(PERMS.filter((p) => !OWNER_ONLY.has(p) && (role === "gm" || !GM_ONLY.has(p)) && !ROLE_FORBIDDEN[role].includes(p)));
}

/** Who may invite / edit / grant to a role. */
export function canManageRole(actor: Role, target: Role): boolean {
  if (target === "owner") return false;
  if (actor === "owner") return true;
  if (actor === "gm") return target !== "gm";
  return false;
}

// ------------------------------------------------------------------ endpoint → permission (every admin route)
export type RoutePerm = { m: string; re: RegExp; perm: Perm | "self"; sample: string; body?: Json };
/** First match wins. Unlisted admin routes are denied to everyone but the owner (default deny). The test matrix walks this table. */
export const ROUTE_PERMS: RoutePerm[] = [
  { m: "GET", re: /^\/admin\/me$/, perm: "self", sample: "/admin/me" },
  { m: "GET", re: /^\/admin\/rbac\/roles$/, perm: "self", sample: "/admin/rbac/roles" },
  { m: "GET", re: /^\/admin\/rbac\/settings$/, perm: "self", sample: "/admin/rbac/settings" },
  { m: "PUT", re: /^\/admin\/rbac\/settings$/, perm: "rbac.settings", sample: "/admin/rbac/settings", body: { settings: {} } },
  { m: "GET", re: /^\/admin\/dashboard$/, perm: "dashboard.read", sample: "/admin/dashboard" },
  { m: "GET", re: /^\/admin\/alerts$/, perm: "alerts.read", sample: "/admin/alerts" },
  { m: "GET", re: /^\/admin\/crashes$/, perm: "crashes.read", sample: "/admin/crashes" },
  { m: "GET", re: /^\/admin\/export\/anon$/, perm: "export.anon", sample: "/admin/export/anon" },
  { m: "GET", re: /^\/admin\/config$/, perm: "config.read", sample: "/admin/config" },
  { m: "PUT", re: /^\/admin\/config$/, perm: "config.write", sample: "/admin/config", body: { config: {} } },
  { m: "PUT", re: /^\/admin\/plus$/, perm: "prices.propose", sample: "/admin/plus", body: { plus: { trialDays: 7 } } }, // owner: prices.write (see permFor)
  { m: "GET", re: /^\/admin\/versions$/, perm: "versions.read", sample: "/admin/versions" },
  { m: "PUT", re: /^\/admin\/versions\/[\w-]+$/, perm: "versions.write", sample: "/admin/versions/x-rule", body: { rule: { action: "warn" } } },
  { m: "DELETE", re: /^\/admin\/versions\/[\w-]+$/, perm: "versions.write", sample: "/admin/versions/x-rule" },
  { m: "GET", re: /^\/admin\/releases$/, perm: "releases.read", sample: "/admin/releases" },
  { m: "PUT", re: /^\/admin\/releases\/\d+$/, perm: "releases.write", sample: "/admin/releases/104", body: { release: { notesAr: "ملاحظات" } } },
  { m: "DELETE", re: /^\/admin\/releases\/\d+$/, perm: "releases.write", sample: "/admin/releases/104" },
  { m: "GET", re: /^\/admin\/experiments$/, perm: "experiments.read", sample: "/admin/experiments" },
  { m: "PUT", re: /^\/admin\/experiments\/[\w-]+$/, perm: "experiments.write", sample: "/admin/experiments/x_exp", body: { experiment: {} } },
  { m: "DELETE", re: /^\/admin\/experiments\/[\w-]+$/, perm: "experiments.write", sample: "/admin/experiments/x_exp" },
  { m: "GET", re: /^\/admin\/broadcasts$/, perm: "broadcasts.read", sample: "/admin/broadcasts" },
  { m: "PUT", re: /^\/admin\/broadcasts\/[\w-]+$/, perm: "broadcasts.write", sample: "/admin/broadcasts/x-b", body: { broadcast: { titleAr: "عنوان" } } },
  { m: "DELETE", re: /^\/admin\/broadcasts\/[\w-]+$/, perm: "broadcasts.write", sample: "/admin/broadcasts/x-b" },
  { m: "GET", re: /^\/admin\/users$/, perm: "users.read", sample: "/admin/users" },
  { m: "GET", re: /^\/admin\/users\/[^/]+$/, perm: "users.read", sample: "/admin/users/u_none" },
  { m: "DELETE", re: /^\/admin\/users\/[^/]+$/, perm: "users.delete", sample: "/admin/users/u_none" },
  { m: "POST", re: /^\/admin\/users\/[^/]+\/suspend$/, perm: "users.suspend", sample: "/admin/users/u_none/suspend", body: {} },
  { m: "POST", re: /^\/admin\/users\/[^/]+\/signout-all$/, perm: "users.signout", sample: "/admin/users/u_none/signout-all", body: {} },
  { m: "POST", re: /^\/admin\/users\/[^/]+\/reset-sync$/, perm: "users.reset_sync", sample: "/admin/users/u_none/reset-sync", body: {} },
  { m: "POST", re: /^\/admin\/memberships\/[^/]+$/, perm: "memberships.write", sample: "/admin/memberships/u_none", body: { op: "grant" } },
  { m: "GET", re: /^\/admin\/promos$/, perm: "promos.read", sample: "/admin/promos" },
  { m: "PUT", re: /^\/admin\/promos\/[^/]+$/, perm: "promos.write", sample: "/admin/promos/XCODE", body: { promo: {} } },
  { m: "DELETE", re: /^\/admin\/promos\/[^/]+$/, perm: "promos.write", sample: "/admin/promos/XCODE" },
  { m: "GET", re: /^\/admin\/refunds$/, perm: "refunds.read", sample: "/admin/refunds" },
  { m: "POST", re: /^\/admin\/refunds\/[^/]+$/, perm: "refunds.write", sample: "/admin/refunds/u_none", body: { amount: 1, currency: "EGP" } },
  { m: "GET", re: /^\/admin\/packs$/, perm: "packs.read", sample: "/admin/packs" },
  { m: "PUT", re: /^\/admin\/packs$/, perm: "packs.write", sample: "/admin/packs", body: { manifest: {} } },
  { m: "GET", re: /^\/admin\/i18n-coverage$/, perm: "i18n.read", sample: "/admin/i18n-coverage" },
  { m: "PUT", re: /^\/admin\/i18n-coverage$/, perm: "i18n.write", sample: "/admin/i18n-coverage", body: { report: {} } },
  { m: "GET", re: /^\/admin\/content\/[a-z]+$/, perm: "content.read", sample: "/admin/content/quote" },
  { m: "PUT", re: /^\/admin\/content\/[a-z]+$/, perm: "content.write", sample: "/admin/content/quote", body: { content: {} } },
  { m: "GET", re: /^\/admin\/feedback$/, perm: "feedback.read", sample: "/admin/feedback" },
  { m: "POST", re: /^\/admin\/feedback\/[^/]+\/reply$/, perm: "feedback.reply", sample: "/admin/feedback/fb_none00/reply", body: { text: "ok" } },
  { m: "POST", re: /^\/admin\/feedback\/[^/]+$/, perm: "feedback.write", sample: "/admin/feedback/fb_none00", body: { status: "read" } },
  { m: "GET", re: /^\/admin\/devices$/, perm: "devices.read", sample: "/admin/devices" },
  { m: "PUT", re: /^\/admin\/devices\/[^/]+$/, perm: "devices.manage", sample: "/admin/devices/dev_none_000", body: {} },
  { m: "DELETE", re: /^\/admin\/devices\/[^/]+$/, perm: "devices.manage", sample: "/admin/devices/dev_none_000" },
  { m: "GET", re: /^\/admin\/audit$/, perm: "audit.read", sample: "/admin/audit" },
  { m: "GET", re: /^\/admin\/audit\/verify$/, perm: "audit.read", sample: "/admin/audit/verify" },
  { m: "POST", re: /^\/admin\/audit\/\d+\/rollback$/, perm: "audit.rollback", sample: "/admin/audit/999999/rollback", body: {} },
  { m: "GET", re: /^\/admin\/grants$/, perm: "agents.read", sample: "/admin/grants" },
  { m: "POST", re: /^\/admin\/grants$/, perm: "agents.grant", sample: "/admin/grants", body: {} },
  { m: "DELETE", re: /^\/admin\/grants\/[^/]+$/, perm: "agents.grant", sample: "/admin/grants/grant_none_0" },
  { m: "GET", re: /^\/admin\/drafts$/, perm: "agents.read", sample: "/admin/drafts" },
  { m: "POST", re: /^\/admin\/drafts\/[^/]+\/(approve|reject)$/, perm: "drafts.decide", sample: "/admin/drafts/d_none_0000/reject", body: {} },
  { m: "POST", re: /^\/admin\/agents\/[a-z0-9]+\/run$/, perm: "agents.run", sample: "/admin/agents/health/run", body: {} },
  { m: "GET", re: /^\/admin\/backup$/, perm: "backup.full", sample: "/admin/backup" },
  { m: "GET", re: /^\/admin\/members$/, perm: "members.read", sample: "/admin/members" },
  { m: "PUT", re: /^\/admin\/members\/[^/]+$/, perm: "members.manage", sample: "/admin/members/m_none_0000", body: { name: "x" } },
  { m: "DELETE", re: /^\/admin\/members\/[^/]+$/, perm: "members.manage", sample: "/admin/members/m_none_0000" },
  { m: "GET", re: /^\/admin\/invites$/, perm: "members.read", sample: "/admin/invites" },
  { m: "POST", re: /^\/admin\/invites$/, perm: "members.manage", sample: "/admin/invites", body: { role: "owner" } },
  { m: "DELETE", re: /^\/admin\/invites\/[^/]+$/, perm: "members.manage", sample: "/admin/invites/inv_none_000" },
  { m: "GET", re: /^\/admin\/staff-grants$/, perm: "members.read", sample: "/admin/staff-grants" },
  { m: "POST", re: /^\/admin\/staff-grants$/, perm: "grants.manage", sample: "/admin/staff-grants", body: {} },
  { m: "DELETE", re: /^\/admin\/staff-grants\/[^/]+$/, perm: "grants.manage", sample: "/admin/staff-grants/sg_none_0000" },
  { m: "GET", re: /^\/admin\/approvals$/, perm: "approvals.read", sample: "/admin/approvals" },
  { m: "POST", re: /^\/admin\/approvals\/[^/]+\/approve$/, perm: "approvals.decide", sample: "/admin/approvals/ap_none_0000/approve", body: {} },
  { m: "POST", re: /^\/admin\/approvals\/[^/]+\/reject$/, perm: "approvals.read", sample: "/admin/approvals/ap_none_0000/reject", body: {} },
  { m: "GET", re: /^\/admin\/v2\/overview$/, perm: "dashboard.read", sample: "/admin/v2/overview" },
  { m: "PUT", re: /^\/admin\/v2\/policy$/, perm: "config.write", sample: "/admin/v2/policy", body: { policy: { enforceE2e: true } } },
  { m: "POST", re: /^\/admin\/v2\/message$/, perm: "broadcasts.write", sample: "/admin/v2/message", body: { to: "user@gmail.com", ciphertext: "STV2:test" } },
  { m: "GET", re: /^\/admin\/community\/overview$/, perm: "dashboard.read", sample: "/admin/community/overview" },
  { m: "POST", re: /^\/admin\/community\/moderate$/, perm: "users.suspend", sample: "/admin/community/moderate", body: { userId: "STR-100201", op: "mute" } },
  { m: "POST", re: /^\/admin\/community\/notify$/, perm: "broadcasts.write", sample: "/admin/community/notify", body: { title: "تحديث", body: "رسالة", target: "all" } },
];

export function routePerm(method: string, path: string): RoutePerm | null {
  return ROUTE_PERMS.find((r) => r.m === method && r.re.test(path)) ?? null;
}

// ------------------------------------------------------------------ principal
export interface Principal {
  kind: "owner" | "member";
  id: string;            // "owner" or the member id
  role: Role;
  name: string;
  deviceId: string;
  perms: Set<string>;
  grants: Json[];
  refundLimit: Record<string, number>; // per currency; owner = Infinity (absent)
}
export const actorName = (p: Principal) => (p.kind === "owner" ? "owner:" + p.deviceId.slice(0, 8) : p.role + ":" + p.id);

export function settings(core: Core) {
  const s = core.getDoc<Json>("rbac", "settings") ?? {};
  return {
    twoPerson: s.twoPerson === "strict" ? "strict" : "auto",
    refundLimit: { EGP: 300, USD: 10, ...(s.refundLimit ?? {}) } as Record<string, number>,
    largeRefund: { EGP: 1000, USD: 30, ...(s.largeRefund ?? {}) } as Record<string, number>,
  };
}

export function activeStaffGrants(core: Core, memberId: string): Json[] {
  const now = core.now();
  return core.listDocs<Json>("staff_grants").filter((g) => g.memberId === memberId && !g.revoked && g.exp > now);
}

/** Resolves the signing device to a principal. Legacy owner devices (no role) stay owners: rc3 pairing keeps working. */
export function resolvePrincipal(core: Core, dev: Json): Principal | Response {
  if (!dev.role || dev.role === "owner") {
    return { kind: "owner", id: "owner", role: "owner", name: "owner", deviceId: dev.id, perms: new Set(PERMS), grants: [], refundLimit: {} };
  }
  const m = core.getDoc<Json>("members", String(dev.memberId ?? ""));
  if (!m || m.deviceId !== dev.id) return err(403, "device_not_paired");
  if (m.status === "revoked") return err(403, "member_revoked");
  if (m.status === "suspended") return err(403, "member_suspended");
  if (m.exp && m.exp <= core.now()) return err(403, "member_expired");
  const role = (MEMBER_ROLES as readonly string[]).includes(m.role) ? (m.role as Role) : "analyst";
  const perms = new Set<string>(ROLE_PERMS[role as Exclude<Role, "owner">]);
  const allowed = grantable(role);
  const grants = activeStaffGrants(core, m.id);
  const st = settings(core);
  const refundLimit: Record<string, number> = { ...st.refundLimit };
  for (const g of grants) {
    for (const p of g.perms ?? []) if (allowed.has(p)) perms.add(p);
    for (const [cur, v] of Object.entries((g.limits?.refundMax ?? {}) as Record<string, number>)) refundLimit[cur] = Math.max(refundLimit[cur] ?? 0, Number(v) || 0);
  }
  return { kind: "member", id: m.id, role, name: String(m.name ?? ""), deviceId: dev.id, perms, grants, refundLimit };
}

/** The permission a request needs. PUT /admin/plus: owner → prices.write (direct), others need prices.propose (→ owner approval). */
export function permFor(method: string, path: string): Perm | "self" | null {
  const r = routePerm(method, path);
  return r ? r.perm : null;
}
export function allowed(p: Principal, perm: Perm | "self" | null): boolean {
  if (p.kind === "owner") return true;
  if (perm === null) return false; // default deny
  return perm === "self" || p.perms.has(perm);
}

export function maskEmail(e: unknown): string {
  const s = String(e ?? "");
  const at = s.indexOf("@");
  if (at < 1) return s ? s[0] + "***" : "";
  return s[0] + "***@" + s.slice(at + 1);
}

// ------------------------------------------------------------------ signed audit envelopes
/** What the actor's device signed (the SUTOOR-ADMIN-v1 request); stored with every audit entry it caused. */
export interface Envelope { deviceId: string; m: string; p: string; ts: number; nonce: string; reauth: string; bodySha: string; sig: string }
export async function verifyEnvelope(core: Core, e: Json | null | undefined): Promise<boolean> {
  if (!e || typeof e !== "object") return false;
  const dev = core.getDoc<Json>("devices", String(e.deviceId ?? ""));
  if (!dev?.publicKey) return false;
  return verifyEd25519(dev.publicKey, canonicalRequest(String(e.m), String(e.p), Number(e.ts), String(e.nonce), String(e.reauth ?? ""), String(e.bodySha)), String(e.sig));
}

/** Verifies hash chain + every device signature in a seq window (paged so one call stays cheap on the free plan). */
export async function verifyAudit(core: Core, from: number, limit: number) {
  const chain = await core.verifyChain();
  const rows = core.sql.all<any>("SELECT seq, sig FROM audit WHERE seq >= ? ORDER BY seq ASC LIMIT ?", from, limit);
  let signed = 0, unsigned = 0; const bad: number[] = [];
  for (const r of rows) {
    if (!r.sig) { unsigned++; continue; }
    signed++;
    let env: Json | null = null;
    try { env = JSON.parse(r.sig); } catch { /* bad */ }
    let ok = await verifyEnvelope(core, env);
    if (ok && env?.approval) ok = await verifyEnvelope(core, env.approval);
    if (!ok) bad.push(r.seq);
  }
  const last = rows.length ? rows[rows.length - 1].seq : from - 1;
  return { ok: chain.ok && bad.length === 0, chain, checked: rows.length, from, to: last, signed, unsigned, badSignatures: bad, more: rows.length === limit };
}

// ------------------------------------------------------------------ the two-person rule
export type Danger = { kind: "killswitch" | "price" | "refund_large" | "role_gm"; summary: string; approver: "owner" | "owner_or_gm" };

function killDiff(cur: Json, next: Json): string[] {
  const out: string[] = [];
  if (next.maintenance?.on === true && !cur.maintenance?.on) out.push("maintenance");
  for (const [k, v] of Object.entries((next.flags ?? {}) as Json)) if (v === false && cur.flags?.[k] !== false) out.push("flag:" + k);
  return out;
}

/** Detects dangerous actions (V2_PLAN §3): global kill switch, large refund, price change, granting المدير العام. */
export function dangerOf(core: Core, p: Principal, M: string, path: string, body: Json): Danger | null {
  let m: RegExpMatchArray | null;
  const priceApprover = (): Danger["approver"] => (p.kind === "owner" ? "owner_or_gm" : "owner");
  if (M === "PUT" && path === "/admin/config") {
    const k = killDiff(core.config(), body.config ?? {});
    return k.length ? { kind: "killswitch", summary: "global off: " + k.join(", "), approver: "owner_or_gm" } : null;
  }
  if (M === "PUT" && path === "/admin/plus") return { kind: "price", summary: "prices/trial change", approver: priceApprover() };
  if (M === "POST" && (m = path.match(/^\/admin\/refunds\/([^/]+)$/))) {
    const st = settings(core); const cur = String(body.currency ?? "EGP").toUpperCase(); const amt = Number(body.amount) || 0;
    const large = st.largeRefund[cur] ?? 0;
    const lim = p.kind === "owner" ? Infinity : (p.refundLimit[cur] ?? 0);
    if (amt > large || amt > lim) return { kind: "refund_large", summary: `refund ${amt} ${cur} to ${m[1]}`, approver: "owner_or_gm" };
    return null;
  }
  // role_gm only when the actor may manage a GM at all: otherwise the route answers 403 instead of queueing a doomed approval.
  if (M === "POST" && path === "/admin/invites" && body.role === "gm" && canManageRole(p.role, "gm")) return { kind: "role_gm", summary: "invite a general manager", approver: "owner_or_gm" };
  if (M === "PUT" && (m = path.match(/^\/admin\/members\/([^/]+)$/)) && body.role === "gm" && canManageRole(p.role, "gm")) {
    const cur = core.getDoc<Json>("members", m[1]);
    if (cur && cur.role !== "gm") return { kind: "role_gm", summary: "promote " + m[1] + " to general manager", approver: "owner_or_gm" };
  }
  if (M === "POST" && (m = path.match(/^\/admin\/audit\/(\d+)\/rollback$/))) {
    const e = core.sql.all<any>("SELECT coll, doc_id, before FROM audit WHERE seq = ?", Number(m[1]))[0];
    if (e?.coll === "plus") return { kind: "price", summary: "roll back a price change", approver: priceApprover() };
    if (e?.coll === "config" && e.before) {
      const k = killDiff(core.config(), JSON.parse(e.before));
      if (k.length) return { kind: "killswitch", summary: "rollback turns off: " + k.join(", "), approver: "owner_or_gm" };
    }
  }
  if (M === "POST" && (m = path.match(/^\/admin\/drafts\/([^/]+)\/approve$/))) {
    const d = core.getDoc<Json>("drafts", m[1]);
    if (d?.kind === "flag" && d.payload?.value === false && core.config().flags[d.payload.flag as keyof ReturnType<Core["config"]>["flags"]] !== false)
      return { kind: "killswitch", summary: "agent draft turns off " + d.payload.flag, approver: "owner_or_gm" };
  }
  return null;
}

function activeApproverDevices(core: Core, rule: Danger["approver"]): Json[] {
  const now = core.now();
  return core.listDocs<Json>("devices").filter((d) => {
    if (d.revoked) return false;
    if (!d.role || d.role === "owner") return true;
    if (rule !== "owner_or_gm") return false;
    const m = core.getDoc<Json>("members", String(d.memberId ?? ""));
    return !!m && m.role === "gm" && m.status === "active" && (!m.exp || m.exp > now) && m.deviceId === d.id;
  });
}
/** "auto" mode: the owner alone (no second owner device, no active المدير العام) is never locked out of an emergency switch. */
export function hasSecondApprover(core: Core, p: Principal, rule: Danger["approver"]): boolean {
  return activeApproverDevices(core, rule).some((d) => d.id !== p.deviceId);
}

export function canApprove(approver: Principal, ap: Json): string | null {
  if (approver.deviceId === ap.requester.deviceId) return "same_device";
  if (approver.kind === "owner") return null;
  if (approver.role !== "gm") return "approver_role";
  if (ap.approver === "owner") return "owner_approval_required";
  if (approver.id === ap.requester.principalId) return "same_person";
  return null;
}

export function newId(prefix: string) { return prefix + randomToken(9).replace(/[^\w]/g, "x"); }

// ------------------------------------------------------------------ invites
export const INVITE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"; // Crockford base32, no I L O U
export const normalizeInvite = (code: string) => String(code ?? "").toUpperCase().replace(/[^0-9A-Z]/g, "");
export const inviteHash = (code: string) => sha256hex("SUTOOR-INVITE-v1:" + normalizeInvite(code));
export const inviteProofMessage = (codeHash: string, deviceId: string, publicKey: string) => ["SUTOOR-INVITE-v1", codeHash, deviceId, publicKey].join("\n");
export function newInviteCode(): string {
  const u = new Uint8Array(16); crypto.getRandomValues(u);
  const c = Array.from(u, (b) => INVITE_ALPHABET[b & 31]).join("");
  return c.match(/.{4}/g)!.join("-");
}

/** POST /admin/invites/accept — unauthenticated except by the one-time code + proof of the new device key. */
export async function acceptInvite(core: Core, req: Request): Promise<Response> {
  const ip = req.headers.get("cf-connecting-ip") ?? "local";
  if (!core.buckets.take("inv:" + ip, 5, 1)) return err(429, "rate_limited");
  const st = core.getDoc<Json>("security", "invites") ?? { fails: 0, lockedUntil: 0 };
  if (st.lockedUntil > core.now()) return err(429, "invites_locked");
  const b = (await req.json().catch(() => ({}))) as Json;
  const fail = (code: string, status = 403) => {
    st.fails = (st.fails ?? 0) + 1;
    if (st.fails >= 20) { st.fails = 0; st.lockedUntil = core.now() + HOUR; }
    core.writeDoc("security", "invites", st);
    return err(status, code);
  };
  const h = await inviteHash(String(b.code ?? ""));
  const ref = core.getDoc<Json>("invite_codes", h);
  const inv = ref ? core.getDoc<Json>("invites", ref.inviteId) : null;
  if (!inv) return fail("bad_invite");
  if (inv.status !== "open") return fail("invite_used");
  if (inv.exp <= core.now()) return fail("invite_expired");
  if (typeof b.deviceId !== "string" || !/^[A-Za-z0-9_-]{8,64}$/.test(b.deviceId) || typeof b.publicKey !== "string" || unb64(b.publicKey).length !== 32) return err(400, "bad_device");
  if (core.getDoc("devices", b.deviceId)) return err(409, "device_exists");
  if (!(await verifyEd25519(b.publicKey, inviteProofMessage(h, b.deviceId, b.publicKey), String(b.sig ?? "")))) return fail("bad_device_proof", 401);
  const memberId = newId("m_");
  const actor = { name: "invite:" + inv.id, sig: null };
  const member = { id: memberId, name: inv.name, role: inv.role, deviceId: b.deviceId, label: String(b.label ?? "").slice(0, 60), status: "active", createdAt: core.now(), invitedBy: inv.createdBy, inviteId: inv.id, exp: inv.memberExp ?? null };
  const dev = { id: b.deviceId, publicKey: b.publicKey, label: String(b.label ?? inv.name ?? "member").slice(0, 60), createdAt: core.now(), revoked: false, role: "member", memberId };
  await core.mutate(actor, "member.join", "members", memberId, member, "invite accepted (device-bound)");
  await core.mutate(actor, "device.add", "devices", b.deviceId, dev, "member device bound by invite");
  await core.mutate(actor, "invite.use", "invites", inv.id, { ...inv, status: "used", usedAt: core.now(), memberId }, "invite used once");
  core.writeDoc("invite_codes", h, null);
  core.writeDoc("security", "invites", { fails: 0, lockedUntil: 0 });
  return json({ ok: true, member: { id: memberId, role: inv.role, name: inv.name }, roleName: ROLE_NAMES[inv.role as Role] });
}

// ------------------------------------------------------------------ RBAC admin routes (called after the permission gate)
export interface Ctx { p: Principal; actor: { name: string; sig: Json | null }; reason: string; body: Json; approval?: Json }

export async function rbacRoutes(core: Core, M: string, url: URL, p: string, c: Ctx): Promise<Response | null> {
  const body = c.body; const me = c.p;
  const needReason = () => (c.reason.length < 3 ? err(400, "reason_required", "Every change needs a reason (audit log).") : null);
  let m: RegExpMatchArray | null;

  if (p === "/admin/me" && M === "GET") {
    return json({ ok: true, principal: { kind: me.kind, id: me.id, role: me.role, name: me.name, deviceId: me.deviceId, roleName: ROLE_NAMES[me.role] },
      perms: [...me.perms].sort(), grants: me.grants, refundLimit: me.kind === "owner" ? null : me.refundLimit, settings: settings(core) });
  }
  if (p === "/admin/rbac/roles" && M === "GET") {
    return json({ ok: true, roles: ROLES.map((r) => ({ id: r, name: ROLE_NAMES[r], perms: r === "owner" ? [...PERMS] : [...ROLE_PERMS[r]], grantable: [...grantable(r)], forbidden: r === "owner" ? [] : PERMS.filter((x) => !grantable(r).has(x) && !(ROLE_PERMS[r] as readonly string[]).includes(x)) })), perms: PERMS, ownerOnly: [...OWNER_ONLY] });
  }
  if (p === "/admin/rbac/settings" && M === "GET") return json({ ok: true, settings: settings(core) });
  if (p === "/admin/rbac/settings" && M === "PUT") {
    const r = needReason(); if (r) return r;
    const x = body.settings ?? {}; const cur = settings(core);
    const num = (o: unknown, d: Record<string, number>) => Object.fromEntries(Object.entries({ ...d, ...((o && typeof o === "object") ? o : {}) as Json }).filter(([k]) => /^[A-Z]{3}$/.test(k)).map(([k, v]) => [k, Math.max(0, Math.min(1e7, Number(v) || 0))]));
    const next = { twoPerson: x.twoPerson === "strict" ? "strict" : x.twoPerson === "auto" ? "auto" : cur.twoPerson, refundLimit: num(x.refundLimit, cur.refundLimit), largeRefund: num(x.largeRefund, cur.largeRefund) };
    return json({ ok: true, settings: next, seq: (await core.mutate(c.actor, "rbac.settings", "rbac", "settings", next, c.reason)).seq });
  }

  // ---------------- members
  if (p === "/admin/members" && M === "GET") {
    const devs = Object.fromEntries(core.listDocs<Json>("devices").map((d) => [d.id, d]));
    return json({ ok: true, members: core.listDocs<Json>("members").map((x) => ({ ...x, deviceRevoked: !!devs[x.deviceId]?.revoked, grants: activeStaffGrants(core, x.id).length, roleName: ROLE_NAMES[x.role as Role] })) });
  }
  if ((m = p.match(/^\/admin\/members\/([\w-]{4,64})$/))) {
    const r = needReason(); if (r) return r;
    const cur = core.getDoc<Json>("members", m[1]);
    if (!cur) return err(404, "not_found");
    if (cur.id === me.id) return err(403, "cannot_edit_self");
    if (!canManageRole(me.role, cur.role)) return err(403, "role_not_manageable");
    if (M === "PUT") {
      const role = body.role === undefined ? cur.role : body.role;
      if (!(MEMBER_ROLES as readonly string[]).includes(role) || !canManageRole(me.role, role)) return err(403, "role_not_manageable");
      if (cur.status === "revoked") return err(409, "member_revoked");
      const status = body.status === "suspended" ? "suspended" : body.status === "active" ? "active" : cur.status;
      const exp = body.exp === null ? null : body.exp !== undefined ? Number(body.exp) || null : cur.exp ?? null;
      const next = { ...cur, role, status, exp, name: body.name !== undefined ? String(body.name).slice(0, 60) : cur.name, updatedAt: core.now() };
      return json({ ok: true, member: next, seq: (await core.mutate(c.actor, role !== cur.role ? "member.role" : "member.update", "members", cur.id, next, c.reason)).seq });
    }
    if (M === "DELETE") { // instant: the member, its device and every grant stop working on the next request
      const next = { ...cur, status: "revoked", revokedAt: core.now() };
      const out = await core.mutate(c.actor, "member.revoke", "members", cur.id, next, c.reason);
      const d = core.getDoc<Json>("devices", cur.deviceId);
      if (d && !d.revoked) await core.mutate(c.actor, "device.revoke", "devices", d.id, { ...d, revoked: true }, c.reason);
      for (const g of activeStaffGrants(core, cur.id)) await core.mutate(c.actor, "grant.revoke", "staff_grants", g.id, { ...g, revoked: true, revokedAt: core.now() }, c.reason);
      return json({ ok: true, seq: out.seq });
    }
  }

  // ---------------- invites
  if (p === "/admin/invites" && M === "GET") return json({ ok: true, invites: core.listDocs<Json>("invites").map((i) => ({ ...i, expired: i.status === "open" && i.exp <= core.now() })) });
  if (p === "/admin/invites" && M === "POST") {
    const r = needReason(); if (r) return r;
    const role = String(body.role ?? "");
    if (!(MEMBER_ROLES as readonly string[]).includes(role)) return err(400, "bad_role");
    if (!canManageRole(me.role, role as Role)) return err(403, "role_not_manageable");
    const ttlH = Math.max(1, Math.min(168, Number(body.ttlHours ?? 48) || 48));
    let code: string | null = null; let h = String(body.codeHash ?? "").toLowerCase();
    if (!/^[0-9a-f]{64}$/.test(h)) { code = newInviteCode(); h = await inviteHash(code); }
    if (core.getDoc("invite_codes", h)) return err(409, "invite_code_exists");
    const id = newId("inv_");
    const inv = { id, role, name: String(body.name ?? "").slice(0, 60) || ROLE_NAMES[role as Role].en, note: String(body.note ?? "").slice(0, 200), status: "open", createdAt: core.now(), exp: core.now() + ttlH * HOUR,
      memberExp: body.memberExp ? Number(body.memberExp) || null : null, createdBy: c.actor.name, approvalId: c.approval?.id ?? null };
    core.writeDoc("invite_codes", h, { inviteId: id }); // never audited, never exported
    const out = await core.mutate(c.actor, "invite.create", "invites", id, inv, c.reason);
    return json({ ok: true, invite: inv, ...(code ? { code } : {}), seq: out.seq });
  }
  if ((m = p.match(/^\/admin\/invites\/([\w-]{4,64})$/)) && M === "DELETE") {
    const inv = core.getDoc<Json>("invites", m[1]); if (!inv) return err(404, "not_found");
    if (!canManageRole(me.role, inv.role)) return err(403, "role_not_manageable");
    if (inv.status !== "open") return err(409, "invite_closed");
    for (const r of core.sql.all<{ id: string; json: string }>("SELECT id, json FROM docs WHERE coll = 'invite_codes'")) if (JSON.parse(r.json).inviteId === inv.id) core.writeDoc("invite_codes", r.id, null);
    return json({ ok: true, seq: (await core.mutate(c.actor, "invite.revoke", "invites", inv.id, { ...inv, status: "revoked", revokedAt: core.now() }, c.reason || "revoked")).seq });
  }

  // ---------------- fine-grained staff grants (scope + expiry, instant revoke)
  if (p === "/admin/staff-grants" && M === "GET") {
    const q = url.searchParams.get("member");
    return json({ ok: true, grants: core.listDocs<Json>("staff_grants").filter((g) => !q || g.memberId === q).map((g) => ({ ...g, active: !g.revoked && g.exp > core.now() })) });
  }
  if (p === "/admin/staff-grants" && M === "POST") {
    const r = needReason(); if (r) return r;
    const mem = core.getDoc<Json>("members", String(body.memberId ?? ""));
    if (!mem || mem.status !== "active") return err(404, "member_not_found");
    if (!canManageRole(me.role, mem.role)) return err(403, "role_not_manageable");
    const perms = Array.isArray(body.perms) ? [...new Set(body.perms.map(String))].sort() : [];
    if (!perms.length) return err(400, "perms_required");
    const allow = grantable(mem.role);
    const bad = perms.filter((x) => !allow.has(x) || (me.kind !== "owner" && !me.perms.has(x)));
    if (bad.length) return json({ ok: false, error: "perm_not_grantable", message: "Not grantable to this role (or not held by you): " + bad.join(", "), perms: bad }, 403);
    const exp = Number(body.exp);
    if (!(exp > core.now()) || exp - core.now() > MAX_STAFF_GRANT_MS) return err(400, "bad_expiry", "Grants expire within 90 days.");
    const limits: Json = {};
    if (body.limits?.refundMax && typeof body.limits.refundMax === "object") limits.refundMax = Object.fromEntries(Object.entries(body.limits.refundMax as Json).filter(([k]) => /^[A-Z]{3}$/.test(k)).map(([k, v]) => [k, Math.max(0, Math.min(1e6, Number(v) || 0))]));
    const g = { id: newId("sg_"), memberId: mem.id, role: mem.role, perms, limits, exp, note: String(body.note ?? "").slice(0, 200), createdAt: core.now(), by: c.actor.name, revoked: false };
    return json({ ok: true, grant: g, seq: (await core.mutate(c.actor, "grant.staff", "staff_grants", g.id, g, c.reason)).seq });
  }
  if ((m = p.match(/^\/admin\/staff-grants\/([\w-]{4,64})$/)) && M === "DELETE") {
    const g = core.getDoc<Json>("staff_grants", m[1]); if (!g) return err(404, "not_found");
    if (!canManageRole(me.role, g.role)) return err(403, "role_not_manageable");
    return json({ ok: true, seq: (await core.mutate(c.actor, "grant.revoke", "staff_grants", g.id, { ...g, revoked: true, revokedAt: core.now() }, c.reason || "revoked")).seq });
  }

  // ---------------- approvals inbox
  if (p === "/admin/approvals" && M === "GET") {
    const all = core.listDocs<Json>("approvals").map((a) => (a.status === "pending" && a.exp <= core.now() ? { ...a, status: "expired" } : a));
    const mine = me.perms.has("approvals.decide") || me.kind === "owner" ? all : all.filter((a) => a.requester.principalId === me.id);
    return json({ ok: true, approvals: mine.slice(0, 100).map(({ body: _b, ...a }) => ({ ...a, bodyPreview: canonicalJson(_b).slice(0, 600) })) });
  }
  if ((m = p.match(/^\/admin\/approvals\/([\w-]{4,64})\/(approve|reject)$/)) && M === "POST") {
    const r = needReason(); if (r) return r;
    const ap = core.getDoc<Json>("approvals", m[1]); if (!ap) return err(404, "not_found");
    if (ap.status !== "pending") return err(409, "already_decided");
    if (ap.exp <= core.now()) return err(409, "approval_expired");
    if (m[2] === "reject") {
      const own = ap.requester.principalId === me.id;
      if (!own && !(me.kind === "owner" || me.perms.has("approvals.decide"))) return err(403, "forbidden");
      const next = { ...ap, status: own ? "cancelled" : "rejected", decidedAt: core.now(), decidedBy: c.actor.name, decisionReason: c.reason };
      return json({ ok: true, approval: next, seq: (await core.mutate(c.actor, "approval." + next.status, "approvals", ap.id, next, c.reason)).seq });
    }
    const why = canApprove(me, ap);
    if (why) return json({ ok: false, error: why, message: "Two-person rule: approve from a different device, as the owner or المدير العام." }, 403);
    return null; // executed by core (needs the dispatcher)
  }

  // ---------------- refunds (records only: real payments stay off until Play Billing is approved)
  if (p === "/admin/refunds" && M === "GET") return json({ ok: true, refunds: core.listDocs<Json>("refunds").slice(0, 200), limits: me.kind === "owner" ? null : me.refundLimit, large: settings(core).largeRefund });
  if ((m = p.match(/^\/admin\/refunds\/([\w@.+-]{1,96})$/)) && M === "POST") {
    const r = needReason(); if (r) return r;
    if (!core.getDoc("users", m[1])) return err(404, "user_not_found");
    const amount = Math.round((Number(body.amount) || 0) * 100) / 100;
    const currency = String(body.currency ?? "EGP").toUpperCase();
    if (!(amount > 0) || !/^[A-Z]{3}$/.test(currency)) return err(400, "bad_amount");
    const rf = { id: newId("rf_"), userId: m[1], amount, currency, note: String(body.note ?? "").slice(0, 300), status: "recorded", paymentExecuted: false, by: c.actor.name, approvalId: c.approval?.id ?? null, createdAt: core.now() };
    return json({ ok: true, refund: rf, seq: (await core.mutate(c.actor, "refund.record", "refunds", rf.id, rf, c.reason)).seq });
  }

  // ---------------- content (daily quote, themes) — served to readers by GET /v1/content
  if ((m = p.match(/^\/admin\/content\/([a-z]{2,16})$/))) {
    if (!["quote", "themes"].includes(m[1])) return err(404, "unknown_content");
    if (M === "GET") return json({ ok: true, content: core.getDoc("content", m[1]) });
    if (M === "PUT") {
      const r = needReason(); if (r) return r;
      const v = sanitizeContent(m[1], body.content);
      if (!v) return err(400, "bad_content");
      return json({ ok: true, content: v, seq: (await core.mutate(c.actor, "content." + m[1], "content", m[1], v, c.reason)).seq });
    }
  }

  // ---------------- support reply, anonymised export, audit verification
  if ((m = p.match(/^\/admin\/feedback\/(fb_[\w-]{6,40})\/reply$/)) && M === "POST") {
    const r = needReason(); if (r) return r;
    const f = core.getDoc<Json>("feedback", m[1]); if (!f) return err(404, "not_found");
    const text = String(body.text ?? "").trim().slice(0, 2000);
    if (text.length < 2) return err(400, "text_required");
    return json({ ok: true, seq: (await core.mutate(c.actor, "feedback.reply", "feedback", m[1], { ...f, status: "answered", reply: { text, by: c.actor.name, at: core.now() } }, c.reason)).seq });
  }
  if (p === "/admin/export/anon" && M === "GET") {
    const days = Math.max(1, Math.min(120, Number(url.searchParams.get("days") ?? 30) || 30));
    const from = new Date(core.now() - (days - 1) * DAY).toISOString().slice(0, 10);
    const metrics = core.sql.all<any>("SELECT day, key, n FROM metrics WHERE day >= ? AND key NOT LIKE '\\_%' ESCAPE '\\' ORDER BY day, key", from).map((x) => ({ day: x.day, key: x.key, n: Number(x.n) }));
    const crashes = core.sql.all<any>("SELECT day, format, vc, sdk, kind, SUM(n) AS n FROM crash WHERE day >= ? GROUP BY day, format, vc, sdk, kind ORDER BY day", from).map((x) => ({ ...x, n: Number(x.n) }));
    const rollups = core.listDocs<Json>("rollups").filter((x) => x.day >= from).map((x) => ({ day: x.day, dau: x.dau, crashes: x.crashes }));
    const plus = core.listDocs<Json>("memberships").filter((x) => x.plan && x.plan !== "none" && (x.until == null || x.until > core.now())).length;
    return json({ ok: true, kind: "sutoor-anon-export", days, from, generatedAt: core.now(), conversion: { users: core.listDocs("users").length, plus }, rollups, metrics, crashes });
  }
  if (p === "/admin/audit/verify" && M === "GET") {
    const from = Math.max(1, Number(url.searchParams.get("from") ?? 1) || 1);
    const limit = Math.max(1, Math.min(500, Number(url.searchParams.get("limit") ?? 200) || 200));
    return json({ ok: true, verify: await verifyAudit(core, from, limit) });
  }
  return null;
}

function sanitizeContent(kind: string, v: Json): Json | null {
  if (!v || typeof v !== "object") return null;
  const s = (x: unknown, n: number) => (x == null ? "" : String(x).slice(0, n));
  if (kind === "quote") {
    const text: Json = {};
    for (const [k, x] of Object.entries((v.text ?? {}) as Json)) if (/^[a-z]{2,3}(-[A-Z]{2})?$/.test(k) && typeof x === "string" && x.trim()) text[k] = x.slice(0, 600);
    if (!Object.keys(text).length) return null;
    return { text, author: s(v.author, 120), source: s(v.source, 200), date: s(v.date, 10) || null };
  }
  if (kind === "themes") {
    if (!Array.isArray(v.items) || v.items.length > 50) return null;
    const hexc = (x: unknown) => (/^#[0-9a-fA-F]{6}$/.test(String(x)) ? String(x) : null);
    const items = v.items.map((t: Json) => ({ id: s(t?.id, 32).replace(/[^\w-]/g, ""), name: s(t?.name, 60), bg: hexc(t?.bg), fg: hexc(t?.fg), accent: hexc(t?.accent) }));
    if (items.some((t: Json) => !t.id || !t.bg || !t.fg)) return null;
    return { items };
  }
  return null;
}

/** GET /v1/content — public, fail-open, cacheable. Old readers never call it. */
export function publicContent(core: Core): Response {
  return json({ ok: true, failOpen: true, quote: core.getDoc("content", "quote"), themes: core.getDoc("content", "themes") }, 200, { "cache-control": "public, max-age=3600" });
}
