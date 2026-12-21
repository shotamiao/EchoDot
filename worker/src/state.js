// One private Durable Object stores only the last update for each device.
import {defaults} from '../../server/lib/devices.js';
export const expiry = { windows: 150_000, android: 900_000 };
export function snapshot(records, now, showDevices, roster=defaults) {
  const active = {};
  for (const {id,platform} of roster) {
    const last = records.get(id);
    active[id] = Number.isFinite(last) && now - last < expiry[platform];
  }
  const result = {online: Object.values(active).some(Boolean)};
  if (showDevices) result.devices = active;
  return result;
}
