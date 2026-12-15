async (page) => {
  const N=__N__, pagef='__P__', kbps=__K__, hole=__H__, secs=__S__; const b=page.context().browser(); const out=[];
  const one=async n=>{ const c=await b.newContext({viewport:{width:1290,height:551}}); const p=await c.newPage(); const errs=[]; p.on('pageerror',e=>errs.push(String(e).slice(0,100)));
   try{ await p.goto('http://localhost:8799/'+pagef); 
    const s=await c.newCDPSession(p); const net=(o)=>s.send('Network.emulateNetworkConditions',{offline:o,latency:kbps?120:5,downloadThroughput:kbps?kbps*125:-1,uploadThroughput:kbps?40000:-1});
    await s.send('Network.enable'); await net(false);
    await p.evaluate(n=>{window.__t0=performance.now();window.__r={start:0,stall:0,maxStall:0,n:0};let last=-1,cur=0;
      setInterval(()=>{const v=document.querySelector('#screen video');const t=v?v.currentTime:-1;const now=performance.now();
       if(v&&t!==last&&t>0){if(!__r.start&&last>0)__r.start=Math.round((now-__t0)/100)/10;if(cur>=0.6){__r.n++}cur=0;last=t;}else if(__r.start){cur+=.2;__r.stall+=.2;__r.maxStall=Math.max(__r.maxStall,cur)}},200);
      [...document.querySelectorAll('button.ch')].find(x=>x.querySelector('.n').firstChild.textContent===n[0]&&(n[1]===undefined||x.dir===n[1])).click()},n);
    if(hole){await p.waitForTimeout(20000);await net(true);await p.waitForTimeout(hole*1000);await net(false);await p.waitForTimeout(secs*1000-20000-hole*1000)} else await p.waitForTimeout(secs*1000);
    out.push([n.join(' '),await p.evaluate(()=>{const v=document.querySelector('#screen video');const q=v&&v.getVideoPlaybackQuality();let av=null;try{const tr=hls;av=hls.latency&&Math.round(hls.latency)}catch(e){};return{start:__r.start,stalls:__r.n,stallSec:Math.round(__r.stall*10)/10,max:Math.round(__r.maxStall*10)/10,h:v&&v.videoHeight,t:v&&Math.round(v.currentTime%1000),rate:v&&v.playbackRate,av:(()=>{try{let m=0,k=0;hls.levels.forEach(l=>(l.details?l.details.fragments:[]).forEach(f=>{const e=f.elementaryStreams;if(e&&e.audio&&e.video){k++;m=Math.max(m,Math.abs(e.audio.startPTS-e.video.startPTS))}}));return Math.round(m*1000)+'ms/'+k}catch(e){return String(e)}})(),drop:q&&q.droppedVideoFrames+'/'+q.totalVideoFrames,lat:av,est:window.hls&&Math.round(hls.bandwidthEstimate/1000),msg:document.getElementById('msg').textContent}}),errs]);
   }catch(e){out.push([n.join(' '),'ERR '+String(e).slice(0,120)])} await c.close(); };
  await Promise.all(N.map(one)); return out.map(x=>JSON.stringify(x)).join('\n'); }
