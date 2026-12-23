// Local console only. No arguments, environment reads, file writes or requests.
import {randomBytes} from 'node:crypto';
import {makeHash} from './api/admin.js';
if(!process.stdout.isTTY||process.argv.length!==2)throw Error('请在本机交互终端直接运行，不传参数、不重定向。');
const password=randomBytes(24).toString('base64url');
const hash=await makeHash(password);
console.log('请将下方网站管理员密码保存到密码管理器，勿截图、转发或提交。');
console.log(password);
console.log('只将下一行的变量名和哈希值分别填入 Vercel 服务端环境变量。');
console.log('ECHODOT_ADMIN_HASH='+hash);
