// إغاثة (Eghatha) API — demo emergency dispatch.
// All access via service role; tables have RLS with no anon policies.
import { createClient } from "jsr:@supabase/supabase-js@2";

const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
const VERSION = "1.0.1";
const APK_URL = "https://github.com/eslamfifty40-byte/Eghatha/releases/download/v1.0.1/Eghatha.apk";
const FRESH_MS = 10 * 60 * 1000;      // vehicle location freshness for assignment
const ASSIGN_TIMEOUT_MS = 120 * 1000; // unanswered assignment is re-routed

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "content-type, authorization, apikey",
  "Access-Control-Allow-Methods": "POST, GET, OPTIONS",
};
const json = (o: unknown, s = 200) =>
  new Response(JSON.stringify(o), { status: s, headers: { ...cors, "content-type": "application/json" } });

async function sha(s: string) {
  const b = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, "0")).join("");
}
const token = () => crypto.randomUUID() + crypto.randomUUID().replace(/-/g, "");
const code6 = () => String(Math.floor(100000 + Math.random() * 900000));
function haversine(a: number, b: number, c: number, d: number) {
  const R = 6371000, p = Math.PI / 180;
  const x = Math.sin((c - a) * p / 2) ** 2 + Math.cos(a * p) * Math.cos(c * p) * Math.sin((d - b) * p / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(x));
}
const now = () => new Date().toISOString();

