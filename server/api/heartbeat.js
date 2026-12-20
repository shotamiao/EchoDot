import { update } from '../lib/presence.js';

export default { fetch: (request) => update(request, 'heartbeat') };
