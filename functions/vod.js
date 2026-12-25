// VOD: multi-source French films and series (VF)
// Sources: Coflix (HLS) + PurStream (MP4)

var COFLIX = 'https://coflix.gold';
var PURSTREAM = 'https://api.purstream.now/api/v1';
var UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

function cors(body, status) {
  return new Response(JSON.stringify(body), {
    status: status || 200,
    headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'public, max-age=300' },
  });
}

export async function onRequestGet({ request }) {
  var url = new URL(request.url);
  var q = url.searchParams.get('q');
  var ep = url.searchParams.get('ep');
  var ps = url.searchParams.get('ps');
  var mid = url.searchParams.get('mid');
  var slug = url.searchParams.get('slug');
  var browse = url.searchParams.get('browse');
  var genre = url.searchParams.get('genre') || '';
  var page = url.searchParams.get('page') || '1';
  var seasons = url.searchParams.get('seasons');
  var mp4url = url.searchParams.get('mp4');
  try {
    if (mp4url) return streamMp4(mp4url, request);
    if (browse !== null) return cors(await browseMovies(genre, page));
    if (q) return cors(await search(q));
    if (ep) return cors(await getEmbed(ep));
    if (ps) return cors(await getStreamPS(ps));
    if (mid) return cors(await listEpisodes(mid));
    if (slug) return cors(await getMovieId(slug));
    if (seasons) return cors(await findSeasons(seasons));
    return cors({ error: 'missing param' }, 400);
  } catch (e) {
    return cors({ error: e.message }, 500);
  }
}

function cfetch(url, opts) {
  return fetch(url, { ...opts, headers: { 'User-Agent': UA, Referer: COFLIX + '/', ...opts?.headers } });
}

function posterHash(url) {
  if (!url) return '';
  var m = url.match(/\/([^\/]+)\.jpg/);
  return m ? m[1] : '';
}

function yearFromDate(d) {
  if (!d) return '';
  var m = d.match(/(\d{4})/);
  return m ? m[1] : '';
}

// --- Browse (Coflix + PurStream merged) ---

async function browseMovies(genre, page) {
  var isSeries = genre === 'series' || (genre && genre.startsWith('series-'));
  var promises = [browseCoflix(genre, page)];
  if (!genre || genre === 'series') promises.push(browsePurStream(isSeries ? 'tv' : 'movie', page));
  var results = await Promise.allSettled(promises);
  var coflix = results[0].status === 'fulfilled' ? results[0].value : { items: [], page: 1, lastPage: 1 };
  var ps = results.length > 1 && results[1].status === 'fulfilled' ? results[1].value : { items: [] };

  var seen = {};
  var merged = [];
  for (var i = 0; i < coflix.items.length; i++) {
    var h = posterHash(coflix.items[i].poster);
    if (h) seen[h] = true;
    merged.push(coflix.items[i]);
  }
  for (var j = 0; j < ps.items.length; j++) {
    var h2 = posterHash(ps.items[j].poster);
    if (h2 && seen[h2]) continue;
    if (h2) seen[h2] = true;
    merged.push(ps.items[j]);
  }

  return { items: merged, page: coflix.page, lastPage: Math.max(coflix.lastPage, ps.lastPage || 1) };
}

async function browseCoflix(genre, page) {
  var section = 'movies';
  if (genre === 'series') { section = 'series'; genre = ''; }
  else if (genre && genre.startsWith('series-')) { section = 'series'; genre = genre.slice(7); }
  var path = genre ? '/' + section + '/' + genre : '/' + section;
  var res = await cfetch(COFLIX + path + '?page=' + page);
  var html = await res.text();
  var results = [];
  var re = /<div class="item">[\s\S]*?<div class="version">(VF|VOSTFR)<\/div>[\s\S]*?<a[^>]*href="([^"]*)"[\s\S]*?<img[^>]*src="([^"]*)"[^>]*alt="([^"]*)"[\s\S]*?<\/div>\s*<\/div>\s*<\/div>/g;
  var m;
  while ((m = re.exec(html)) !== null) {
    if (m[1] !== 'VF') continue;
    var epMatch = m[2].match(/\/ep-(\d+)/);
    results.push({ title: m[4], poster: m[3], epId: epMatch ? epMatch[1] : '', url: m[2], src: 'c' });
  }
  var lastMatch = html.match(/page=(\d+)[^"]*"[^>]*>\s*<i[^>]*fa-angle-double-right/);
  var lastPage = lastMatch ? parseInt(lastMatch[1]) : parseInt(page);
  return { items: results, page: parseInt(page), lastPage: lastPage };
}

