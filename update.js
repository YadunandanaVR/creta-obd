/* App updates (Android app only). Updater.java does the work; this shows its state and passes on the user's taps.
 * The website needs none of this: it's always the newest version. */
"use strict";
const UPD = () => { try { return JSON.parse(window.AndroidBT.updateState()); } catch (e) { return null; } };
const canUpdate = () => typeof window.AndroidBT?.updateState === "function";
let updOpen = false, updTold = 0;

function updHtml(u) {
  const size = u.mb ? ` (${u.mb} MB)` : "", next = `<b>Version ${u.latest}</b>${size}`;
  const notes = u.notes ? `<p class="muted" style="margin:6px 0 0">${esc(u.notes)}</p>` : "";
  const btn = (act, label) => `<button class="btn primary" type="button" data-upd="${act}" style="margin-top:12px">${label}</button>`;
  const body = {
    idle: `<p>Tap to look for a newer version.</p>${btn("check", "Check for updates")}`,
    checking: `<p>Checking for updates…</p>`,
    current: `<p>You have the newest version.</p>${btn("check", "Check again")}`,
    available: `<p>${next} is available.</p>${notes}${btn("download", "Download")}`,
    downloading: `<p>Downloading ${next}: ${u.percent}%</p><div class="bar" style="height:6px"><i style="width:${u.percent}%"></i></div>`,
    ready: `<p>${next} is downloaded and checked.</p>${notes}${u.allowed
      ? `<p class="muted" style="margin:6px 0 0">The app closes for a moment to update. Your trips and settings stay.</p>${btn("install", "Install update")}`
      : `<p style="margin:6px 0 0">Android needs your permission once: turn on <b>Allow from this source</b> for OBD Dashboard, then come back here.</p>${btn("allow", "Open the Android setting")}`}`,
    installing: `<p>Installing ${next}…</p>`,
    error: `<p style="color:var(--bad)">${esc(u.error)}</p>${btn(u.latest > u.build ? "download" : "check", "Try again")}`,
  }[u.state] || "";
  return `<p class="muted" style="margin-top:0">Installed: version ${u.build}</p>${body}
    <label style="display:flex;gap:10px;align-items:center;margin-top:18px"><input type="checkbox" id="updAuto" ${u.auto ? "checked" : ""}> Update automatically</label>
    <p class="muted" style="font-size:13.5px;margin:6px 0 0">Downloads new versions on Wi-Fi. ${u.silent ? "Installs them after you leave the app, never while it's connected to the car." : "Android asks you to confirm the first one. After that, on Android 12 and newer, they install by themselves after you leave the app, never while it's connected to the car."}</p>`;
}
function showUpdate() { const u = UPD(); if (!u) return; updOpen = true; warnBox("App update", updHtml(u)); }

// called by the app whenever something changed
window.__upd = () => {
  const u = UPD(); if (!u) return;
  const waiting = u.latest > u.build && /available|ready/.test(u.state);
  document.querySelector("#updBtn")?.classList.toggle("dotted", waiting);
  document.querySelector("#moreBtn")?.classList.toggle("dotted", waiting);
  if (updOpen && document.querySelector("#warnDlg").open) document.querySelector("#wdB").innerHTML = updHtml(u);
  else if (waiting && !S?.connected && updTold !== u.latest && !(u.auto && u.state === "available")) {      // never distract someone who's driving
    updTold = u.latest; toast(`Version ${u.latest} is ${u.state === "ready" ? "ready to install" : "available"}. <a href="#" id="updLink" style="color:var(--accent)">Update</a>`, true, 10000);
  }
};
document.addEventListener("click", e => {
  if (e.target.closest("#updBtn") || e.target.closest("#updLink")) { e.preventDefault(); showUpdate(); return; }
  const act = e.target.closest("[data-upd]")?.dataset.upd;
  if (!act) return;
  if (act === "install" && (S?.connected || window.TRIPS?.current)) {
    if (!confirm("The app is connected to the car. Updating now interrupts the readings and the current trip. Update anyway?")) return;
  }
  window.AndroidBT.updateAction(act);
});
document.addEventListener("change", e => { if (e.target.id === "updAuto") window.AndroidBT.setAutoUpdate(e.target.checked); });
document.querySelector("#warnDlg").addEventListener("close", () => { updOpen = false; });

if (canUpdate()) {
  document.querySelector("#updBtn").hidden = false;
  const u = UPD(), was = +localStorage.getItem("obdBuild");
  if (u) {
    if (was && u.build > was) toast(`Updated to version ${u.build}.`, true);
    localStorage.setItem("obdBuild", u.build);
  }
  window.__upd();
}
