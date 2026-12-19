import {randomBytes,scryptSync} from 'node:crypto';
import {writeFileSync,existsSync} from 'node:fs';
const password=process.env.EAGLE_MOBILE_PASSWORD;
if(!password || password.length<12){console.error('Password must have at least 12 characters. Use Setup.ps1.');process.exit(1)}
const salt=randomBytes(16).toString('hex');
const config={host:'0.0.0.0',port:41732,salt,passwordHash:scryptSync(password,salt,64).toString('hex')};
writeFileSync(new URL('./config.json',import.meta.url),JSON.stringify(config,null,2)+'\n',{mode:0o600});
console.log('Configuration saved. Restart all running servers.');
