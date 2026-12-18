import { handleStatsSummary } from '../../lib/stats.js';

export default async function handler(req, res) {
  await handleStatsSummary(req, res);
}
