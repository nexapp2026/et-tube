// VOD search and stream resolver: searches Coflix for French films and series (VF only)
// and returns search results or an embed URL for playback.

const BASE = 'https://coflix.gold';
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

function cors(body, status) {
  return new Response(JSON.stringify(body), {
    status: status || 200,
    headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'public, max-age=300' },
  });
}

export async function onRequestGet({ request }) {
  const url = new URL(request.url);
  const q = url.searchParams.get('q');
  const ep = url.searchParams.get('ep');
  const mid = url.searchParams.get('mid');
  const slug = url.searchParams.get('slug');
  const browse = url.searchParams.get('browse');
  const genre = url.searchParams.get('genre') || '';
  const page = url.searchParams.get('page') || '1';
  try {
    var seasons = url.searchParams.get('seasons');
    if (browse !== null) return cors(await browseMovies(genre, page));
    if (q) return cors(await search(q));
    if (ep) return cors(await getEmbed(ep));
    if (mid) return cors(await listEpisodes(mid));
    if (slug) return cors(await getMovieId(slug));
    if (seasons) return cors(await findSeasons(seasons));
    return cors({ error: 'browse, q, ep, mid, slug or seasons required' }, 400);
  } catch (e) {
    return cors({ error: e.message }, 500);
  }
}

async function cfetch(url, opts) {
  return fetch(url, { ...opts, headers: { 'User-Agent': UA, Referer: BASE + '/', ...opts?.headers } });
}

async function search(query) {
  var res = await cfetch(BASE + '/filter?keyword=' + encodeURIComponent(query) + '&vrf=');
  var html = await res.text();
  var results = [];
  var re = /<div class="item">[\s\S]*?<div class="version">(VF|VOSTFR)<\/div>[\s\S]*?<a[^>]*href="([^"]*)"[\s\S]*?<img[^>]*src="([^"]*)"[^>]*alt="([^"]*)"[\s\S]*?<\/div>\s*<\/div>\s*<\/div>/g;
  var m;
  while ((m = re.exec(html)) !== null) {
    if (m[1] !== 'VF') continue;
    var epMatch = m[2].match(/\/ep-(\d+)/);
    results.push({ title: m[4], poster: m[3], epId: epMatch ? epMatch[1] : '', url: m[2] });
  }
  if (!results.length) {
    var sres = await cfetch(BASE + '/ajax/search/suggest?keyword=' + encodeURIComponent(query));
    var sj = await sres.json();
    if (sj.status && sj.html) {
      var sre = /<a\s+class="item"\s+href="([^"]*)"[\s\S]*?<img\s+src="([^"]*)"[\s\S]*?class="name"[^>]*>([^<]*)<[\s\S]*?<span[^>]*>(\w*)<\/span>[\s\S]*?<span[^>]*>(\d*)<\/span>/g;
      while ((m = sre.exec(sj.html)) !== null) {
        if (!m[1].includes('-vf')) continue;
        var ep2 = m[1].match(/\/ep-(\d+)/);
        results.push({ title: m[3].trim(), poster: m[2], epId: ep2 ? ep2[1] : '', type: m[4], year: m[5] });
      }
    }
  }
  return results;
}

async function getEmbed(episodeId) {
  var res = await cfetch(BASE + '/ajax/episode/player?episode_id=' + episodeId, {
    method: 'POST',
    headers: { 'X-Requested-With': 'XMLHttpRequest', Origin: BASE },
  });
  var json = await res.json();
  if (!json.status || !json.message || !json.message.length) throw new Error('not available');
  var embedUrl = json.message[0].server_link;
  var hls = await extractHls(embedUrl);
  if (hls) return { hls: hls, embed: embedUrl };
  return { embed: embedUrl };
}

