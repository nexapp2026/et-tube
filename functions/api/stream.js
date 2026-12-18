export async function onRequest(context) {
  var u = new URL(context.request.url);
  var src = u.searchParams.get('src');
  if (!src) return new Response('missing src', { status: 400 });

  try { src = new URL(src); } catch (e) { return new Response('bad src', { status: 400 }); }
  if (!src.hostname.endsWith('.cdn-redge.media')) return new Response('blocked', { status: 403 });

  var r = await fetch(src.href, {
    headers: { 'User-Agent': 'Mozilla/5.0' },
    redirect: 'follow',
    cf: { cacheTtl: 1, cacheEverything: false }
  });

  var ct = r.headers.get('content-type') || '';

  if (ct.includes('mpegurl') || src.pathname.endsWith('.m3u8')) {
    var text = await r.text();
    var lines = text.split('\n');
    var out = [];
    for (var i = 0; i < lines.length; i++) {
      var line = lines[i].trim();
      if (!line || line.startsWith('#')) {
        out.push(line);
      } else {
        var abs = line.startsWith('http') ? line : r.url.replace(/\/[^/]*(\?.*)?$/, '/') + line;
        out.push('/api/stream?src=' + encodeURIComponent(abs));
      }
    }
    return new Response(out.join('\n'), {
      status: 200,
      headers: {
        'Content-Type': 'application/x-mpegURL',
        'Access-Control-Allow-Origin': '*',
        'Cache-Control': 'no-cache'
      }
    });
  }

  return new Response(r.body, {
    status: r.status,
    headers: {
      'Content-Type': ct || 'application/octet-stream',
      'Access-Control-Allow-Origin': '*',
      'Cache-Control': 'no-cache'
    }
  });
}
