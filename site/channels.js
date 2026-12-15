// Every address here is the channel's own free live stream (its site, its YouTube or its Dailymotion).
var KAN = 'https://kancdn.medonecdn.net/livehls/oil/kancdn-live/live/';
var CF = '/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/';
var CHANNELS = {
  he: [
    ['כאן 11', 'כללי', '#00b4d8', 'hls', KAN + 'kan11/live.livx/playlist.m3u8'],
    ['ערוץ 13', 'כללי', '#e63946', 'hls', 'https://d198ztbnlup2iq.cloudfront.net/out/v1/850e31c0e6fa4d94a44d6ccd63e4b400/index.m3u8'],
    ['ערוץ 14', 'חדשות', '#f4a261', 'hls', 'https://r.il.cdn-redge.media/livehls/oil/ch14/live/ch14/live.livx/playlist.m3u8'],
    ['i24NEWS', 'חדשות', '#3a86ff', 'hls', 'https://i24newshebrew-cdn.encoders.immergo.tv/master.m3u8'],
    ['ערוץ הכנסת', 'כנסת', '#8d99ae', 'hls', 'https://kneset.gostreaming.tv/p2-kneset/_definst_/myStream/playlist.m3u8'],
    ['13 קומדיה', 'בידור', '#ffbe0b', 'hls', 'https://d15ds134q59udk.cloudfront.net/out/v1/fbba879221d045598540ee783b140fe2/index.m3u8'],
    ['ערוץ הריאליטי', 'בידור', '#ff006e', 'hls', 'https://d2dffl3588mvfk.cloudfront.net/out/v1/d8e15050ca4148aab0ee387a5e2eb46b/index_1.m3u8'],
    ['הידברות', 'יהדות', '#2a9d8f', 'hls', 'https://htv-live.cybercdn.live/HidabrootIL/Live97/playlist.m3u8']
  ],
  fr: [
    ['CNEWS', 'Info', '#e63946', 'dm', 'x3b68jn'],
    ['CNEWS Prime', 'Info', '#e63946', 'dm', 'x9u4hka'],
    ['France 24', 'Info', '#00a7e1', 'yt', 'FRANCE24'],
    ['franceinfo', 'Info', '#ffd60a', 'yt', 'franceinfo'],
    ['BFM2', 'Info', '#1d4ed8', 'hls', 'https://d1ib1gsg71oarf.cloudfront.net' + CF + 'cc-scp7wda722jph/BFM2_FR.m3u8'],
    ['i24NEWS', 'Info', '#3a86ff', 'hls', 'https://i24newsfrench-cdn.encoders.immergo.tv/master.m3u8'],
    ['Euronews', 'Info', '#4361ee', 'hls', 'https://2f6c5bf4.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/UmxheHhUVi1ldV9FdXJvbmV3c0ZyYW5jYWlzX0hMUw/playlist.m3u8'],
    ['LCP', 'Parlement', '#8d99ae', 'yt', 'lcpassembleenationale'],
    ['Sport en France', 'Sport', '#1d3f94', 'dm', 'x8sayn8'],
    ["L'Équipe", 'Sport', '#d00000', 'hls', 'https://dq37unyetkpcz.cloudfront.net' + CF + 'cc-m04j89j7k5gtp/LEquipe_FR.m3u8'],
    ['RMC Story', 'Séries', '#f77f00', 'hls', 'https://d15aro46bnpfm8.cloudfront.net' + CF + 'cc-fqkqiax1078up/RMC_Story_FR.m3u8'],
    ['RMC Découverte', 'Documentaires', '#f77f00', 'hls', 'https://d16zzycxcd0m0r.cloudfront.net' + CF + 'cc-hixvx5kymecr9/RMC_Decouverte_FR.m3u8'],
    ['RMC Life', 'Divertissement', '#f77f00', 'hls', 'https://d3dcdjv6dx07iz.cloudfront.net' + CF + 'cc-eaaww2dyp3iih/RMC_Life_FR.m3u8'],
    ['RFI', 'Radio', '#c1121f', 'yt', 'RFI_Fr'],
    ['France Inter', 'Radio', '#e5383b', 'yt', 'FranceInter'],
    ['Sud Radio', 'Radio', '#7209b7', 'dm', 'x8jqxru']
  ]
};
// The channel's own logo, and the plate behind it ('d' = dark plate, for a white logo).
var LOGO = {
  'כאן 11': 'kan11.png', 'ערוץ 13': 'ch13.png', 'ערוץ 14': 'ch14.png', 'i24NEWS': 'i24.png', 'ערוץ הכנסת': 'knesset.png',
  '13 קומדיה': 'ch13.png', 'ערוץ הריאליטי': 'reality.png', 'הידברות': 'hidabroot.png',
  'CNEWS': 'cnews.png', 'CNEWS Prime': 'cnews.png', 'France 24': 'france24.png', 'franceinfo': 'franceinfo.png', 'BFM2': 'bfm2.webp', 'Sport en France': 'sportenfrance.png',
  'Euronews': 'euronews.png', 'LCP': 'lcp.png', "L'Équipe": 'lequipe.png', 'RMC Life': 'rmclife.jpg', 'RFI': 'rfi.svg',
  'France Inter': 'franceinter.png', 'Sud Radio': 'sudradio.png'
};
var DARK = { 'ערוץ הריאליטי': 1 };
// What each filter button shows.
var KIND = { 'חדשות': 'news', 'Info': 'news', 'Sport': 'sport', 'Radio': 'radio' };
var ALL = [];
['he', 'fr'].forEach(function (lang) {
  CHANNELS[lang].forEach(function (c) { ALL.push({ name: c[0], tag: c[1], color: c[2], kind: c[3], src: c[4], lang: lang, group: KIND[c[1]] || '' }); });
});
// The channels the steering-wheel buttons walk through (the ones that play on the live page).
var ZAP = ALL.filter(function (c) { return c.kind !== 'yt'; });
function channelUrl(c) {
  return c.kind === 'yt' ? 'https://m.youtube.com/@' + c.src + '/live' : '/live.html?play=' + encodeURIComponent(c.name);
}
