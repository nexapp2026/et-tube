export async function onRequestGet({ request }) {
  var url = new URL(request.url);
  var type = url.searchParams.get('type') || 'movies';
  var q = url.searchParams.get('q') || '';
  var page = +(url.searchParams.get('page') || 1);

  var DM = 'https://api.dailymotion.com/videos';
  var fields = 'id,title,thumbnail_720_url,duration,views_total';

  if (q) {
    var search = q + ' ' + (type === 'shows' ? 'série française' : 'film complet en français');
    var r = await fetch(DM + '?search=' + encodeURIComponent(search) + '&language=fr&longer_than=' + (type === 'shows' ? '10' : '40') + '&fields=' + fields + '&limit=40&page=' + page + '&sort=relevance');
    var d = await r.json();
    return Response.json({ items: clean(d.list, type), has_more: d.has_more }, cors());
  }

  var queries = type === 'shows'
    ? [
        'série française épisode complet en français',
        'feuilleton français épisode complet',
        'série policière française épisode',
        'série dramatique française complet',
        'mini série française film complet'
      ]
    : [
        'film complet en français drame',
        'comédie française film complet',
        'film action complet en français',
        'thriller français film complet',
        'téléfilm français complet',
        'film romantique français complet'
      ];

  var all = [];
  var seen = {};

  await Promise.all(queries.map(async function (search) {
    try {
      var r = await fetch(DM + '?search=' + encodeURIComponent(search) + '&language=fr&longer_than=' + (type === 'shows' ? '10' : '40') + '&fields=' + fields + '&limit=20&sort=visited');
      var d = await r.json();
      if (d.list) {
        d.list.forEach(function (v) {
          if (!seen[v.id]) { seen[v.id] = true; all.push(v); }
        });
      }
    } catch (e) {}
  }));

  return Response.json({ items: clean(all, type), has_more: false }, cors());
}

var JUNK = /d[ée]brief|after\s*foot|ligue\s*[12]|comptine|covid|castex|conf[ée]rence|interview|journal\s*t[ée]l[ée]|r[ée]sum[ée]\s*(de|du)|replay|highlights|buts?\s+|macron|voeux|municipales|pollution|golf\s|tennis\s|rugby\s|formule\s*1|HomePod|iPhone|Apple|Samsung|unboxing|tuto(riel)?|test\s+du|reaction\s|react\s|prank|challenge\s|podcast|PODCAST/i;

function clean(list, type) {
  if (!list) return [];
  var minDur = type === 'shows' ? 1200 : 2400;
  var maxDur = type === 'shows' ? 5400 : 99999;
  return list
    .filter(function (v) {
      if (v.duration < minDur || v.duration > maxDur || !v.thumbnail_720_url) return false;
      if (JUNK.test(v.title)) return false;
      return true;
    })
    .map(function (v) {
      var t = v.title
        .replace(/\s*[\|｜]\s*Film Complet.*/i, '')
        .replace(/\s*film complet.*$/i, '')
        .replace(/\s*en fran[cç]ais.*$/i, '')
        .replace(/\s*\(doublage\)\s*/i, '')
        .replace(/\s*\(Doublé\)\s*/i, '')
        .replace(/\s*VOSTFR\s*/i, '')
        .replace(/\s*VF\s*$/i, '')
        .replace(/\s*\d{4}\s*$/, '')
        .replace(/\s*[_\-]+\s*$/, '')
        .replace(/^\s*[_\-]+\s*/, '')
        .trim();
      return {
        id: v.id,
        t: t || v.title,
        i: v.thumbnail_720_url,
        d: v.duration,
        v: v.views_total || 0
      };
    })
    .sort(function (a, b) { return b.v - a.v; });
}

function cors() {
  return {
    headers: {
      'Cache-Control': 'public, max-age=10800',
      'Access-Control-Allow-Origin': '*'
    }
  };
}