async function browsePurStream(type, page) {
  var res = await fetch(PURSTREAM + '/catalog/movies?types=' + type + '&page=' + page, { headers: { 'User-Agent': UA } });
  var json = await res.json();
  if (!json.data || !json.data.items || !json.data.items.data) return { items: [], lastPage: 1 };
  var items = json.data.items.data;
  var results = [];
  for (var i = 0; i < items.length; i++) {
    var it = items[i];
    var poster = (it.large_poster_path || '').replace('www.themoviedb.org/t/p/w600_and_h900_bestv2', 'image.tmdb.org/t/p/w300');
    results.push({
      title: it.title,
      poster: poster,
      psId: String(it.id),
      year: yearFromDate(it.release_date),
      src: 'p',
      isSeries: it.type === 'tv'
    });
  }
  var total = json.data.count || 0;
  var lastPage = Math.ceil(total / 20);
  return { items: results, page: parseInt(page), lastPage: lastPage };
}

// --- Search (both sources) ---

async function search(query) {
  var results = await Promise.allSettled([searchCoflix(query), searchPurStream(query)]);
  var coflix = results[0].status === 'fulfilled' ? results[0].value : [];
  var ps = results[1].status === 'fulfilled' ? results[1].value : [];
  var seen = {};
  var merged = [];
  for (var i = 0; i < coflix.length; i++) {
    var h = posterHash(coflix[i].poster);
    if (h) seen[h] = true;
    merged.push(coflix[i]);
  }
  for (var j = 0; j < ps.length; j++) {
    var h2 = posterHash(ps[j].poster);
    if (h2 && seen[h2]) continue;
    if (h2) seen[h2] = true;
    merged.push(ps[j]);
  }
  return merged;
}

async function searchCoflix(query) {
  var res = await cfetch(COFLIX + '/filter?keyword=' + encodeURIComponent(query) + '&vrf=');
  var html = await res.text();
  var results = [];
  var re = /<div class="item">[\s\S]*?<div class="version">(VF|VOSTFR)<\/div>[\s\S]*?<a[^>]*href="([^"]*)"[\s\S]*?<img[^>]*src="([^"]*)"[^>]*alt="([^"]*)"[\s\S]*?<\/div>\s*<\/div>\s*<\/div>/g;
  var m;
  while ((m = re.exec(html)) !== null) {
    if (m[1] !== 'VF') continue;
    var epMatch = m[2].match(/\/ep-(\d+)/);
    results.push({ title: m[4], poster: m[3], epId: epMatch ? epMatch[1] : '', url: m[2], src: 'c' });
  }
  if (!results.length) {
    var sres = await cfetch(COFLIX + '/ajax/search/suggest?keyword=' + encodeURIComponent(query));
    var sj = await sres.json();
    if (sj.status && sj.html) {
      var sre = /<a\s+class="item"\s+href="([^"]*)"[\s\S]*?<img\s+src="([^"]*)"[\s\S]*?class="name"[^>]*>([^<]*)<[\s\S]*?<span[^>]*>(\w*)<\/span>[\s\S]*?<span[^>]*>(\d*)<\/span>/g;
      while ((m = sre.exec(sj.html)) !== null) {
        if (!m[1].includes('-vf')) continue;
        var ep2 = m[1].match(/\/ep-(\d+)/);
        results.push({ title: m[3].trim(), poster: m[2], epId: ep2 ? ep2[1] : '', year: m[5], src: 'c' });
      }
    }
  }
  return results;
}

