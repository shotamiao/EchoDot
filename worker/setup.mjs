import { randomBytes } from 'node:crypto';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';

console.log('EchoDot v0.10 · 开发者 shotamiao · https://github.com/shotamiao/EchoDot');
const file = new URL('./.dev.vars', import.meta.url);
if (!existsSync(file)) {
  const token = () => randomBytes(18).toString('base64url');
  writeFileSync(file, 'WINDOWS_TOKEN=' + token() + '\nANDROID_TOKEN=' + token() + '\n',
    { flag: 'wx', mode: 0o600 });
}
const lines = readFileSync(file, 'utf8').trim().split(/\r?\n/);
if (lines.length !== 2 || !/^WINDOWS_TOKEN=[a-zA-Z0-9_-]{24}$/.test(lines[0]) ||
    !/^ANDROID_TOKEN=[a-zA-Z0-9_-]{24}$/.test(lines[1]) ||
    lines[0].slice(14) === lines[1].slice(14)) {
  throw Error('请检查 .dev.vars，需保留两行不同的设备密钥。如需重新生成，请先移走原文件。');
}
console.log('两台设备的密钥已保存在 worker/.dev.vars，请用文本编辑器查看。请勿公开或放入网站目录。');
