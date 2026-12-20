import { status } from '../lib/presence.js';

export default { fetch: (request) => status(request) };
