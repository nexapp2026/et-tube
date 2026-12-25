// PROTECTED FILE — added by Elie. Do not change without his explicit request.
// Stream sources: cdn-redge.media (French TNT), edge02.cdn.omxx.net (Canal+ Group),
// Dailymotion official accounts, Israeli channel CDNs.
// Pre-commit hook (tools/check-channels.sh) blocks any channel removal.
var KAN = 'https://kancdn.medonecdn.net/livehls/oil/kancdn-live/live/';
var CF = '/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/';
var EU = 'https://r.eu.cdn-redge.media/livehls/oeu/mt/live/';
// name, kind, colour, player, address and, for long segments only, how many seconds to stay
// behind the live edge. (franceinfo: YouTube's embedded live is sharper but stops every 40 seconds, so Dailymotion.)
var CHANNELS = {
  he: [
    ['ערוץ 12', 'כללי', '#0072bc', 'hls', 'https://r.il.cdn-redge.media/livehls/oil/freetv/live/keshet_12/live.livx/playlist.m3u8'],
    ['ערוץ 13', 'כללי', '#e63946', 'hls', 'https://d198ztbnlup2iq.cloudfront.net/out/v1/850e31c0e6fa4d94a44d6ccd63e4b400/index.m3u8'],
    ['ערוץ 14', 'חדשות', '#f4a261', 'hls', 'https://r.il.cdn-redge.media/livehls/oil/ch14/live/ch14/live.livx/playlist.m3u8'],
    ['i24NEWS', 'חדשות', '#3a86ff', 'hls', 'https://i24newshebrew-cdn.encoders.immergo.tv/master.m3u8'],
    ['13 קומדיה', 'בידור', '#ffbe0b', 'hls', 'https://d15ds134q59udk.cloudfront.net/out/v1/fbba879221d045598540ee783b140fe2/index.m3u8'],
    ['ערוץ הריאליטי', 'בידור', '#ff006e', 'hls', 'https://d2dffl3588mvfk.cloudfront.net/out/v1/d8e15050ca4148aab0ee387a5e2eb46b/index.m3u8'],
    ['הידברות', 'יהדות', '#2a9d8f', 'hls', 'https://htv-live.cybercdn.live/HidabrootIL/Live97/playlist.m3u8']
  ],
  fr: [
    ['TF1', 'Généraliste', '#003399', 'hls', EU + 'tf1/live.livx/playlist.m3u8'],
    ['TMC', 'Divertissement', '#009999', 'hls', EU + 'tmc_fr/live.livx/playlist.m3u8'],
    ['TFX', 'Divertissement', '#cc0066', 'hls', EU + 'tfx/live.livx/playlist.m3u8'],
    ['TF1 Séries Films', 'Séries', '#2d1b69', 'hls', EU + 'tf1_series_films/live.livx/playlist.m3u8'],
    ['M6', 'Généraliste', '#f47920', 'hls', EU + 'm6_fr/live.livx/playlist.m3u8'],
    ['W9', 'Divertissement', '#d4005c', 'hls', EU + 'w9_fr/live.livx/playlist.m3u8'],
    ['6ter', 'Famille', '#7ab648', 'hls', EU + '6ter_fr/live.livx/playlist.m3u8'],
    ['France 2', 'Généraliste', '#f1572d', 'hls', EU + 'france_2/live.livx/playlist.m3u8'],
    ['France 3', 'Généraliste', '#0060a9', 'hls', EU + 'france_3/live.livx/playlist.m3u8'],
    ['France 4', 'Jeunesse', '#6e2585', 'hls', EU + 'france_4/live.livx/playlist.m3u8'],
    ['France 5', 'Documentaires', '#00a86b', 'hls', EU + 'france_5/live.livx/playlist.m3u8'],
    ['CNEWS', 'Info', '#e63946', 'dm', 'x3b68jn'],

    ['franceinfo', 'Info', '#ffd60a', 'dm', 'x9rji6o'],
    ['i24NEWS', 'Info', '#3a86ff', 'hls', 'https://i24newsfrench-cdn.encoders.immergo.tv/master.m3u8'],
    ['Euronews', 'Info', '#4361ee', 'hls', 'https://2f6c5bf4.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/UmxheHhUVi1ldV9FdXJvbmV3c0ZyYW5jYWlzX0hMUw/playlist.m3u8'],
    ['RMC Story', 'Séries', '#f77f00', 'hls', 'https://d15aro46bnpfm8.cloudfront.net' + CF + 'cc-fqkqiax1078up/RMC_Story_FR.m3u8'],
    ['RMC Découverte', 'Documentaires', '#f77f00', 'hls', 'https://d16zzycxcd0m0r.cloudfront.net' + CF + 'cc-hixvx5kymecr9/RMC_Decouverte_FR.m3u8'],
    ['RMC Life', 'Divertissement', '#f77f00', 'hls', 'https://d3dcdjv6dx07iz.cloudfront.net' + CF + 'cc-eaaww2dyp3iih/RMC_Life_FR.m3u8'],
    ['Syfy', 'Séries', '#6b2fa0', 'hls', EU + 'syfy/live.livx/playlist.m3u8'],
    ['RTL9', 'Séries', '#00529b', 'hls', EU + 'rtl_9/live.livx/playlist.m3u8'],
    ['Téva', 'Divertissement', '#e84393', 'hls', EU + 'teva/live.livx/playlist.m3u8'],
    ['Paris Première', 'Divertissement', '#1a1a2e', 'hls', EU + 'paris_premiere/live.livx/playlist.m3u8'],
    ['Ushuaïa TV', 'Documentaires', '#e85d04', 'hls', EU + 'ushuaia/live.livx/playlist.m3u8'],
    ['T18', 'Divertissement', '#264653', 'hls', EU + 't18/live.livx/playlist.m3u8'],
    ['NOVO19', 'Généraliste', '#6c2dc7', 'hls', EU + 'novo_19/live.livx/playlist.m3u8'],
    ['Canal+ Foot', 'Sport', '#8cc63f', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/foot/index.m3u8'],
    ['13ème Rue', 'Séries', '#a1c93c', 'hls', 'http://92.5.166.217:3000/direct/1295685361'],

    ['Crime District', 'Séries', '#d4a017', 'hls', EU + 'crime_district/live.livx/playlist.m3u8'],
    ['Warner TV', 'Séries', '#1e3a5f', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/warner_tv_next/index.m3u8'],
    ['TV Breizh', 'Divertissement', '#00b4d8', 'hls', EU + 'tv_breizh/live.livx/playlist.m3u8'],

    ['C Star', 'Divertissement', '#f5c518', 'hls', EU + 'cstar/live.livx/playlist.m3u8'],
    ['Canal+', 'Généraliste', '#141414', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/canal/index.m3u8'],
    ['TCM Cinéma', 'Cinéma', '#8b1a1a', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/tcm_cinema/index.m3u8'],
    ['Planète+ Aventure', 'Documentaires', '#3d8b37', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/planete_a_e_hd/index.m3u8'],

    ['Novelas TV', 'Séries', '#e60012', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/novelas_tv_hd/index.m3u8'],
    ['TV5Monde', 'Généraliste', '#0040a0', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/tv5_monde/index.m3u8'],
    ['Polar+', 'Séries', '#1a2744', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/polar_hd/index.m3u8'],
    ['Canal+ Sport', 'Sport', '#00a651', 'hls', 'http://edge02.cdn.omxx.net/live/fr/fr/unit/canal_sport/index.m3u8']
  ]
};
// The channel's own logo, and the plate behind it ('d' = dark plate, for a white logo).
var LOGO = {
  'ערוץ 12': 'keshet12.png', 'ערוץ 13': 'ch13.png', 'ערוץ 14': 'ch14.png', 'i24NEWS': 'i24.png',
  '13 קומדיה': 'ch13.png', 'ערוץ הריאליטי': 'reality.png', 'הידברות': 'hidabroot.png',
  'TF1': 'tf1.png', 'TMC': 'tmc.png', 'TFX': 'tfx.png', 'TF1 Séries Films': 'tf1sf.png',
  'M6': 'm6.png', 'W9': 'w9.png', '6ter': '6ter.png',
  'CNEWS': 'cnews.png', 'franceinfo': 'franceinfo.png',
  'Euronews': 'euronews.png', 'RMC Story': 'rmcstory.png', 'RMC Découverte': 'rmcdecouverte.png', 'RMC Life': 'rmclife.png',
  'France 2': 'france2.png', 'France 3': 'france3.png', 'France 4': 'france4.png', 'France 5': 'france5.png',
  'Syfy': 'syfy.png', 'RTL9': 'rtl9.png', 'Téva': 'teva.png', 'Paris Première': 'parispremiere.png',
  'Ushuaïa TV': 'ushuaia.png', 'T18': 't18.png', 'NOVO19': 'novo19.png', 'Canal+ Foot': 'canalplusfoot.png',
  '13ème Rue': '13emerue.png', 'Crime District': 'crimedistrict.png', 'Warner TV': 'warnertv.png', 'TV Breizh': 'tvbreizh.png',
  'C Star': 'cstar.png', 'Canal+': 'canalplus.png', 'TCM Cinéma': 'tcmcinema.png',
  'Planète+ Aventure': 'planeteav.png', 'Novelas TV': 'novelastv.png', 'TV5Monde': 'tv5monde.png',
  'Polar+': 'polarplus.png', 'Canal+ Sport': 'canalsport.png',
};
var DARK = { 'ערוץ הריאליטי': 1, 'TMC': 1, 'T18': 1, 'Canal+ Foot': 1, 'Crime District': 1, 'Warner TV': 1, 'TV Breizh': 1, 'TCM Cinéma': 1 };
// What each filter button shows.
var KIND = { 'חדשות': 'news', 'Info': 'news' };
var ALL = [];
['he', 'fr'].forEach(function (lang) {
  CHANNELS[lang].forEach(function (c) { ALL.push({ name: c[0], tag: c[1], color: c[2], kind: c[3], src: c[4], sync: c[5], lang: lang, group: KIND[c[1]] || '' }); });
});
// The channels the steering-wheel buttons walk through (the ones that play on the live page).
var ZAP = ALL.filter(function (c) { return c.kind !== 'yt'; });
function channelUrl(c) {
  return c.kind === 'yt' ? 'https://m.youtube.com/@' + c.src + '/live' : '/live.html?play=' + encodeURIComponent(c.name);
}
