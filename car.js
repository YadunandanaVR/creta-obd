/* Car screen (Android Auto). The phone keeps reading the car; this sends the few readings a driver needs to the
 * app's native car screen (CarMediaService), which draws them. One way only: nothing on the car screen can send
 * a command to the car. */
"use strict";
window.RECORD_HOOKS = window.RECORD_HOOKS || [];
window.CAR_SHOWN = !!window.AndroidBT?.carShown?.();   // true while the gauges are open on the car display
window.__carShown = v => { window.CAR_SHOWN = v; carPagesAt = 0; if (v) window.__carWake?.(); };

function carReadings() {
  const v = VEH(), rpm = L("0C"), spd = L("0D"), tp = tempPid(), temp = L(tp), tr = window.TRIPS?.current, B = battery();
  const g = window.COACH?.state?.gear, run = rpm > 300, rate = run ? window.TRIPS?.fuelRate?.()?.lph : null;
  const hot = tp === "0F" ? 65 : tp === "5C" ? 135 : 112, d = S.dtc || {};
  const codes = (d.stored || []).length + (d.pending || []).length;
  let warn = "";
  if (S.connected && !S.car_off) {
    if (temp >= hot) warn = tp === "0F" ? "" : "Engine is too hot. Stop safely and switch it off.";
    else if (S.readiness?.mil) warn = "Check-engine light is on. See Health on the phone when parked.";
    else if (run && B.v != null && B.v < 12.2) warn = "Battery isn't charging.";
  }
  const num = x => (typeof x === "number" && isFinite(x) ? +x.toFixed(2) : null);
  return {connected: !!S.connected, off: !!S.car_off, demo: !!ENGINE?.demo, name: vehName(),
    rpm: num(rpm), speed: num(spd), rpmMax: v.rpmMax, redline: v.redline,
    gear: g >= 0 && spd > 5 && typeof gearName === "function" ? gearName(g) : null,
    temp: num(temp), tempName: tp === "5C" ? "Engine oil" : tp === "0F" ? "Intake air" : "Coolant", tempHot: hot, tempWarm: tp === "0F" ? -40 : 70,
    volts: num(B.v), load: num(L("04")), throttle: num(L("11")), air: num(L("0F")),
    kmplNow: rate > 0.05 && spd > 5 ? num(spd / rate) : null, codes, warn,
    trip: tr ? {km: num(tr.distKm), min: Math.round(tr.durS / 60), kmpl: tr.fuelL > 0.05 ? num(tr.distKm / tr.fuelL) : null,
      cost: tr.fuelL > 0.05 ? `${tr.currency}${Math.round(tr.fuelL * tr.price)}` : null} : null};
}

