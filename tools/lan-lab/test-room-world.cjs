const fs=require('fs'),assert=require('assert'),child=require('child_process'),readline=require('readline');
const mc=require('minecraft-protocol'),squid=require('flying-squid');
const settings=require('flying-squid/config/default-settings.json');
const server=squid.createMCServer({...settings,host:'127.0.0.1',port:25569,version:'1.12.2','online-mode':false,logging:false,'view-distance':2,generation:{name:'superflat',options:{}},worldFolder:__dirname+'/test-world'});
let bridge;const records=[];const deadline=setTimeout(()=>{console.error('FAIL deadline');if(bridge)bridge.kill();process.exit(1)},90000);
server.on('ready',async()=>{try{
 bridge=child.spawn(process.env.JAVA_HOME+'/bin/java',['-cp',process.env.MAPLE_ROOM_TEST_CP,'com.maplecraft.RoomWorldHarness',process.env.MAPLE_ROOM_TEST_KEY,'25569'],{stdio:['pipe','pipe','pipe']});
 let errors='';bridge.stderr.on('data',d=>errors+=d.toString());
 const port=await new Promise((resolve,reject)=>{const lines=readline.createInterface({input:bridge.stdout});lines.on('line',line=>{if(line.startsWith('LOCAL_PORT='))resolve(Number(line.slice(11)))});bridge.on('exit',n=>{if(n)reject(Error('Java bridge exited '+n+': '+errors))});bridge.on('error',reject)});
 async function join(name){return new Promise((resolve,reject)=>{const c=mc.createClient({host:'127.0.0.1',port,username:name,auth:'offline',version:'1.12.2'});let joined=false,done=false;c.on('error',reject);c.on('kick_disconnect',p=>reject(Error(JSON.stringify(p))));c.on('login',()=>joined=true);c.on('map_chunk',()=>{if(done)return;done=true;records.push({name,uuid:c.uuid,login:joined,worldChunkReceived:true});c.end();setTimeout(resolve,300)});});}
 await join('MapleRoom4');await join('MapleRoom4');await join('MapleRoomB');assert.equal(records[0].uuid,records[1].uuid);assert.notEqual(records[0].uuid,records[2].uuid);assert(records.every(r=>r.login&&r.worldChunkReceived));bridge.stdin.end('stop\n');clearTimeout(deadline);
 fs.writeFileSync(process.env.MAPLE_ROOM_TEST_RESULT,JSON.stringify({fixture:'flying-squid',gameProtocol:'1.12.2',bind:'127.0.0.1',route:'protocol client -> local Java guest -> pinned TLS host -> local world fixture',externalNodes:0,records},null,2));console.log('PASS Minecraft login, world chunks, reconnect UUID and distinct player through the direct pinned-TLS room bridge. Local protocol fixture; no phone game or WAN tested.');process.exit(0);
}catch(e){console.error(e);if(bridge)bridge.kill();process.exit(1)}});
