export async function onRequestGet({ request }) {
  var url = new URL(request.url);
  var type = url.searchParams.get('type') || 'movies';

  var target = type === 'shows'
    ? 'https://www.france.tv/series-et-fictions/'
    : 'https://www.france.tv/films/';

  var resp;
  try {
    resp = await fetch(target, {
      headers: {
        'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
        'Accept': 'text/html,application/xhtml+xml',
        'Accept-Language': 'fr-FR,fr;q=0.9'
      }
    });
  } catch (e) {
    return Response.json({ error: 'fetch' }, { status: 502 });
  }
  if (!resp.ok) return Response.json({ error: 'upstream' }, { status: 502 });

  var html = await resp.text();

  var linkRe = type === 'shows'
    ? /<a[^>]*href="(\/series-et-fictions\/[^"]+\.html)"[^>]*>([\s\S]*?)<\/a>/g
    : /<a[^>]*href="(\/films\/[^"]+\.html)"[^>]*>([\s\S]*?)<\/a>/g;

  var items = [];
  var seen = {};
  var m;

  while ((m = linkRe.exec(html)) !== null) {
    var href = m[1];
    var block = m[2];
    if (href.indexOf('toutes-les-videos') !== -1 || seen[href]) continue;
    seen[href] = true;

    var imgM = block.match(/src="(https:\/\/medias\.france\.tv\/[^"]+)"/);
    if (!imgM) continue;

    var slugM = href.match(/\d+-(.+)\.html$/);
    if (!slugM) continue;
    var title = decodeURIComponent(slugM[1]).replace(/-/g, ' ');
    title = title.charAt(0).toUpperCase() + title.slice(1);

    var genreM = href.match(/films-([\w-]+)\//);
    var genre = genreM ? genreM[1] : '';

    items.push({ t: title, i: imgM[1], u: href, g: genre });
  }

  return Response.json({ items: items, ts: Date.now() }, {
    headers: {
      'Cache-Control': 'public, max-age=21600',
      'Access-Control-Allow-Origin': '*'
    }
  });
}
