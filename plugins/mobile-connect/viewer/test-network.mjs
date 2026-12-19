import {isIP} from 'node:net';

// Deliberately only RFC1918 IPv4 on physical/shared LAN adapters plus loopback.
// No automatic passwordless VPN/CGNAT, public-address, or tunnel access.
const lanAddress=address=>{
  if(isIP(address)!==4)return false;
  const [a,b]=address.split('.').map(Number);
  return a===10||a===192&&b===168||a===172&&b>=16&&b<=31;
};
const virtual=/vpn|tailscale|wireguard|nordlynx|tun\d|tap\d|zerotier|virtual|hyper-v|vmware|vbox|veth|docker|loopback/i;
export function testNetworkInterfaces(interfaces){
  return Object.fromEntries(Object.entries(interfaces).filter(([name])=>!virtual.test(name)).map(([name,entries])=>[name,(entries??[]).filter(a=>!a.internal&&(a.family==='IPv4'||a.family===4)&&lanAddress(a.address)&&isIP(a.netmask)===4&&a.netmask!=='0.0.0.0')]).filter(([,entries])=>entries.length));
}
const ipNumber=ip=>ip.split('.').reduce((n,x)=>((n<<8)|Number(x))>>>0,0);
const asIPv4=ip=>String(ip??'').replace(/^::ffff:/,'');
export function allowTestRequest({remoteAddress,localPort,host,fetchSite,pathname,interfaces}){
  const entries=Object.values(testNetworkInterfaces(interfaces)).flat();
  const remote=asIPv4(remoteAddress);
  const local=remote==='::1'||isIP(remote)===4&&remote.startsWith('127.');
  if(!local){
    if(!lanAddress(remote))return false;
    const matched=entries.some(a=>(ipNumber(remote)&ipNumber(a.netmask))===(ipNumber(a.address)&ipNumber(a.netmask)));
    if(!matched)return false;
  }
  // Reject arbitrary Host values (e.g. a DNS-rebinding hostname). Only the
  // literal local IPs and localhost at the actual listening port may be used.
  const allowedHosts=new Set(['localhost','127.0.0.1','[::1]',...entries.map(x=>x.address)]);
  let u;
  try{
    if(typeof host!=='string'||/[\s\/@?#\\]/.test(host))return false;
    u=new URL('http://'+host);
  }catch{return false}
  if(!allowedHosts.has(u.hostname)||Number(u.port||80)!==localPort)return false;
  // A camera or external link can open the landing page. Cross-site requests
  // for the private API and media are not necessary for the test viewer.
  if(pathname.startsWith('/api/')&&fetchSite==='cross-site')return false;
  return true;
}
