import { readFileSync } from 'node:fs';
import { TikTokLiveConnection, WebcastEvent } from 'tiktok-live-connector';

const username = process.argv[2];
if (!username) { console.log('Pakai: node index.js usernameTikTok'); process.exit(1); }
const rules = JSON.parse(readFileSync(new URL('./rules.json', import.meta.url)));
const live = new TikTokLiveConnection(username);

live.on(WebcastEvent.GIFT, async (data) => {
  const gift = data.giftDetails;
  if (!gift || (gift.giftType === 1 && !data.repeatEnd)) return; // tunggu combo selesai
  const count = data.repeatCount || 1;
  const coins = gift.diamondCount * count;
  const rule = rules.gifts[gift.giftName] ?? rules.coins.find((r) => coins >= r.min);
  if (!rule) return;
  const times = rules.gifts[gift.giftName] ? Math.min(count, 20) : 1;
  const query = new URLSearchParams({ do: rule.do, n: rule.n, by: data.user?.uniqueId ?? 'Penonton' });
  console.log(`${gift.giftName} x${count} -> ${rule.do}`);
  try {
    for (let i = 0; i < times; i++) {
      await fetch(`http://127.0.0.1:8765/action?${query}`, { method: 'POST', headers: { 'X-Gift': '1' } });
    }
  } catch { console.log('Minecraft belum siap (buka dunia dulu).'); }
});

live.connect()
  .then(() => console.log('Terhubung ke LIVE', username))
  .catch((e) => { console.log('Gagal terhubung:', e.message); process.exit(1); });
