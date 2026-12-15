const {chromium}=require(process.argv[2]);const fs=require('fs');
(async()=>{const b=await chromium.launch({channel:'msedge',headless:true,args:['--autoplay-policy=no-user-gesture-required','--mute-audio']});const page={context:()=>({browser:()=>b})};
for(const f of process.argv.slice(3)){const fn=eval(fs.readFileSync(f,'utf8'));console.log('## '+f);console.log(await fn(page));}await b.close()})()
