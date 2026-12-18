import { handleStatsBadge } from '../../lib/stats.js';

export default async function handler(req, res) {
  await handleStatsBadge(req, res);
}