async function assign(req: any) {
  const { data: vs } = await db.from("eghatha_vehicles").select("*")
    .eq("type", req.type).eq("approved", true).eq("status", "available");
  const rejected: string[] = req.rejected || [];
  const cand = (vs || []).filter((v: any) =>
    v.lat != null && v.last_seen && Date.now() - Date.parse(v.last_seen) < FRESH_MS && !rejected.includes(v.id));
  cand.sort((x: any, y: any) => haversine(req.lat, req.lng, x.lat, x.lng) - haversine(req.lat, req.lng, y.lat, y.lng));
  const v = cand[0];
  const patch = v
    ? { status: "assigned", vehicle_id: v.id, assigned_at: now(), updated_at: now() }
    : { status: "no_vehicle", vehicle_id: null, assigned_at: null, updated_at: now() };
  const { data } = await db.from("eghatha_requests").update(patch).eq("id", req.id).select().single();
  return data;
}
async function maybeTimeout(req: any) {
  if (req?.status === "assigned" && req.assigned_at && Date.now() - Date.parse(req.assigned_at) > ASSIGN_TIMEOUT_MS) {
    const rejected = [...(req.rejected || []), req.vehicle_id];
    const { data } = await db.from("eghatha_requests")
      .update({ rejected, vehicle_id: null, status: "searching", updated_at: now() }).eq("id", req.id).select().single();
    return assign(data);
  }
  return req;
}
async function citizenOf(t: string) {
  if (!t) return null;
  const { data } = await db.from("eghatha_citizens").select("*").eq("token_hash", await sha(t)).maybeSingle();
  return data;
}
async function vehicleOf(t: string) {
  if (!t) return null;
  const { data } = await db.from("eghatha_vehicles").select("*").eq("token_hash", await sha(t)).maybeSingle();
  return data;
}
async function isAdmin(t: string) {
  if (!t) return false;
  const { data } = await db.from("eghatha_admin").select("*").eq("id", 1).maybeSingle();
  return !!data && data.token_hash === (await sha(t));
}
function pubReq(r: any, v?: any) {
  return {
    id: r.id, type: r.type, status: r.status, lat: r.lat, lng: r.lng, note: r.note,
    phone: r.phone, created_at: r.created_at,
    vehicle: v ? { plate: v.plate, type: v.type, lat: v.lat, lng: v.lng, status: v.status,
      distance_m: v.lat != null ? Math.round(haversine(r.lat, r.lng, v.lat, v.lng)) : null } : null,
  };
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  let b: any = {};
  try { b = await req.json(); } catch { /* GET */ }
  const a = b.action || new URL(req.url).searchParams.get("action") || "";
  try {
    if (a === "version") return json({ ok: true, version: VERSION, apk_url: APK_URL });

    if (a === "otp_request") {
      const phone = String(b.phone || "").replace(/[^\d+]/g, "");
      if (phone.length < 10) return json({ ok: false, error: "رقم الموبايل مش مظبوط" }, 400);
      const c = code6();
      await db.from("eghatha_otps").upsert({ phone, code_hash: await sha(c), expires_at: new Date(Date.now() + 10 * 60000).toISOString() });
      // Demo delivery: code is shown in-app (labelled). Official deployment sends it via the authority's SMS/Telegram channel.
      return json({ ok: true, demo_code: c, demo: true });
    }
    if (a === "otp_verify") {
      const phone = String(b.phone || "").replace(/[^\d+]/g, "");
      const { data: o } = await db.from("eghatha_otps").select("*").eq("phone", phone).maybeSingle();
      if (!o || Date.parse(o.expires_at) < Date.now() || o.code_hash !== (await sha(String(b.code || ""))))
        return json({ ok: false, error: "الكود غلط أو انتهى" }, 400);
      const t = token();
      await db.from("eghatha_citizens").upsert({ phone, token_hash: await sha(t) }, { onConflict: "phone" });
      await db.from("eghatha_otps").delete().eq("phone", phone);
      return json({ ok: true, token: t, phone });
    }
    if (a === "citizen_request") {
      const c = await citizenOf(b.token);
      if (!c) return json({ ok: false, error: "سجّل دخولك الأول" }, 401);
      if (!["ambulance", "police", "fire"].includes(b.type) || b.lat == null || b.lng == null)
        return json({ ok: false, error: "بيانات الطلب ناقصة" }, 400);
      const { data: r } = await db.from("eghatha_requests").insert({
        citizen_id: c.id, phone: c.phone, type: b.type, lat: b.lat, lng: b.lng, note: String(b.note || "").slice(0, 300),
      }).select().single();
      const assigned = await assign(r);
      let v = null;
      if (assigned.vehicle_id) v = (await db.from("eghatha_vehicles").select("*").eq("id", assigned.vehicle_id).single()).data;
      return json({ ok: true, request: pubReq(assigned, v) });
    }
    if (a === "citizen_status" || a === "citizen_cancel" || a === "citizen_retry") {
      const c = await citizenOf(b.token);
      if (!c) return json({ ok: false, error: "سجّل دخولك الأول" }, 401);
      let { data: r } = await db.from("eghatha_requests").select("*").eq("id", b.request_id).eq("citizen_id", c.id).maybeSingle();
      if (!r) return json({ ok: false, error: "الطلب مش موجود" }, 404);
      if (a === "citizen_cancel" && !["done", "cancelled"].includes(r.status)) {
        if (r.vehicle_id) await db.from("eghatha_vehicles").update({ status: "available" }).eq("id", r.vehicle_id);
        r = (await db.from("eghatha_requests").update({ status: "cancelled", updated_at: now() }).eq("id", r.id).select().single()).data;
      } else if (a === "citizen_retry" && r.status === "no_vehicle") {
        r = await assign(r);
      } else {
        r = await maybeTimeout(r);
      }
      let v = null;
      if (r.vehicle_id) v = (await db.from("eghatha_vehicles").select("*").eq("id", r.vehicle_id).single()).data;
      return json({ ok: true, request: pubReq(r, v) });
    }
    if (a === "vehicle_login") {
      const { data: v } = await db.from("eghatha_vehicles").select("*")
        .eq("plate", String(b.plate || "").trim()).eq("type", b.type).maybeSingle();
      if (!v || v.activation_hash !== (await sha(String(b.code || "").trim())))
        return json({ ok: false, error: "رقم العربية أو كود التفعيل غلط" }, 400);
      if (!v.approved) return json({ ok: false, error: "العربية لسه مش معتمدة من الإدارة" }, 403);
      const t = token();
      await db.from("eghatha_vehicles").update({ token_hash: await sha(t), status: "available", last_seen: now() }).eq("id", v.id);
      return json({ ok: true, token: t, plate: v.plate, type: v.type });
    }
    if (a === "vehicle_heartbeat") {
      const v = await vehicleOf(b.token);
      if (!v) return json({ ok: false, error: "سجّل دخول العربية الأول" }, 401);
      const patch: any = { last_seen: now() };
      if (b.lat != null && b.lng != null) { patch.lat = b.lat; patch.lng = b.lng; }
      if (["available", "busy", "offline"].includes(b.status) && v.status !== "busy") patch.status = b.status;
      if (b.status === "offline") patch.status = "offline";
      await db.from("eghatha_vehicles").update(patch).eq("id", v.id);
      let { data: r } = await db.from("eghatha_requests").select("*").eq("vehicle_id", v.id)
        .in("status", ["assigned", "accepted", "enroute", "arrived"]).order("created_at", { ascending: false }).limit(1).maybeSingle();
      if (r) r = await maybeTimeout(r);
      const stillMine = r && r.vehicle_id === v.id && ["assigned", "accepted", "enroute", "arrived"].includes(r.status);
      return json({ ok: true, vehicle: { plate: v.plate, type: v.type, status: patch.status || v.status },
        request: stillMine ? pubReq(r, { ...v, ...patch }) : null });
    }
    if (a === "vehicle_respond") {
      const v = await vehicleOf(b.token);
      if (!v) return json({ ok: false, error: "سجّل دخول العربية الأول" }, 401);
      const { data: r } = await db.from("eghatha_requests").select("*").eq("id", b.request_id).maybeSingle();
      if (!r) return json({ ok: false, error: "الطلب مش موجود" }, 404);
      // Idempotent retries (lost responses): already accepted/rejected by this vehicle = ok.
      if (b.accept && r.vehicle_id === v.id && ["accepted", "enroute", "arrived", "done"].includes(r.status))
        return json({ ok: true, request: pubReq(r, v) });
      if (!b.accept && (r.rejected || []).includes(v.id)) return json({ ok: true, rejected: true });
      if (r.vehicle_id !== v.id || r.status !== "assigned") return json({ ok: false, error: "الطلب مش متاح" }, 400);
      if (b.accept) {
        await db.from("eghatha_vehicles").update({ status: "busy" }).eq("id", v.id);
        const { data } = await db.from("eghatha_requests").update({ status: "accepted", updated_at: now() }).eq("id", r.id).select().single();
        return json({ ok: true, request: pubReq(data, v) });
      }
      const rejected = [...(r.rejected || []), v.id];
      const { data } = await db.from("eghatha_requests")
        .update({ rejected, vehicle_id: null, status: "searching", updated_at: now() }).eq("id", r.id).select().single();
      await assign(data);
      return json({ ok: true, rejected: true });
    }
    if (a === "vehicle_progress") {
      const v = await vehicleOf(b.token);
      if (!v) return json({ ok: false, error: "سجّل دخول العربية الأول" }, 401);
      if (!["enroute", "arrived", "done"].includes(b.status)) return json({ ok: false, error: "حالة غلط" }, 400);
      const { data: r } = await db.from("eghatha_requests").update({ status: b.status, updated_at: now() })
        .eq("id", b.request_id).eq("vehicle_id", v.id).select().maybeSingle();
      if (!r) return json({ ok: false, error: "الطلب مش موجود" }, 404);
      if (b.status === "done") await db.from("eghatha_vehicles").update({ status: "available" }).eq("id", v.id);
      return json({ ok: true, request: pubReq(r, v) });
    }
    if (a === "admin_login") {
      const { data: adm } = await db.from("eghatha_admin").select("*").eq("id", 1).maybeSingle();
      if (!adm || adm.password_hash !== (await sha(String(b.password || ""))))
        return json({ ok: false, error: "كلمة سر الإدارة غلط" }, 400);
      const t = token();
      await db.from("eghatha_admin").update({ token_hash: await sha(t) }).eq("id", 1);
      return json({ ok: true, token: t });
    }
    if (a === "admin_create_vehicle") {
      if (!(await isAdmin(b.token))) return json({ ok: false, error: "دخول الإدارة مطلوب" }, 401);
      const plate = String(b.plate || "").trim();
      if (!plate || !["ambulance", "police", "fire"].includes(b.type))
        return json({ ok: false, error: "رقم العربية ونوعها مطلوبين" }, 400);
      const c = code6();
      const { data, error } = await db.from("eghatha_vehicles")
        .upsert({ plate, type: b.type, activation_hash: await sha(c), approved: true }, { onConflict: "plate" })
        .select().single();
      if (error) return json({ ok: false, error: error.message }, 400);
      return json({ ok: true, vehicle: { id: data.id, plate: data.plate, type: data.type }, activation_code: c });
    }
    if (a === "admin_toggle_vehicle") {
      if (!(await isAdmin(b.token))) return json({ ok: false, error: "دخول الإدارة مطلوب" }, 401);
      await db.from("eghatha_vehicles").update({ approved: !!b.approved }).eq("id", b.id);
      return json({ ok: true });
    }
    if (a === "admin_list") {
      if (!(await isAdmin(b.token))) return json({ ok: false, error: "دخول الإدارة مطلوب" }, 401);
      const { data: vs } = await db.from("eghatha_vehicles").select("id,plate,type,approved,status,lat,lng,last_seen").order("created_at");
      const { data: rs } = await db.from("eghatha_requests").select("*").order("created_at", { ascending: false }).limit(50);
      const stats = {
        vehicles: (vs || []).length,
        available: (vs || []).filter((v: any) => v.status === "available").length,
        requests_total: (rs || []).length,
        requests_active: (rs || []).filter((r: any) => !["done", "cancelled", "no_vehicle"].includes(r.status)).length,
        requests_done: (rs || []).filter((r: any) => r.status === "done").length,
      };
      return json({ ok: true, vehicles: vs || [], requests: (rs || []).map((r: any) => pubReq(r)), stats });
    }
    return json({ ok: false, error: "action غير معروف" }, 400);
  } catch (e) {
    return json({ ok: false, error: String(e?.message || e) }, 500);
  }
});
