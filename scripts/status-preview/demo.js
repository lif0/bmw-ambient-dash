// Web review only. No simulated signals are compiled into BMW Screen.
const widgetKey = "bmw-status-preview-";
window.BMWScreen = {
  readWidget(key, legacy) {
    try {
      const value = localStorage.getItem(widgetKey + key);
      if (value !== null) return Number(value);
    } catch {}
    return key === "screen" ? 1 : legacy;
  },
  selectWidget(key, i) {
    if (key === "screen") parent.tab(i);
    try { localStorage.setItem(widgetKey + key, i); } catch {}
  },
  close() {}, hijriDate() { return null; },
  vehicleData() { return JSON.stringify(window.example || {}); },
};
window.currentTab = () => screenIndex;
window.demo = (mode, speed, mask, gear) => {
  const drive = mode === "drive", missing = mode === "missing";
  window.example = {
    gauges: {speed:drive ? speed : 0, rpm: drive ? 1150 + 14 * speed : 649,
             range:"339km", fuel:missing ? null : "46", temperature:"7.5℃"},
    gear, age:0, switches:{brake:gear === "P",belt:gear === "D" || gear === "R",lights:true},
    doorOpen: !!mask, doorMask:mask, oilC:missing ? null : 90, coolantC:92,
    batteryMv: missing ? null : 14500, distanceKm:173293,
  };
  refreshVehicle();
};
