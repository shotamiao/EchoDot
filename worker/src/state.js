// One private Durable Object stores only the last update for each device.
export const expiry = { windows: 150_000, android: 900_000 };
export const devices = Object.keys(expiry);
export function snapshot(records, now, showDevices) {
  const active = {};
  for (const name of devices) {
    const last = records.get(name);
    active[name] = Number.isFinite(last) && now - last < expiry[name];
  }
  const result = {online: active.android || active.windows};
  if (showDevices) result.devices = active;
  return result;
}