async function extractHls(embedUrl) {
  try {
    var res = await fetch(embedUrl, { headers: { 'User-Agent': UA, Referer: BASE + '/' } });
    var html = await res.text();
    var m = html.match(/SRC\s*=\s*"([^"]*\.m3u8[^"]*)"/);
    if (m) return m[1].replace(/\\\//g, '/');
    m = html.match(/file\s*:\s*"([^"]*\.m3u8[^"]*)"/);
    if (m) return m[1].replace(/\\\//g, '/');
    m = html.match(/source\s*:\s*"([^"]*\.m3u8[^"]*)"/);
    if (m) return m[1].replace(/\\\//g, '/');
  } catch (e) {}
  return null;
}

async function listEpisodes(movieId) {
  var res = await cfetch(BASE + '/ajax/episode/list-episode?movieId=' + movieId);
  var json = await res.json();
  if (!json.status || !json.html) return [];
  var eps = [];
  var re = /data-id="(\d+)"[\s\S]*?<div class="title">([^<]*)<\/div>/g;
  var m;
  while ((m = re.exec(json.html)) !== null) {
    eps.push({ id: m[1], name: m[2].trim() });
  }
  return eps;
}

async function browseMovies(genre, page) {
  var section = 'movies';
  if (genre === 'series') { section = 'series'; genre = ''; }
  else if (genre && genre.startsWith('series-')) { section = 'series'; genre = genre.slice(7); }
  var path = genre ? '/' + section + '/' + genre : '/' + section;
  var res = await cfetch(BASE + path + '?page=' + page);
  var html = await res.text();
  var results = [];
  var re = /<div class="item">[\s\S]*?<div class="version">(VF|VOSTFR)<\/div>[\s\S]*?<a[^>]*href="([^"]*)"[\s\S]*?<img[^>]*src="([^"]*)"[^>]*alt="([^"]*)"[\s\S]*?<\/div>\s*<\/div>\s*<\/div>/g;
  var m;
  while ((m = re.exec(html)) !== null) {
    if (m[1] !== 'VF') continue;
    var epMatch = m[2].match(/\/ep-(\d+)/);
    results.push({ title: m[4], poster: m[3], epId: epMatch ? epMatch[1] : '', url: m[2] });
  }
  var lastMatch = html.match(/page=(\d+)[^"]*"[^>]*>\s*<i[^>]*fa-angle-double-right/);
  var lastPage = lastMatch ? parseInt(lastMatch[1]) : parseInt(page);
  return { items: results, page: parseInt(page), lastPage: lastPage };
}

async function findSeasons(seriesName) {
  var res = await cfetch(BASE + '/filter?keyword=' + encodeURIComponent(seriesName) + '&vrf=');
  var html = await res.text();
  var seasons = [];
  var seen = {};
  var re = /<div class="item">[\s\S]*?<div class="version">(VF|VOSTFR)<\/div>[\s\S]*?<a[^>]*href="([^"]*)"[\s\S]*?<img[^>]*src="([^"]*)"[^>]*alt="([^"]*)"[\s\S]*?<\/div>\s*<\/div>\s*<\/div>/g;
  var m;
  while ((m = re.exec(html)) !== null) {
    if (m[1] !== 'VF') continue;
    var title = m[4];
    var sMatch = title.match(/[Ss]aison\s*(\d+)/);
    if (!sMatch) continue;
    var num = parseInt(sMatch[1]);
    if (seen[num]) continue;
    seen[num] = true;
    var epMatch = m[2].match(/\/ep-(\d+)/);
    var slug = m[2].replace('https://coflix.gold/', '').replace(/\/ep-\d+.*$/, '');
    seasons.push({ num: num, title: 'עונה ' + num, slug: slug, epId: epMatch ? epMatch[1] : '', poster: m[3] });
  }
  seasons.sort(function (a, b) { return a.num - b.num; });
  return seasons;
}

async function getMovieId(slug) {
  var res = await cfetch(BASE + '/' + slug);
  var html = await res.text();
  var mid = (html.match(/data-id="(\d+)"/) || [])[1];
  if (!mid) throw new Error('not found');
  var titleMatch = html.match(/<h1[^>]*class="[^"]*heading-name[^"]*"[^>]*>\s*<a[^>]*>([^<]*)</);
  if (!titleMatch) titleMatch = html.match(/<h1[^>]*>([^<]*)</);
  return { movieId: mid, title: titleMatch ? titleMatch[1].trim() : '' };
}
