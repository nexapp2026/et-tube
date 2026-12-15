// The app's journal: a few lines about what the phone did while the app was on the car screen
// (screen off, app stopped, video paused). No addresses, no titles, no account data.
// POST stores one batch; GET (with the key) reads the latest batches back.

export async function onRequestPost({ request, env }) {
  if (request.headers.get('x-ettube') !== '1') return new Response('no', { status: 403 });
  const body = await request.text();
  if (body.length > 30000) return new Response('too big', { status: 413 });
  // Paused for the rest of 15.12.2026 (the free daily storage limit was nearly reached): nothing is written.
  if (Date.now() < Date.UTC(2026, 11, 16)) return new Response('ok');
  // Only a real Samsung phone is kept. Test machines in the cloud and strangers' scanners are not
  // written at all: they used up the free daily storage limit (15.12.2026).
  if (body.indexOf('"model":"SM-') < 0) return new Response('ok');
  const key = 'j:' + new Date().toISOString() + ':' + Math.random().toString(36).slice(2, 8);
  await env.JOURNAL.put(key, body, { expirationTtl: 60 * 60 * 24 * 14 });
  return new Response('ok');
}

export async function onRequestGet({ request, env }) {
  const url = new URL(request.url);
  if (!env.JOURNAL_KEY || url.searchParams.get('key') !== env.JOURNAL_KEY) {
    return new Response('no', { status: 403 });
  }
  // d=2026-12-13 narrows to one day; without it, the most recent keys of the listing.
  const prefix = 'j:' + (url.searchParams.get('d') || '');
  const names = [];
  let cursor;
  do {
    const page = await env.JOURNAL.list({ prefix, cursor, limit: 1000 });
    for (const k of page.keys) names.push(k.name);
    cursor = page.list_complete ? undefined : page.cursor;
  } while (cursor);
  names.sort();
  const last = names.slice(-Number(url.searchParams.get('n') || 40));
  const out = [];
  for (const k of last) out.push({ k, v: await env.JOURNAL.get(k) });
  return Response.json(out);
}
