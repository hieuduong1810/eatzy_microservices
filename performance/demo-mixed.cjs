// Full-stack, synthetic COD/WALLET journeys. Tokens stay in memory; no real provider/payment.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const fixture=JSON.parse(fs.readFileSync(path.resolve(__dirname,'private/demo-load-fixtures.json'),'utf8'));
assert.equal(fixture.baseUrl,'http://127.0.0.1:18881','Refusing any target other than isolated eatzy-load');
const duration=Number(process.env.EATZY_LOAD_SECONDS||1800);
assert.ok(Number.isInteger(duration)&&duration>=30&&duration<=3600);
assert.equal(fixture.customers.length,90);assert.equal(fixture.drivers.length,8);
const actors=[...fixture.customers.map(a=>({...a,role:'CUSTOMER'})),...fixture.drivers.map(a=>({...a,role:'DRIVER'})),
 {...fixture.restaurant,role:'RESTAURANT'},{...fixture.admin,role:'ADMIN'}];
const customerIds=new Set(fixture.customers.map(a=>a.userId));
const samples={read:[],command:[],saga:[],sagaActivation:[],sagaSettlement:[],realtime:[]},counts={requests:0,httpStatuses:{},unexpected:0,businessConflicts:0,priceChanges:0,created:0,delivered:0,cancelled:0,privacyViolations:0,socketErrors:0};
const failures=[];let measuring=false,placing=false,workers=true,started,ending;
const customers=actors.filter(a=>a.role==='CUSTOMER'),drivers=actors.filter(a=>a.role==='DRIVER');
const restaurant=actors.find(a=>a.role==='RESTAURANT'),admin=actors.find(a=>a.role==='ADMIN');
const active=new Set(),seen=new Map(),ownedAccepted=new Map();
const unknownCreates=new Map(),orderActors=new Map();
const resultFile=path.resolve(__dirname,'results/demo-mixed-'+new Date().toISOString().replace(/[:.]/g,'-')+'.json');
fs.mkdirSync(path.dirname(resultFile),{recursive:true});
const pause=ms=>new Promise(r=>setTimeout(r,ms));
function failure(phase,error){counts.unexpected++;if(failures.length<30)failures.push({phase,error:String(error.message||error).slice(0,180)});}
async function api(actor,route,method='GET',body,{kind=method==='GET'?'read':'command',statuses=[200],conflict=false,key}={}){
 const start=performance.now(),recorded=measuring;let response;
 try{
  response=await fetch(fixture.baseUrl+'/api/v1'+route,{method,headers:{'Content-Type':'application/json',...(actor.token?{Authorization:'Bearer '+actor.token}:{}),...(key?{'Idempotency-Key':key}:{})},body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(15000)});
  const text=await response.text();
  if(recorded)counts.httpStatuses[response.status]=(counts.httpStatuses[response.status]||0)+1;
  if(method==='POST'&&route==='/orders'&&response.status===400&&JSON.parse(text).message?.startsWith('Phí giao hàng đã thay đổi.')){
   const changed=Error('Server quote changed; actor will request and confirm a fresh quote');changed.code='REQUOTE';throw changed;
  }
  if(response.status===409&&conflict){counts.businessConflicts++;return null;}
  if(!statuses.includes(response.status)){
   const error=Error(method+' '+route.replace(/\d+/g,':id')+' HTTP '+response.status);error.status=response.status;throw error;
  }
  return text?JSON.parse(text).data:null;
 }catch(error){
  if(error.code==='REQUOTE')throw error;
  const wrapped=new Error(method+' '+route.replace(/\d+/g,':id')+': '+error.message,{cause:error});wrapped.status=error.status;throw wrapped;
 }finally{
  if(recorded){counts.requests++;samples[kind]?.push(performance.now()-start);}
 }
}
async function login(actor){
 const response=await api(actor,'/auth/login','POST',{username:actor.email,password:'EatzyDev123!'});
 actor.token=response.access_token;
 const current=await api(actor,'/auth/account');
 assert.equal(current.user.id,actor.userId);assert.equal(current.user.role.name.replace(/^ROLE_/,''),actor.role);
}
async function connect(actor){
 const socket=new WebSocket(fixture.baseUrl.replace('http:','ws:')+'/ws/websocket',['v12.stomp']);actor.socket=socket;
 await new Promise((resolve,reject)=>{
  const timer=setTimeout(()=>reject(Error('STOMP connect timeout')),20000);
  let buffer='';
  socket.onopen=()=>socket.send(`CONNECT\naccept-version:1.2\nheart-beat:10000,10000\nAuthorization:Bearer ${actor.token}\n\n\0`);
  socket.onmessage=e=>{
   buffer+=String(e.data);if(buffer.length>1048576){socket.close();return reject(Error('Oversized socket frame'));}
   let end;while((end=buffer.indexOf('\0'))>=0){const frame=buffer.slice(0,end).trimStart();buffer=buffer.slice(end+1);
    if(frame.startsWith('CONNECTED')){clearTimeout(timer);socket.send('SUBSCRIBE\nid:orders\ndestination:/user/queue/orders\nack:auto\n\n\0');resolve();}
    else if(frame.startsWith('MESSAGE')){
     const message=JSON.parse(frame.slice(frame.indexOf('\n\n')+2));
     if(message.recipientEmail!==actor.email){counts.privacyViolations++;continue;}
     const id=message.notificationId;if(!seen.has(actor.userId))seen.set(actor.userId,new Set());
     const ids=seen.get(actor.userId);if(ids.has(id))continue;ids.add(id);
     const when=Date.parse(message.timestamp);if(measuring&&Number.isFinite(when))samples.realtime.push(Math.max(0,Date.now()-when));
    }else if(frame.startsWith('ERROR')){clearTimeout(timer);counts.socketErrors++;reject(Error('STOMP rejected'));}
   }
  };
  socket.onerror=()=>{clearTimeout(timer);counts.socketErrors++;reject(Error('WebSocket transport failure'));};
 });
 actor.heartbeat=setInterval(()=>{if(actor.socket?.readyState===WebSocket.OPEN)actor.socket.send('\n');},10000);
}
function position(actor){if(actor.socket?.readyState===WebSocket.OPEN)actor.socket.send('SEND\ndestination:/app/driver/location\ncontent-type:application/json\n\n'+JSON.stringify({latitude:10.8827,longitude:106.7814})+'\0');}
async function waitOrder(actor,id,predicate,seconds=60){
 const deadline=Date.now()+seconds*1000;
 while(Date.now()<deadline){const order=await api(actor,'/orders/'+id);if(predicate(order))return order;await pause(250);}
 throw Error('Order workflow deadline exceeded');
}
async function customerLoop(actor){
 let iteration=0;
 while(placing){
  let id;
  try{
   await api(actor,'/restaurants?page=1&size=20');
   await api(actor,'/restaurants/1/menu');
   if(!placing)break;
   const existingCart=await api(actor,'/carts?page=1&size=1&filter=restaurantId:1');
   assert.ok(Array.isArray(existingCart.result),'Owner cart page must have a result array');
   if(existingCart.result.some(cart=>cart.customer?.id!==actor.userId)){
    counts.privacyViolations++;throw Error('Cart page returned a different owner');
   }
   const cart=await api(actor,'/carts','POST',{restaurant:{id:1},cartItems:[{dish:{id:1},quantity:1,
    cartItemOptions:[{menuOption:{id:1}},{menuOption:{id:264}}]}]});
   if(cart.customer?.id!==actor.userId||cart.restaurant?.id!==1){
    counts.privacyViolations++;throw Error('Cart write returned an unexpected owner or restaurant');
   }
   assert.equal(Number(cart.cartTotal),35000,'Cart must use the server-priced fixture subtotal');
   if(!placing)break;
   const quote=await api(actor,'/orders/delivery-fee','POST',{restaurantId:1,deliveryLatitude:10.883,deliveryLongitude:106.7815});
   if(!placing)break;
   const body={customer:{id:actor.userId},restaurant:{id:1},deliveryAddress:'SYNTHETIC LOAD ONLY',deliveryLatitude:10.883,deliveryLongitude:106.7815,
    deliveryFee:quote.deliveryFee,subtotal:35000,totalAmount:35000+Number(quote.deliveryFee),paymentMethod:iteration%2?'COD':'WALLET',
    orderItems:[{dish:{id:1},quantity:1,orderItemOptions:[{menuOption:{id:1}},{menuOption:{id:264}}]}]};
   const key=crypto.randomUUID();unknownCreates.set(key,{actor,body});
   let order;const begin=performance.now(),measuredIntent=measuring;
   try{order=await api(actor,'/orders','POST',body,{statuses:[201,202],key});}
   catch(error){if(error.code==='REQUOTE'||[400,401,403,404,422].includes(error.status))unknownCreates.delete(key);throw error;}
   unknownCreates.delete(key);
   id=order.id;active.add(id);orderActors.set(id,actor);counts.created++;
   await waitOrder(actor,id,o=>o.workflowStatus==='ACTIVE',15);
   if(measuredIntent){const elapsed=performance.now()-begin;samples.saga.push(elapsed);samples.sagaActivation.push(elapsed);}
   await api(actor,'/carts/'+cart.id,'DELETE',undefined,{statuses:[200,204]});
   if(iteration%5===0)await api(actor,`/orders/${id}/customer/cancel`,'PATCH',undefined,{conflict:true});
   const deadline=Date.now()+600000;
   while(Date.now()<deadline){
    const current=await api(actor,'/orders/'+id);
    if(current.workflowStatus==='COMPLETED'&&current.orderStatus==='DELIVERED'){counts.delivered++;active.delete(id);break;}
    if(current.workflowStatus==='CANCELLED'){counts.cancelled++;active.delete(id);break;}
    await pause(2000);
   }
   if(active.has(id))throw Error('Fulfillment still pending after600s');
  }catch(error){if(error.code==='REQUOTE')counts.priceChanges++;else failure('customer',error);}
  iteration++;await pause(2000+Math.random()*3000);
 }
}
async function reconcileAndDrain(){
 // A timeout does not prove that POST rolled back. Replay only the same key/body;
 // keep unknown outcomes visible if the server cannot confirm them.
 for(const [key,attempt] of unknownCreates){
  try{
   const order=await api(attempt.actor,'/orders','POST',attempt.body,{statuses:[200,201,202],key});
   active.add(order.id);orderActors.set(order.id,attempt.actor);counts.created++;unknownCreates.delete(key);
  }catch(error){if(error.code==='REQUOTE'||[400,401,403,404,422].includes(error.status))unknownCreates.delete(key);else failure('reconcile-create',error);}
 }
 const deadline=Date.now()+600000;
 while(active.size&&Date.now()<deadline){
  const ids=[...active];
  for(let offset=0;offset<ids.length;offset+=8)await Promise.all(ids.slice(offset,offset+8).map(async id=>{
   try{
    const order=await api(orderActors.get(id),'/orders/'+id);
    if(order.workflowStatus==='CANCELLED'){active.delete(id);counts.cancelled++;}
    else if(order.workflowStatus==='COMPLETED'&&order.orderStatus==='DELIVERED'){active.delete(id);counts.delivered++;}
   }catch(error){failure('drain',error);}
  }));
  if(active.size)await pause(2000);
 }
}
async function restaurantLoop(){
 while(workers){
  try{
   const page=await api(restaurant,"/orders/my-restaurant?size=100&filter=orderStatus~'PENDING'%20or%20orderStatus~'PREPARING'%20or%20orderStatus~'DRIVER_ASSIGNED'");
   for(const order of page.result){
    if(!customerIds.has(order.customer?.id)||order.workflowStatus!=='ACTIVE')continue;
    if(order.orderStatus==='PENDING')await api(restaurant,`/orders/${order.id}/restaurant/accept`,'PATCH',undefined,{conflict:true});
    else if(['PREPARING','DRIVER_ASSIGNED'].includes(order.orderStatus))await api(restaurant,`/orders/${order.id}/restaurant/ready`,'PATCH',undefined,{conflict:true});
   }
  }catch(error){failure('restaurant',error);}
  await pause(1000);
 }
}
async function driverLoop(actor){
 const accepted=new Set();ownedAccepted.set(actor.userId,accepted);
 while(workers){
  try{
   position(actor);
   const order=await api(actor,`/orders/driver/${actor.userId}/active`,'GET',undefined,{statuses:[200,204]});
   if(order&&order.workflowStatus==='ACTIVE'&&customerIds.has(order.customer?.id)){
    const id=order.id;
    if(!accepted.has(id)&&['DRIVER_ASSIGNED','READY'].includes(order.orderStatus)){
     const result=await api(actor,`/orders/${id}/driver/accept`,'PATCH',undefined,{conflict:true});if(result)accepted.add(id);
    }else if(accepted.has(id)&&order.orderStatus==='READY')await api(actor,`/orders/${id}/driver/picked-up`,'PATCH',undefined,{conflict:true});
    else if(order.orderStatus==='PICKED_UP')await api(actor,`/orders/${id}/driver/arrived`,'PATCH',undefined,{conflict:true});
    else if(order.orderStatus==='ARRIVED'){
     const begin=performance.now(),measuredIntent=measuring;await api(actor,`/orders/${id}/driver/delivered`,'PATCH');
     await waitOrder(actor,id,o=>o.workflowStatus==='COMPLETED',15);
     if(measuredIntent){const elapsed=performance.now()-begin;samples.saga.push(elapsed);samples.sagaSettlement.push(elapsed);}
    }
   }
  }catch(error){failure('driver',error);}
  await pause(1000);
 }
}
async function adminLoop(){while(workers){try{await api(admin,'/orders/dashboard');}catch(error){failure('admin',error);}await pause(5000);}}
function percentile(values,p){if(!values.length)return null;const sorted=[...values].sort((a,b)=>a-b);return sorted[Math.min(sorted.length-1,Math.ceil(sorted.length*p)-1)];}
function report(final=false){
 const stats=Object.fromEntries(Object.entries(samples).map(([k,v])=>[k,{count:v.length,p95Ms:percentile(v,.95),maxMs:v.length?v.reduce((a,b)=>Math.max(a,b),0):null}]));
 const seconds=started?Math.min(duration,(Date.now()-started)/1000):0;
 const result={final,scope:'100 synthetic actors:90customer/8driver/restaurant/admin; catalog/owner cart/options/quote/COD/WALLET/cancel/fulfillment; explicit routing/weather stubs',
  requestedSeconds:duration,measuredSeconds:seconds,acceptanceDuration:duration>=1800&&seconds>=1800,thinkTimeSeconds:[2,5],counts,metrics:stats,
  rps:seconds?counts.requests/seconds:0,pendingOrderIds:[...active],unknownCreateCount:unknownCreates.size,failures,
  slo:final?{read:stats.read.count>0&&stats.read.p95Ms<=1000,command:stats.command.count>0&&stats.command.p95Ms<=2000,saga:stats.saga.count>0&&stats.saga.p95Ms<=10000,realtime:stats.realtime.count>0&&stats.realtime.p95Ms<=2000,
   unexpected:counts.requests>0&&counts.unexpected/counts.requests<.01,privacy:counts.privacyViolations===0,pending:active.size===0&&unknownCreates.size===0,
   mixedJourneyCoverage:stats.sagaActivation.count>0&&stats.sagaSettlement.count>0}:null};
 fs.writeFileSync(resultFile,JSON.stringify(result,null,2));return result;
}
async function main(){
 const marker=await api(admin,'/system-configurations/key/DEMO_LOAD_FIXTURE_VERSION');assert.equal(marker.configValue,'1');
 for(let index=0;index<actors.length;index++){await login(actors[index]);if((index+1)%10===0)console.log('Validated identities: '+(index+1));await pause(1250);}
 if(process.env.EATZY_STRESS_ONLY==='true'){
  const stress=await require('./demo-stress.cjs').run(actors,fixture);
  if(!stress.recovery.healthyAdminResponse||stress.stomp.privacyViolations)process.exitCode=1;
  return; // Characterization only; never emits a mixed-journey/soak acceptance result.
 }
 await api(customers[0],'/restaurants?page=1&size=20');
 await api(customers[0],'/restaurants/1/menu');
 await api(customers[0],'/orders/delivery-fee','POST',{restaurantId:1,deliveryLatitude:10.883,deliveryLongitude:106.7815});
 console.log('Warm-up passed: catalog, menu and synthetic delivery quote.');
 for(const actor of actors){await connect(actor);if(actor.role==='DRIVER'){await api(actor,'/driver-profiles/go-online','POST');position(actor);}}
 console.log('Preflight passed:100 validated identities and100 authenticated STOMP connections; tokens not logged.');
 placing=true;measuring=true;started=Date.now();ending=started+duration*1000;
 const timer=setInterval(()=>{report();console.log(JSON.stringify({elapsedSeconds:Math.floor((Date.now()-started)/1000),requests:counts.requests,created:counts.created,delivered:counts.delivered,cancelled:counts.cancelled,unexpected:counts.unexpected,pending:active.size}));},30000);
 const infrastructure=[restaurantLoop(),...drivers.map(driverLoop),adminLoop()];
 const journeys=customers.map(customerLoop);
 while(Date.now()<ending)await pause(1000);
 placing=false;measuring=false;await Promise.all(journeys);await reconcileAndDrain();workers=false;await Promise.all(infrastructure);clearInterval(timer);
 measuring=false;
 const result=report(true);console.log(JSON.stringify(result));
 if(!Object.values(result.slo).every(Boolean)||counts.privacyViolations)process.exitCode=1;
 if(process.env.EATZY_STRESS_AFTER==='true'&&active.size===0){
  for(const actor of actors){clearInterval(actor.heartbeat);actor.socket?.close();}
  await pause(1000);
  const stress=await require('./demo-stress.cjs').run(actors,fixture);
  if(!stress.recovery.healthyAdminResponse||stress.stomp.privacyViolations)process.exitCode=1;
 }
}
main().catch(error=>{failure('fatal',error);report(true);console.error('Load failed; details saved without tokens.');process.exitCode=1;}).finally(()=>{
 placing=false;workers=false;for(const actor of actors){clearInterval(actor.heartbeat);actor.socket?.close();}
 setTimeout(()=>process.exit(process.exitCode||0),250);
});
