/* Recording with the phone locked.
 *
 * Android app (version 3+): RecorderService keeps the app, the CPU and Bluetooth alive behind a notification, and the
 * app supplies the clock (window.__bgTick) because page timers aren't dependable with the screen off.
 * Website in Chrome: a page can't keep running on a locked phone, so the most it can do is stop the screen from
 * turning itself off while recording. Gaps are filled from the car's own data afterwards (see trips.js). */
"use strict";
window.RECORD_HOOKS = window.RECORD_HOOKS || [];
window.RENDER_HOOKS = window.RENDER_HOOKS || [];
const bgBridge = () => (typeof window.AndroidBT?.startBackground === "function" ? window.AndroidBT : null);
const BG_IDLE_S = 30 * 60;      // engine off / no car for this long: let the phone sleep again
const bgOn = () => localStorage.getItem("obdtrip:background") !== "0";

window.APP_BG = false;          // true while the app is off screen: record, don't draw
window.__appVisible = v => { window.APP_BG = !v; if (v) { bgStopped = false; bgTextAt = 0; } };
window.__bgStop = () => { bgStopped = true; bgActive = false; window.TRIPS?.finish("stopped by you"); };

// the gauges were opened on the car display: start reading at once, even if the user stopped it earlier
window.__carWake = () => { bgStopped = false; bgLastUse = Date.now(); bgStep(); };

let bgActive = false, bgStopped = false, bgLastUse = 0, bgTextAt = 0, wakeLock = null, wakeBusy = false;

function bgText() {
  const tr = window.TRIPS?.current;
  if (!S?.connected) return tr ? `Trip on hold at ${tr.distKm.toFixed(1)} km. Reconnecting to the adapter…` : "Looking for the adapter…";
  if (!tr) return "Connected. A trip starts when the engine runs.";
  return `Recording trip: ${tr.distKm.toFixed(1)} km · ${Math.round(tr.durS / 60)} min · ${Math.round(L("0D") || 0)} km/h`;
}
function bgStep() {
  const now = Date.now(), b = bgBridge(), direct = ENGINE?.kind === "direct" && !ENGINE.demo;
  const busy = !!window.TRIPS?.current || (S?.connected && (L("0C") || 0) > 300);
  if (busy || (S?.connected && !window.APP_BG) || window.CAR_SHOWN) bgLastUse = now;
  // idle in the background: retry the adapter less often, it's probably a parked car
  if (ENGINE) ENGINE.retryMs = window.APP_BG && now - bgLastUse > 120000 ? 20000 : 5000;
  if (b && direct) {
    const want = bgOn() && !bgStopped && bgLastUse > 0 && now - bgLastUse < BG_IDLE_S * 1000;
    if (want && !bgActive && (!window.APP_BG || window.CAR_SHOWN)) { bgActive = true; b.startBackground(); }
    if (!want && bgActive) { bgActive = false; b.stopBackground(); }
    if (bgActive && now - bgTextAt > 5000) { bgTextAt = now; b.updateBackground(bgText()); }
  }
  if (!b && direct && navigator.wakeLock && !document.hidden && !wakeBusy) {
    if (S?.connected && !wakeLock) {
      wakeBusy = true;
      navigator.wakeLock.request("screen").then(w => { wakeLock = w; w.addEventListener("release", () => { wakeLock = null; }); }, () => {}).finally(() => { wakeBusy = false; });
    } else if (!S?.connected && wakeLock) wakeLock.release();
  }
}

let bgKey = "";
function renderBg() {
  const el = document.querySelector("#bgBox"); if (!el) return;
  const b = bgBridge();
  let st = {}; if (b) try { st = JSON.parse(b.backgroundState()); } catch (e) {}
  const key = JSON.stringify([!!b, st, bgOn(), S?.native, S?.direct, ENGINE?.demo, bgStopped]);
  if (key === bgKey) return; bgKey = key;
  if (b) {
    const state = !bgOn() ? ["mute", "Off"] : st.running ? ["ok", "● Active"] : ["mute", "Starts when the car connects"];
    el.innerHTML = `<div class="row"><label style="display:flex;gap:8px;align-items:center;flex:1"><input type="checkbox" id="bgToggle" ${bgOn() ? "checked" : ""}> Keep recording when the phone is locked</label><span class="tag ${state[0]}">${state[1]}</span></div>
      <p class="muted" style="font-size:12.5px;margin:8px 0">Open the app once and let it connect, then lock the phone or use another app. A notification shows while it's recording. It turns itself off after the engine has been off for 30 minutes. Swiping the app away from the recent-apps list ends the recording.</p>
      ${st.unrestricted ? `<div class="muted" style="font-size:12.5px">✅ Android won't restrict this app in the background.</div>`
        : `<div class="warnbox"><h4 style="margin:0">Recommended: allow background use</h4><p style="margin:4px 0 8px">Some phones close apps to save battery, even while they're recording. This opens Android's own yes/no question.</p><button class="btn primary" type="button" id="bgAllow">Allow background use</button></div>`}`;
  } else if (S?.native) {
    el.innerHTML = `<div class="warnbox"><h4 style="margin:0">Update the app to record with the phone locked</h4><p style="margin:4px 0 8px">This version stops when the screen turns off. First save a backup (Export &amp; sync → Everything, JSON), then install the new version.</p><a class="btn" href="${APK_URL}" style="text-decoration:none">Get the new version</a></div>`;
  } else if (ENGINE?.kind === "server") {
    el.innerHTML = `<p class="muted" style="margin:0">The laptop reads the car. Keep this page open and the laptop awake while driving.</p>`;
  } else {
    el.innerHTML = `<p style="margin:0 0 8px"><b>Trips on this website need the screen on.</b> <span class="muted">Chrome pauses web pages when the phone is locked. The page keeps the screen from turning off by itself while connected, and fills short gaps from the car's own data. To record with the phone locked, use the Android app.</span></p><a class="btn" href="${APK_URL}" style="text-decoration:none">📲 Get the Android app</a>`;
  }
}
document.addEventListener("change", e => {
  if (e.target.id !== "bgToggle") return;
  localStorage.setItem("obdtrip:background", e.target.checked ? "1" : "0"); bgStopped = false; bgStep(); bgKey = "";
});
document.addEventListener("click", e => { if (e.target.closest("#bgAllow")) bgBridge()?.askUnrestricted(); });
window.RECORD_HOOKS.push(bgStep);
window.RENDER_HOOKS.push(() => { if (document.querySelector("#trips")?.classList.contains("on")) renderBg(); });
