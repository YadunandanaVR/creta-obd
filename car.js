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
    rpm: num(rpm), speed: num(spd), rpmMax: v.rpmMax, redline: v.redline, speedMax: v.speedMax,
    gear: g >= 0 && spd > 5 && typeof gearName === "function" ? gearName(g) : null,
    temp: num(temp), tempName: tp === "5C" ? "Engine oil" : tp === "0F" ? "Intake air" : "Coolant", tempHot: hot, tempWarm: tp === "0F" ? -40 : 70,
    volts: num(B.v), load: num(L("04")), throttle: num(L("11")), air: num(L("0F")),
    kmplNow: rate > 0.05 && spd > 5 ? num(spd / rate) : null, codes, warn,
    trip: tr ? {km: num(tr.distKm), min: Math.round(tr.durS / 60), kmpl: tr.fuelL > 0.05 ? num(tr.distKm / tr.fuelL) : null,
      cost: tr.fuelL > 0.05 ? `${tr.currency}${Math.round(tr.fuelL * tr.price)}` : null} : null};
}

/* The pages of the car screen, as tiles (CarTile). i: symbol, g: heading, row: 1 = a full-width line instead of a tile.
 * k: what the large view shows: speed, gauge (p = how full, z = where red starts), number, icon, view (4 gauges) or table (3 lines).
 * Android Auto reloads a whole list when anything in it changes, which shows as a blink. So t, s, i, c and v may only
 * change in clear steps (hold). The figures that follow the car go in cells, which the large view shows as text. Its picture shows pics, which move in
 * steps too: Android Auto puts a blurred copy of the picture behind everything, so each new one flickers. */
