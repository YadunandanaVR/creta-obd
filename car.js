/* Car screen (Android Auto). The phone keeps reading the car; this sends the few readings a driver needs to the
 * app's native car screen (CarMediaService), which draws them. One way only: nothing on the car screen can send
 * a command to the car. */
"use strict";
window.RECORD_HOOKS = window.RECORD_HOOKS || [];
window.CAR_SHOWN = !!window.AndroidBT?.carShown?.();   // true while the gauges are open on the car display
window.__carShown = v => { window.CAR_SHOWN = v; if (v) window.__carWake?.(); };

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
window.RECORD_HOOKS.push(() => {
  if (typeof window.AndroidBT?.carData === "function") window.AndroidBT.carData(JSON.stringify(carReadings()));
});
