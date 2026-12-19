import {makeFixture} from '../mock.mjs';
const f=await makeFixture({testMode:true});
console.log(f.url);
process.on('SIGINT',async()=>{await f.close();process.exit()});
process.on('SIGTERM',async()=>{await f.close();process.exit()});
