export async function onRequestGet({ request }) {
  var url = new URL(request.url);
  var type = url.searchParams.get('type') || 'movies';
  var target = type === 'shows'
    ? 'https://pluto.tv/fr/shows/'
    : 'https://pluto.tv/fr/movies/';

  var resp;
  try {
    resp = await fetch(target, {
      headers: {
        'User-Agent': 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131 Safari/537.36',
        'Accept': 'text/html',
        'Accept-Language': 'fr-FR,fr;q=0.9'
      }
    });
  } catch (e) {
    return Response.json({ error: 'fetch' }, { status: 502 });
  }

  if (!resp.ok) return Response.json({ error: 'upstream' }, { status: 502 });

  var html = await resp.text();
  var match = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/);
  if (!match) return Response.json({ error: 'parse' }, { status: 502 });

  try {
    var nd = JSON.parse(match[1]);
    var queries = nd.props?.pageProps?.dehydratedState?.queries || [];
    var carousels = queries
      .filter(function (q) { return q.queryKey[0] === 'carousel-data-fr'; })
      .map(function (c) {
        var r = c.state?.data?.carouselData?.result || {};
        var items = (r.data || []).map(function (m) {
          return { t: m.title, g: m.genre, th: m.thumb, hr: m.href };
        });
        var title = decodeURIComponent((r.title || '').replace(/\+/g, ' '));
        return { title: title, items: items };
      })
      .filter(function (c) { return c.items.length > 0; });

    return Response.json({ carousels: carousels }, {
      headers: { 'Cache-Control': 'public, max-age=7200' }
    });
  } catch (e) {
    return Response.json({ error: 'json' }, { status: 502 });
  }
}