const heldAt = {};
const hold = (id, x, step) => typeof x !== "number" || !isFinite(x) ? null : heldAt[id] != null && Math.abs(x - heldAt[id]) < step ? heldAt[id] : (heldAt[id] = x);
const carTheme = () => {      // the phone's colours, as rrggbb-rrggbb-…
  const css = getComputedStyle(document.documentElement), x = document.createElement("canvas").getContext("2d");
  return ["bg", "panel", "line", "text", "muted", "ok", "warn", "bad"].map(n => { x.fillStyle = "#000"; x.fillStyle = css.getPropertyValue("--" + n).trim(); return x.fillStyle.slice(1); }).join("-");
};
const CAR_GROUP_ICON = {"Engine": "engine", "Temperatures": "temp", "Fuel & Air": "fuel", "Oxygen sensors": "air", "Emissions": "leaf", "Electrical": "battery", "Distance & Time": "trips"};
function carPages() {
  const v = VEH(), B = battery(), T = window.TRIPS, tr = T?.current, st = window.COACH?.state, d = S.dtc || {}, live = S.live || {}, r = carReadings();
  const run = L("0C") > 300, cur = tr?.currency || v.currency || "₹";
  const num = (x, n = 0) => typeof x === "number" && isFinite(x) ? x.toFixed(n) : "–";
  // whole sentences, as many as fit on one line of the car's screen
  const short = (s, max = 62) => { s = String(s ?? ""); let o = ""; for (const p of s.split(/(?<=[.!?]) /)) { if (o && (o + " " + p).length > max) break; o = (o + " " + p).trim(); } return o.length > 90 ? o.slice(0, 88) + "…" : o; };
  const gauge = (id, t, i, s, x, u, lo, hi, n = 0, more = {}) => ({id, t, i, s, k: "gauge", v: num(x, n), u, p: typeof x === "number" ? +((x - lo) / (hi - lo)).toFixed(3) : 0, ...more});
  const number = (id, t, i, s, x, u, more = {}) => ({id, t, i, s, k: "number", v: String(x), u, ...more});
  const row = (id, lvl, t, s, g, i) => ({id, k: "icon", row: 1, t: short(t, 90), s: short(s), g, i: i || {ok: "ok", warn: "warn", bad: "bad"}[lvl] || "info", c: lvl === "mute" ? "" : lvl});
  const line = x => ({...x, row: 1});
  const steady = (s, other) => short(String(s ?? "").split(/(?<=[.!?]) /).filter(p => !/\d/.test(p)).join(" ")) || other;   // only the sentences without figures
  const folder = (id, t, s, i, items, c = "") => ({id, k: "folder", row: 1, t, s, i, c, items});
  const day = ms => new Date(ms).toLocaleDateString(undefined, {day: "numeric", month: "short"}), many = (n, w) => `${n} ${w}${n === 1 ? "" : "s"}`;

  // ---- Drive
  const tp = tempPid(), temp = L(tp), hot = r.tempHot, top = hot + 18, load = L("04"), fuel = L("2F");
  const heat = temp == null ? ["", ""] : temp >= hot ? ["Too hot", "bad"] : temp >= hot - 7 ? ["Getting hot", "warn"] : temp >= r.tempWarm ? ["Normal", "ok"] : [run ? "Warming up" : "Cold", ""];
  const volt = B.v == null ? ["", ""] : run ? (B.v >= 12.8 ? ["Charging", "ok"] : ["Not charging", "bad"])
    : B.pct >= 75 ? ["Good, engine off", "ok"] : B.pct >= 50 ? ["Fair, engine off", "warn"] : ["Low, engine off", "bad"];
  const gTemp = gauge("temp", r.tempName, "temp", heat[0] || "Tap to see it live", temp, "°C", 0, top, 0, {z: +(hot / top).toFixed(3), c: heat[1]});
  const gVolt = gauge("volts", "Battery", "battery", volt[0], B.v, "V", 10, 16, 1, {c: volt[1]});
  const gNow = gauge("now", "Mileage now", "leaf", "Tap to see it live", r.kmplNow, "km/L", 0, 30, 1);
  const gLoad = gauge("load", "Engine load", "engine", "Tap to see it live", load, "%", 0, 100), gThr = gauge("throttle", "Throttle", "pedal", "Tap to see it live", L("11"), "%", 0, 100);
  const km = number("vkm", "Distance", "trips", "", num(tr?.distKm ?? 0, 1), "km"), min = number("vmin", "Time", "clock", "", Math.round((tr?.durS || 0) / 60), "min");
  const cost = number("vcost", "Fuel cost", "fuel", "", tr?.fuelL > 0.05 ? `${cur}${Math.round(tr.fuelL * tr.price)}` : "–", ""), avg = gauge("vavg", "Average", "leaf", "", tr?.fuelL > 0.05 ? tr.distKm / tr.fuelL : null, "km/L", 0, 30, 1);
  // gauges that only move in steps, for the cards and the pictures
  const still = (live, x, step, lo, hi, n) => { const h = hold(live.id, x, step); return {...live, v: num(h, n), p: h == null ? 0 : +((h - lo) / (hi - lo)).toFixed(3)}; };
  const kmNow = tr?.distKm ?? 0, money = tr?.fuelL > 0.05 ? tr.fuelL * tr.price : null, mean = tr?.fuelL > 0.05 ? tr.distKm / tr.fuelL : null;
  const pTemp = still(gTemp, temp, 5, 0, top, 0), pVolt = still(gVolt, B.v, 0.5, 10, 16, 1);
  const pKm = {...km, v: String(Math.floor(kmNow))}, pMin = {...min, v: String(Math.floor((tr?.durS || 0) / 300) * 5)};
  const pCost = {...cost, v: money == null ? "–" : `${cur}${Math.floor(money / 10) * 10}`}, pAvg = still(avg, mean, 1, 0, 30, 0);
  const gFuel = gauge("fuel", "Fuel", "fuel", fuel < 12 ? "Fill up soon" : "Enough in the tank", fuel, "%", 0, 100, 0, {c: fuel != null && fuel < 12 ? "warn" : ""}), pFuel = still(gFuel, fuel, 5, 0, 100, 0);
  const gAir = gauge("air", "Intake air", "air", "Into the engine", L("0F"), "°C", -10, 80), pAir = still(gAir, L("0F"), 6, -10, 80, 0);
  const gOut = gauge("out", "Outside", "sun", "Air temperature", L("46"), "°C", -10, 55), pOut = still(gOut, L("46"), 3, -10, 55, 0);
  const has = (...a) => a.filter(x => x.v !== "–").slice(0, 4);
  const drive = [{id: "dial", k: "speed", t: "Speed", s: "Speed and revs", i: "drive", pics: has(pTemp, pVolt, fuel != null ? pFuel : pAvg, pKm)}, {...pTemp, cells: [gTemp]}, {...pVolt, cells: [gVolt]},
    {id: "vengine", k: "view", t: "Engine", s: "Heat, battery, load", i: "engine", cells: [gTemp, gVolt, gLoad, gThr], pics: has(pTemp, pVolt, ...(tp !== "0F" ? [pAir] : []), pOut, pFuel)},
    {id: "vtrip", k: "view", t: "Trip", s: "Mileage and cost", i: "trips", cells: [km, cost, gNow, avg], pics: [pKm, pMin, pAvg, pCost]}];
  if (fuel != null) drive.push({...pFuel, cells: [gFuel]});
  if (tp !== "0F" && L("0F") != null) drive.push({...pAir, cells: [gAir]});
  if (L("46") != null) drive.push({...pOut, cells: [gOut]});
  drive.push({id: "vdial", k: "speed", t: "Moving dial", s: "Screen may flicker", i: "drive"});

  // ---- Health: what needs attention first
  const all = [...new Set([...(d.stored || []), ...(d.pending || []), ...(d.permanent || [])])], checks = [];
  if (S.readiness?.mil) checks.push(["mil", "bad", "Check-engine light is on", "See Health on the phone when parked", "engine"]);
  all.forEach(c => { const i = dtcInfo(c); checks.push(["dtc" + c, SEV[i.sev][0], `${c}: ${i.d}`, `${SEV[i.sev][1]}. ${i.cause[0] || ""}`]); });
  if (d.updated && !all.length) checks.push(["dtc", "ok", "No trouble codes", "Nothing stored, pending or permanent"]);
  if (S.connected) healthList().forEach(h => { if (h.t !== "Idle speed") checks.push(["chk" + h.t, h.lvl, h.t, steady(h.d, h.lvl === "ok" ? "Normal" : "See the phone for details")]); });   // "Idle speed" comes and goes at every stop
  const cyl = d.updated ? window.HOOD?.cylHealth?.() : null;
  if (cyl) {
    const off = cyl.cyl.filter(c => c.lvl !== "ok");
    if (off.length > 1 && off.every(c => c.why === off[0].why)) checks.push(["cyls", off[0].lvl, `Misfire, ${off.length} cylinders`, off[0].why, "cylinder"]);
    else off.forEach(c => checks.push(["cyl" + c.n, c.lvl, `Cylinder ${c.n}`, c.why, "cylinder"]));
    if (!off.length) checks.push(["cyl", "ok", `All ${cyl.cyl.length} cylinders are fine`, "No misfires reported", "cylinder"]);
  }
  const look = checks.filter(c => c[1] === "bad" || c[1] === "warn").sort((a, b) => (a[1] === "warn") - (b[1] === "warn"));
  const health = look.map(([id, l, t, s, i]) => row(id, l, t, s, "Needs attention", i));
  if (B.pct != null) health.push(line(gauge("soc", "Battery charge", "battery", "With the engine off", B.pct, "%", 0, 100, 0, {g: "Tests", c: B.pct >= 75 ? "ok" : B.pct >= 50 ? "warn" : "bad"})));

  const bt = (S.bat_tests || []).at(-1);
  if (bt?.score != null) health.push(line(gauge("soh", "Battery health", "battery", bt.verdict, bt.score, "/100", 0, 100, 0, {g: "Tests", c: bt.verdict === "Good" ? "ok" : bt.verdict === "Fair" ? "warn" : "bad"})));

  const mon = S.readiness?.monitors || [], ready = mon.filter(m => m.ready).length;
  if (mon.length) health.push(line(gauge("mon", "Self-tests", "test", ready === mon.length ? "All finished" : "Still running", ready, `of ${mon.length}`, 0, mon.length, 0, {g: "Tests", c: ready === mon.length ? "ok" : "warn"})));

  if (cyl?.sd != null) health.push(line(number("idle", "Idle smoothness", "engine", cyl.sd < 15 ? "Smooth" : cyl.sd < 40 ? "Slightly uneven" : "Rough", "±" + num(cyl.sd), "rpm", {g: "Tests", c: cyl.sd < 15 ? "ok" : cyl.sd < 40 ? "warn" : "bad"})));

  checks.filter(c => !look.includes(c)).forEach(([id, l, t, s, i]) => health.push(row(id, l, t, s, "All good", i)));

  // ---- Trips
  const trips = [], past = (T?.tripsFor?.(v.id) || []).filter(s => s.distKm >= 0.1), score = tr && st && tr.distKm > 0.5 ? window.COACH.scoreOf(st.counts, tr.distKm) : null, now = {g: "This trip"};
  if (tr) {
    trips.push(line({id: "tlive", k: "view", t: "This trip, live", s: "Distance, time, average and cost", i: "trips", cells: [km, min, avg, cost], pics: [pKm, pMin, pAvg, pCost], ...now}));
    if (score != null) trips.push(line(gauge("tscore", "Driving score", "score", window.COACH.gradeOf(score)[0], score, "/100", 0, 100, 0, {...now, c: window.COACH.gradeOf(score)[1]})));
  }
  const today = new Date(), month = past.filter(s => { const x = new Date(s.start); return x.getMonth() === today.getMonth() && x.getFullYear() === today.getFullYear(); }), sum = k => month.reduce((a, s) => a + (s[k] || 0), 0);
  if (month.length) trips.push(row("month", "mute", `${num(sum("distKm"))} km in ${many(month.length, "trip")}`, sum("cost") ? `${cur}${Math.round(sum("cost"))} of fuel` : "", "This month", "calendar"));
  past.slice(0, 12).forEach(s => trips.push(row("trip" + s.id, "mute", `${num(s.distKm, 1)} km in ${many(Math.round(s.durS / 60), "minute")}`,
    [day(s.start), s.kmpl ? `${s.kmpl.toFixed(1)} km/L` : "", s.cost ? `${s.currency || cur}${Math.round(s.cost)}` : "", s.drive != null ? `driving ${s.drive}/100` : ""].filter(Boolean).join(", "), "Past trips", "trips")));
  if (!past.length) trips.push(row("notrips", "mute", tr ? "No earlier trips yet" : "No trips yet", "Trips are recorded by themselves while you drive.", "Past trips", "trips"));

  // ---- More: every live reading, the driving coach and the alerts
  const by = {}; Object.entries(live).forEach(([p, x]) => { if (x?.value != null && p !== "01" && p !== "41") (by[x.group || "Other"] ||= []).push([p, x]); });
  const readings = [...GROUP_ORDER, ...Object.keys(by).filter(g => !GROUP_ORDER.includes(g))].filter(g => by[g]).flatMap(g => by[g].map(([p, x]) => ({g, i: CAR_GROUP_ICON[g] || "info", t: x.name.replace(/ \(.*\)$/, ""),
    v: typeof x.value === "number" ? (Number.isInteger(x.value) ? String(x.value) : x.value.toFixed(x.unit === "V" || x.unit === "λ" ? 2 : 1)) : String(x.value), u: x.unit || ""})));
  (window.HIDDEN?.customs?.() || []).forEach((c, i) => { const x = window.HIDDEN.customVals?.[i]?.v; if (x != null) readings.push({g: "Your own readings", i: "list", t: c.name || c.req, v: String(x), u: c.unit || ""}); });
  const tables = [];
  for (const g of new Set(readings.map(x => x.g))) { const all = readings.filter(x => x.g === g), n = Math.ceil(all.length / 3);
    for (let i = 0; i < n; i++) tables.push({id: `lt${g}${i}`, k: "table", row: 1, t: n > 1 ? `${g}, ${i + 1} of ${n}` : g, s: short(all.slice(i * 3, i * 3 + 3).map(x => x.t).join(", ").slice(0, 60)), i: all[0].i, cells: all.slice(i * 3, i * 3 + 3)}); }
  const coach = [], EV = window.COACH?.EV || {}, scores = past.filter(s => s.drive != null).slice(0, 12), grade = window.COACH?.gradeOf;
  if (score != null) coach.push(line(gauge("cscore", "This trip", "score", grade(score)[0], score, "/100", 0, 100, 0, {g: "Score", c: grade(score)[1]})));
  if (scores.length) { const a = Math.round(scores.reduce((x, s) => x + s.drive, 0) / scores.length); coach.push(line(gauge("cavg", "Average", "score", `Last ${many(scores.length, "trip")}`, a, "/100", 0, 100, 0, {g: "Score", c: grade(a)[1]}))); }
  Object.entries(st?.counts || {}).sort((a, b) => EV[b[0]][1] * b[1] - EV[a[0]][1] * a[1]).forEach(([k]) => coach.push(row("ev" + k, "warn", EV[k][0], EV[k][2], "To improve", "coach")));
  if (tr && st && !Object.keys(st.counts).length) coach.push(row("evok", "ok", "Smooth driving", "Nothing to improve on this trip", "This trip"));
  if (!coach.length) coach.push(row("evno", "mute", "Your score appears after a drive", "It looks at clutch, gears, throttle and braking.", "", "coach"));
  const al = alertCfg(), alerts = ALERT_DEFS.map(a => { const c = al[a.id], hit = c.on && a.id !== "dtc" && S.connected && a.test(c.lim);
    return row("al" + a.id, hit ? "bad" : c.on ? "ok" : "mute", a.name, hit ? "Happening now" : (c.on ? `Watching${a.unit && c.lim ? `, limit ${c.lim} ${a.unit}` : ""}` : "Off. You can switch it on from the phone."), hit ? "Now" : "Alerts", hit ? "warn" : "bell"); })
    .sort((a, b) => (b.c === "bad") - (a.c === "bad")), hits = alerts.filter(a => a.c === "bad").length;
  const more = [folder("live", "All live data", "Every reading, live", "list", tables), folder("coach", "Driving coach", "Your score and tips", "coach", coach),
    folder("alerts", "Alerts", hits ? many(hits, "warning") : "Nothing to report", "bell", alerts, hits ? "bad" : ""), row("car", "mute", vehName(), S.connected ? `Connected${ENGINE?.demo ? " (demo)" : ""}` : "Not connected", "", "car")];
  return [["Drive", drive], ["Health", health], ["Trips", trips], ["More", more]].map(([id, items]) => ({id, t: id, k: "folder", items}));
}

/* RPM and speed straight from the adapter (see onquick in index.html) */
window.carQuick = () => { if (window.CAR_SHOWN && typeof window.AndroidBT?.carData === "function") window.AndroidBT.carData(JSON.stringify(carReadings())); };

let carPagesAt = 0;
window.RECORD_HOOKS.push(() => {
  if (typeof window.AndroidBT?.carData !== "function") return;
  window.AndroidBT.carData(JSON.stringify(carReadings()));
  const t = Date.now();
  if (typeof window.AndroidBT.carPages !== "function" || t - carPagesAt < (window.CAR_SHOWN ? 1000 : 10000)) return;
  carPagesAt = t;
  try { window.AndroidBT.carPages(JSON.stringify({theme: carTheme(), pages: carPages()})); } catch (e) { console.error("car pages", e); }
});
