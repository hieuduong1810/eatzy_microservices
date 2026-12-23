const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const pause=ms=>new Promise(r=>setTimeout(r,ms));
const p95=values=>{if(!values.length)return null;const sorted=[...values].sort((a,b)=>a-b);return sorted[Math.ceil(sorted.length*.95)-1];};
exports.run=async function run(actors,fixture){
 assert.equal(fixture.baseUrl,'http://127.0.0.1:18881');assert.equal(actors.length,100);assert.ok(actors.every(a=>a.token));
 const base=fixture.baseUrl,summary={scope:'Read spike100→1000→100VU, then1000 authenticated STOMP connections; no money writes or provider calls',stages:[]};
 const stages=[{vus:100,seconds:30},{vus:1000,seconds:60},{vus:100,seconds:30}];
 const newStage=stage=>({...stage,statuses:{},networkOrSchemaErrors:0,all:[],success:[]});
 let target=100,running=true,current=newStage(stages[0]),inFlight=0,maxInFlight=0;
 const readers=Array.from({length:1000},(_,id)=>(async()=>{
  while(running){
   if(id>=target){await pause(200);continue;}
   const stage=current,start=performance.now();inFlight++;maxInFlight=Math.max(maxInFlight,inFlight);
   try{
    const actor=actors[id%actors.length],r=await fetch(base+'/api/v1/restaurants/1/menu',{headers:{Authorization:'Bearer '+actor.token},signal:AbortSignal.timeout(10000)});
    const body=await r.text();stage.statuses[r.status]=(stage.statuses[r.status]||0)+1;
    if(r.status===200){assert.equal(JSON.parse(body).data.id,1);stage.success.push(performance.now()-start);}
   }catch{stage.networkOrSchemaErrors++;}
   finally{inFlight--;stage.all.push(performance.now()-start);}
   await pause(1000+Math.random()*200);
  }
 })());
 for(let index=0;index<stages.length;index++){
  const stage=stages[index];
  if(index>0)current=newStage(stage);
  target=stage.vus;
  console.log('Read characterization stage: '+stage.vus+'VU / '+stage.seconds+'s');
  await pause(stage.seconds*1000);
  summary.stages.push(current);
 }
 running=false;await Promise.all(readers);
 summary.maxHttpInFlight=maxInFlight;
 summary.stages=summary.stages.map(s=>({vus:s.vus,seconds:s.seconds,statuses:s.statuses,networkOrSchemaErrors:s.networkOrSchemaErrors,
  successfulRps:s.success.length/s.seconds,totalRps:s.all.length/s.seconds,p95SuccessfulMs:p95(s.success),p95AllMs:p95(s.all)}));
 const sockets=[],heartbeats=[],authenticated=new Set();let socketErrors=0,privacyViolations=0;
 async function connect(actor){
  const ws=new WebSocket(base.replace('http:','ws:')+'/ws/websocket',['v12.stomp']);sockets.push(ws);
  await new Promise((resolve,reject)=>{
   const timer=setTimeout(()=>{socketErrors++;ws.close();reject(Error('STOMP timeout'));},20000);let buffer='';
   ws.onopen=()=>ws.send(`CONNECT\naccept-version:1.2\nheart-beat:10000,10000\nAuthorization:Bearer ${actor.token}\n\n\0`);
   ws.onerror=()=>{clearTimeout(timer);socketErrors++;reject(Error('STOMP transport'));};
   ws.onmessage=e=>{buffer+=String(e.data);let end;while((end=buffer.indexOf('\0'))>=0){const frame=buffer.slice(0,end).trimStart();buffer=buffer.slice(end+1);
    if(frame.startsWith('CONNECTED')){clearTimeout(timer);authenticated.add(ws);ws.send('SUBSCRIBE\nid:orders\ndestination:/user/queue/orders\nack:auto\n\n\0');resolve();}
    else if(frame.startsWith('MESSAGE')){const m=JSON.parse(frame.slice(frame.indexOf('\n\n')+2));if(m.recipientEmail!==actor.email)privacyViolations++;}
    else if(frame.startsWith('ERROR')){clearTimeout(timer);authenticated.delete(ws);socketErrors++;reject(Error('STOMP rejected'));}
   }};
  });
  heartbeats.push(setInterval(()=>{if(ws.readyState===WebSocket.OPEN)ws.send('\n');},10000));
 }
 try{
  for(let offset=0;offset<1000;offset+=25){await Promise.allSettled(Array.from({length:25},(_,i)=>connect(actors[(offset+i)%100])));await pause(500);}
  const peak=sockets.filter(s=>authenticated.has(s)&&s.readyState===WebSocket.OPEN).length;
  await pause(15000);
  summary.stomp={requestedConnections:1000,authenticatedIdentities:100,established:peak,retainedAfter15s:sockets.filter(s=>authenticated.has(s)&&s.readyState===WebSocket.OPEN).length,socketErrors,privacyViolations};
 }finally{heartbeats.forEach(clearInterval);sockets.forEach(s=>s.close());}
 const recoveryStart=performance.now();let recovered=false;
 for(let i=0;i<60;i++){
  try{const r=await fetch(base+'/api/v1/orders/dashboard',{headers:{Authorization:'Bearer '+actors.find(a=>a.role==='ADMIN').token},signal:AbortSignal.timeout(5000)});if(r.status===200){recovered=true;break;}}catch{}
  await pause(1000);
 }
 summary.recovery={healthyAdminResponse:recovered,ms:performance.now()-recoveryStart};
 const output=path.resolve(__dirname,'results/demo-stress-'+new Date().toISOString().replace(/[:.]/g,'-')+'.json');fs.writeFileSync(output,JSON.stringify(summary,null,2));
 console.log(JSON.stringify(summary));return summary;
};