/* The pages of the car screen, as tiles (CarTile). k: dial, gauge (p = how full, z = where red starts), number, icon or folder. */
const carTheme = () => {      // the phone's colours, as rrggbb-rrggbb-…
  const css = getComputedStyle(document.documentElement), x = document.createElement("canvas").getContext("2d");
  return ["bg", "panel", "line", "text", "muted", "ok", "warn", "bad"].map(n => { x.fillStyle = "#000"; x.fillStyle = css.getPropertyValue("--" + n).trim(); return x.fillStyle.slice(1); }).join("-");
};
function carPages() {
  const v = VEH(), B = battery(), T = window.TRIPS, tr = T?.current, st = window.COACH?.state, d = S.dtc || {}, live = S.live || {};
  const num = (x, n = 0) => typeof x === "number" && isFinite(x) ? x.toFixed(n) : "–", cut = s => { s = String(s ?? ""); return s.length > 90 ? s.slice(0, 88) + "…" : s; };
  const gauge = (id, s, x, u, lo, hi, n = 0, more = {}) => ({id, s, k: "gauge", v: num(x, n), u, t: `${num(x, n)} ${u}`, p: typeof x === "number" ? +((x - lo) / (hi - lo)).toFixed(3) : 0, ...more});
  const number = (id, s, x, u, t = `${x} ${u}`.trim(), c = "") => ({id, s: cut(s), k: "number", v: String(x), u, t: cut(t), c});
  const icon = (id, lvl, t, s = "") => ({id, k: "icon", t: cut(t), s: cut(s), v: {ok: "ok", warn: "!", bad: "x"}[lvl] || "i", c: lvl === "mute" ? "" : lvl});
  const folder = (id, t, s, x, items) => ({id, k: "folder", t, s, v: String(x), items});
  const day = ms => new Date(ms).toLocaleDateString(undefined, {day: "numeric", month: "short"});

  // ---- Drive: the phone's Drive page
  const tp = tempPid(), temp = L(tp), hot = tp === "0F" ? 65 : tp === "5C" ? 135 : 112, top = hot + 18, r = carReadings();
  const drive = [{id: "dial", k: "dial"},
    gauge("temp", r.tempName, temp, "°C", 0, top, 0, {z: +(hot / top).toFixed(3), c: temp >= hot ? "bad" : temp >= hot - 7 ? "warn" : temp >= r.tempWarm ? "ok" : ""}),
    gauge("volts", "Battery", B.v, "V", 10, 16, 1), gauge("now", "Mileage now", r.kmplNow, "km/L", 0, 30, 1)];
  if (tr) drive.push(number("tripkm", "This trip", num(tr.distKm, 1), "km"));
  if (L("2F") != null) drive.push(gauge("fuel", "Fuel level", L("2F"), "%", 0, 100));
  for (const [p, name, u, lo, hi] of MINIS) {
    const x = L(p); if (x == null || p === tp || p === "42" || p === "1F") continue;
    drive.push(lo != null || u === "°C" ? gauge("m" + p, name, x, u, lo ?? -10, hi ?? 80) : number("m" + p, name, num(x), u));
  }

  // ---- Health
  const all = [...new Set([...(d.stored || []), ...(d.pending || []), ...(d.permanent || [])])], health = [];
  if (S.readiness?.mil) health.push(icon("mil", "bad", "Check-engine light is on", "Look at Health on the phone when parked"));
  all.forEach(c => { const i = dtcInfo(c); health.push(icon("dtc" + c, SEV[i.sev][0], `${c}: ${i.d}`, `${SEV[i.sev][1]}. ${i.cause[0] || ""}`)); });
  if (d.updated && !all.length) health.push(icon("dtc", "ok", "No trouble codes", "Stored, pending and permanent"));
  if (S.connected) healthList().forEach((h, i) => health.push(icon("chk" + i, h.lvl, h.t, h.d)));
  if (B.pct != null) health.push(gauge("soc", "Battery charge, engine off", B.pct, "%", 0, 100, 0, {c: B.pct >= 75 ? "ok" : B.pct >= 50 ? "warn" : "bad"}));
  const bt = (S.bat_tests || []).at(-1);
  if (bt?.score != null) health.push(gauge("soh", `Battery health: ${bt.verdict}`, bt.score, "/100", 0, 100, 0, {c: bt.verdict === "Good" ? "ok" : bt.verdict === "Fair" ? "warn" : "bad"}));
  const mon = S.readiness?.monitors || [], ready = mon.filter(m => m.ready).length;
  if (mon.length) health.push({...gauge("mon", "Self-tests ready", ready, `of ${mon.length}`, 0, mon.length, 0, {c: ready === mon.length ? "ok" : "warn"}), t: `${ready} of ${mon.length}`});
  const cyl = d.updated ? window.HOOD?.cylHealth?.() : null;
  if (cyl) {
    const off = cyl.cyl.filter(c => c.lvl !== "ok");
    off.forEach(c => health.push(icon("cyl" + c.n, c.lvl, `Cylinder ${c.n}`, c.why)));
    if (!off.length) health.push(icon("cyl", "ok", `All ${cyl.cyl.length} cylinders OK`, "No misfire codes"));
    if (cyl.sd != null) health.push(number("idle", "Idle smoothness", "±" + num(cyl.sd), "rpm", cyl.sd < 15 ? "Smooth" : cyl.sd < 40 ? "Slightly uneven" : "Rough", cyl.sd < 15 ? "ok" : cyl.sd < 40 ? "warn" : "bad"));
  }

  // ---- Trips
  const trips = [], past = T?.tripsFor?.(v.id) || [], score = tr && st && tr.distKm > 0.5 ? window.COACH.scoreOf(st.counts, tr.distKm) : null;
  if (tr) {
    trips.push(number("tkm", "This trip", num(tr.distKm, 1), "km"), number("tmin", "Driving time", Math.round(tr.durS / 60), "min"));
    if (tr.fuelL > 0.05) trips.push(gauge("tavg", "Average", tr.distKm / tr.fuelL, "km/L", 0, 30, 1), number("tcost", "Fuel cost", `${tr.currency}${Math.round(tr.fuelL * tr.price)}`, `${num(tr.fuelL, 1)} L`, `${tr.currency}${Math.round(tr.fuelL * tr.price)}`));
    if (score != null) trips.push(gauge("tscore", `Driving: ${window.COACH.gradeOf(score)[0]}`, score, "/100", 0, 100, 0, {c: window.COACH.gradeOf(score)[1]}));
  }
  const month = past.filter(s => new Date(s.start).getMonth() === new Date().getMonth() && Date.now() - s.start < 32 * 864e5), sum = k => month.reduce((a, s) => a + (s[k] || 0), 0);
  if (month.length) trips.push(number("month", `This month, ${month.length} trip${month.length > 1 ? "s" : ""}${sum("cost") ? `, ${month[0].currency || "₹"}${Math.round(sum("cost"))}` : ""}`, num(sum("distKm")), "km"));
  past.slice(0, 12).forEach(s => trips.push(number("trip" + s.id, [day(s.start), `${Math.round(s.durS / 60)} min`, s.kmpl ? `${s.kmpl.toFixed(1)} km/L` : "", s.drive != null ? `score ${s.drive}` : ""].filter(Boolean).join(", "), num(s.distKm, 1), "km")));

  // ---- More: every live reading, the driving coach and the alerts
  const readings = Object.entries(live).filter(([p, x]) => x?.value != null && p !== "01").map(([p, x]) => typeof x.value === "number"
    ? number("l" + p, x.name, Number.isInteger(x.value) ? x.value : x.value.toFixed(x.unit === "V" || x.unit === "λ" ? 2 : 1), x.unit || "") : icon("l" + p, "mute", x.value, x.name));
  (window.HIDDEN?.customs?.() || []).forEach((c, i) => { const x = window.HIDDEN.customVals?.[i]?.v; if (x != null) readings.push(number("c" + i, c.name || c.req, x, c.unit || "")); });
  const coach = [], EV = window.COACH?.EV || {}, scores = past.filter(s => s.drive != null).slice(0, 12);
  if (score != null) coach.push(gauge("cscore", "This trip", score, "/100", 0, 100, 0, {c: window.COACH.gradeOf(score)[1]}));
  if (scores.length) coach.push(gauge("cavg", `Average of ${scores.length} trip${scores.length > 1 ? "s" : ""}`, scores.reduce((a, s) => a + s.drive, 0) / scores.length, "/100", 0, 100));
  Object.entries(st?.counts || {}).sort((a, b) => EV[b[0]][1] * b[1] - EV[a[0]][1] * a[1]).forEach(([k, n]) => coach.push(number("ev" + k, EV[k][2], n + "×", "", EV[k][0], "warn")));
  if (st && !Object.keys(st.counts).length) coach.push(icon("evok", "ok", "Smooth driving", "Nothing to improve on this trip"));
  const al = alertCfg(), alerts = ALERT_DEFS.map(a => { const c = al[a.id], hit = c.on && a.id !== "dtc" && S.connected && a.test(c.lim);
    return icon("al" + a.id, hit ? "bad" : c.on ? "ok" : "mute", a.name, hit || (c.on ? `On${a.unit && c.lim ? `, at ${c.lim} ${a.unit}` : ""}` : "Off")); });
  const more = [folder("live", "All live data", `${readings.length} readings`, readings.length, readings), folder("coach", "Driving coach", score != null ? `This trip: ${score}/100` : "Tips for your driving", score ?? "–", coach),
    folder("alerts", "Alerts", "Change them on the phone", alerts.filter(a => a.c === "bad").length || "OK", alerts), icon("car", "mute", vehName(), S.connected ? `Connected${ENGINE?.demo ? " (demo)" : ""}` : "Not connected")];
  return [["Drive", drive], ["Health", health], ["Trips", trips], ["More", more]].map(([id, items]) => ({id, t: id, k: "folder", items}));
}

let carPagesAt = 0;
window.RECORD_HOOKS.push(() => {
  if (typeof window.AndroidBT?.carData !== "function") return;
  window.AndroidBT.carData(JSON.stringify(carReadings()));
  const t = Date.now();
  if (typeof window.AndroidBT.carPages !== "function" || t - carPagesAt < (window.CAR_SHOWN ? 1000 : 10000)) return;
  carPagesAt = t;
  try { window.AndroidBT.carPages(JSON.stringify({theme: carTheme(), pages: carPages()})); } catch (e) { console.error("car pages", e); }
});
