import {devices, snapshot} from './state.js';
const baseHeaders = { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' };

function message(status, extra = {}) {
  return new Response(null, {status, headers: {...baseHeaders, ...extra}});
}

export class Presence {
  constructor(state, env) {
    this.store = state.storage;
    this.showDevices = env.SHOW_DEVICES === true || env.SHOW_DEVICES === 'true';
  }
  async fetch(request) {
    if (request.method === 'GET') {
      const records = await this.store.get(devices);
      return Response.json(snapshot(records, Date.now(), this.showDevices), {
        headers: {...baseHeaders, 'Access-Control-Allow-Origin': '*'}
      });
    }
    // The external path and body are never forwarded to storage.
    const [_, device, action] = new URL(request.url).pathname.split('/');
    if (!devices.includes(device)) return message(400);
    if (action === 'heartbeat') await this.store.put(device, Date.now());
    else if (action === 'offline') await this.store.delete(device);
    else return message(400);
    return message(204);
  }
}

export default {
  async fetch(request, env) {
    const path = new URL(request.url).pathname;
    const object = () => env.PRESENCE.get(env.PRESENCE.idFromName('owner'));
    if (path === '/v1/status') {
      if (request.method !== 'GET') return message(405, {Allow: 'GET'});
      return object().fetch('https://internal/status');
    }
    if (path !== '/v1/heartbeat' && path !== '/v1/offline') return message(404);
    if (request.method !== 'POST') return message(405, {Allow: 'POST'});
    const { WINDOWS_TOKEN: win, ANDROID_TOKEN: phone } = env;
    if (![win, phone].every(k => typeof k === 'string' && /^[A-Za-z0-9_-]{24}$/.test(k)) ||
        win === phone) return message(503);
    const auth = request.headers.get('Authorization');
    const device = auth === 'Bearer ' + win ? 'windows' :
      auth === 'Bearer ' + phone ? 'android' : null;
    if (!device) return message(401);
    return object().fetch('https://internal/' + device + path.slice(3), {method:'POST'});
  }
};
