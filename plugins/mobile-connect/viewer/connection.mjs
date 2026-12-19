import os from 'node:os';
import {isIP} from 'node:net';
import QRCode from './vendor/QRCode/index.js';
import QRErrorCorrectLevel from './vendor/QRCode/QRErrorCorrectLevel.js';

// Only addresses actually assigned to this server, never a URL supplied by the browser.
export function privateIPv4(address){
  if(isIP(address)!==4)return false;
  const [a,b]=address.split('.').map(Number);
  return a===10||a===192&&b===168||a===172&&b>=16&&b<=31||a===169&&b===254||a===100&&b>=64&&b<=127;
}
export function localConnections({host,port,localAddress,interfaces=os.networkInterfaces()}){
  const found=[];const seen=new Set();
  const current=String(localAddress??'').replace(/^::ffff:/,'');
  const any=host==='0.0.0.0'||host==='::';
  for(const [name,addresses] of Object.entries(interfaces)){
    for(const entry of addresses??[]){
      if(entry.internal||!(entry.family==='IPv4'||entry.family===4)||!privateIPv4(entry.address)||seen.has(entry.address))continue;
      if(!any&&host!==entry.address)continue;
      seen.add(entry.address);
      const vpn=/vpn|tailscale|wireguard|nordlynx|tun\d|tap\d|zerotier|virtual|hyper-v|vmware|vbox|veth|vethernet|docker/i.test(name);
      const wifi=/wlan|wi-?fi|wireless/i.test(name);
      const rank=entry.address===current?-100:vpn?20:wifi?0:5;
      found.push({name,address:entry.address,url:'http://'+entry.address+':'+port,rank});
    }
  }
  found.sort((a,b)=>a.rank-b.rank||a.name.localeCompare(b.name));
  return found.map(({rank,...x})=>x);
}
export function qrMatrix(url){
  const qr=new QRCode(0,QRErrorCorrectLevel.M);
  qr.addData(url);qr.make();
  return qr.modules.map(row=>row.map(Boolean));
}
export function connectionOptions(options){
  return localConnections(options).map(x=>({...x,matrix:qrMatrix(x.url)}));
}
