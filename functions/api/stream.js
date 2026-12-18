export async function onRequest(context) {
  var url = context.request.url;
  var u = new URL(url);
  var src = u.searchParams.get('src');
  if (!src) return new Response('missing src', { status: 400 });

  try { src = new URL(src); } catch (e) { return new Response('bad src', { status: 400 }); }
  if (!src.hostname.endsWith('.cdn-redge.media')) return new Response('blocked', { status: 403 });

  var r = await fetch(src.href, {
    headers: { 'User-Agent': 'Mozilla/5.0' },
    cf: { cacheTtl: 1, cacheEverything: false }
  });

  var ct = r.headers.get('content-type') || '';
  var body = r.body;

  if (ct.includes('mpegurl') || src.pathname.endsWith('.m3u8')) {
    var text = await r.text();
    var base = src.href.replace(/\/[^/]*$/, '/');
    text = text.replace(/(https?:\/\/[^\s]+)/g, function (m) {
      return '/api/stream?src=' + encodeURIComponent(m);
    });
    text = text.replace(/^([^#\n][^\n]*)/gm, function (line) {
      if (line.startsWith('http')) return line;
      return '/api/stream?src=' + encodeURIComponent(base + line);
    });
    body = text;
  }

  return new Response(body, {
    status: r.status,
    headers: {
      'Content-Type': ct || 'application/octet-stream',
      'Access-Control-Allow-Origin': '*',
      'Cache-Control': 'no-cache'
    }
  });
}
