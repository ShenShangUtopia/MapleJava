const fs = require('fs');
const crypto = require('crypto');
const squid = require('flying-squid');
const mc = require('minecraft-protocol');
const assert = require('assert');
const settings = require('flying-squid/config/default-settings.json');
const server = squid.createMCServer({...settings, host:'127.0.0.1', port:25569, version:'1.12.2', 'online-mode':false, logging:false, 'view-distance':2, generation:{name:'superflat',options:{}}, worldFolder:__dirname+'/test-world'});
const records=[];
const timeout=setTimeout(()=>{console.error('FAIL timeout',records);process.exit(1)},60000);
server.on('error',e=>{console.error(e);process.exit(1)});
function expected(name){let b=crypto.createHash('md5').update('OfflinePlayer:'+name).digest(); b[6]=(b[6]&15)|48;b[8]=(b[8]&63)|128;return b.toString('hex');}
function join(name){return new Promise((resolve,reject)=>{
const c=mc.createClient({host:'127.0.0.1',port:25569,username:name,auth:'offline',version:'1.12.2'});
let login=false, chunks=0;
c.on('error',reject); c.on('kick_disconnect',p=>reject(Error(JSON.stringify(p))));
c.on('login',()=>{login=true; assert.equal(c.uuid.replaceAll('-',''),expected(name));});
c.on('map_chunk',()=>{chunks++;if(chunks===1){records.push({name,uuid:c.uuid,login,chunkReceived:true});c.end();setTimeout(resolve,500)}});
});}
server.on('ready',async()=>{try{assert.equal(server._server.socketServer.address().address,'127.0.0.1'); await join('MapleLab');await join('MapleLab');await join('MapleLab2'); assert.equal(records[0].uuid,records[1].uuid);assert.notEqual(records[0].uuid,records[2].uuid);clearTimeout(timeout);fs.writeFileSync(__dirname+'/result.json',JSON.stringify({server:'flying-squid',version:'1.12.2',bind:'127.0.0.1',offline:true,records},null,2));console.log('PASS offline login, world chunks, stable UUID reconnect and distinct player');process.exit(0);}catch(e){console.error(e);process.exit(1)}});