async function searchPurStream(query) {
  var res = await fetch(PURSTREAM + '/search-bar/search/' + encodeURIComponent(query) + '?types=movie,tv', { headers: { 'User-Agent': UA } });
  var json = await res.json();
  if (!json.data || !json.data.items) return [];
  var results = [];
  var sections = ['movies', 'tvs'];
  for (var s = 0; s < sections.length; s++) {
    var sec = json.data.items[sections[s]];
    if (!sec || !sec.items) continue;
    for (var i = 0; i < sec.items.length; i++) {
      var it = sec.items[i];
      var poster = (it.large_poster_path || '').replace('www.themoviedb.org/t/p/w600_and_h900_bestv2', 'image.tmdb.org/t/p/w300');
      results.push({
        title: it.title,
        poster: poster,
        psId: String(it.id),
        year: yearFromDate(it.release_date),
        src: 'p',
        isSeries: it.type === 'tv'
      });
    }
  }
  return results;
}

// --- Coflix playback ---

async function getEmbed(episodeId) {
  var res = await cfetch(COFLIX + '/ajax/episode/player?episode_id=' + episodeId, {
    method: 'POST',
    headers: { 'X-Requested-With': 'XMLHttpRequest', Origin: COFLIX },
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
    var res = await fetch(embedUrl, { headers: { 'User-Agent': UA, Referer: COFLIX + '/' } });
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

// --- PurStream playback ---

async function resolveUrl(url) {
  var ref = '';
  try { ref = new URL(url).origin + '/'; } catch (e) {}
  for (var i = 0; i < 5; i++) {
    var res = await fetch(url, {
      method: 'GET', redirect: 'manual',
      headers: { 'User-Agent': UA, Referer: ref || 'https://purstream.now/', Accept: '*/*', Range: 'bytes=0-0' }
    });
    var loc = res.headers.get('location');
    if (res.status >= 300 && res.status < 400 && loc) { ref = new URL(url).origin + '/'; url = loc; } else { break; }
  }
  return url;
}

async function getStreamPS(id) {
  var res = await fetch(PURSTREAM + '/stream/' + id, { headers: { 'User-Agent': UA } });
  var json = await res.json();
  if (!json.data || !json.data.items || !json.data.items.sources || !json.data.items.sources.length)
    throw new Error('not available');
  var src = json.data.items.sources[0];
  var mp4 = await resolveUrl(src.stream_url);
  return { mp4: mp4, format: src.format || 'mp4' };
}

async function streamMp4(videoUrl, request) {
  var h = { 'User-Agent': UA, Referer: 'https://purstream.now/' };
  var range = request.headers.get('Range');
  if (range) h['Range'] = range;
  var res = await fetch(videoUrl, { headers: h });
  var rh = {
    'Content-Type': 'video/mp4',
    'Accept-Ranges': 'bytes',
    'Access-Control-Allow-Origin': '*',
  };
  var cl = res.headers.get('Content-Length');
  if (cl) rh['Content-Length'] = cl;
  var cr = res.headers.get('Content-Range');
  if (cr) rh['Content-Range'] = cr;
  return new Response(res.body, { status: res.status, headers: rh });
}

// --- Coflix episodes & seasons ---

async function listEpisodes(movieId) {
  var res = await cfetch(COFLIX + '/ajax/episode/list-episode?movieId=' + movieId);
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

async function findSeasons(seriesName) {
  var res = await cfetch(COFLIX + '/filter?keyword=' + encodeURIComponent(seriesName) + '&vrf=');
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
  var res = await cfetch(COFLIX + '/' + slug);
  var html = await res.text();
  var mid = (html.match(/data-id="(\d+)"/) || [])[1];
  if (!mid) throw new Error('not found');
  var titleMatch = html.match(/<h1[^>]*class="[^"]*heading-name[^"]*"[^>]*>\s*<a[^>]*>([^<]*)</);
  if (!titleMatch) titleMatch = html.match(/<h1[^>]*>([^<]*)</);
  return { movieId: mid, title: titleMatch ? titleMatch[1].trim() : '' };
}
