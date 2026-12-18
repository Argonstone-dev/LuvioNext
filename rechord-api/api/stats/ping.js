import { handleStatsPing } from '../../lib/stats.js';

export default async function handler(req, res) {
  await handleStatsPing(req, res);
}
