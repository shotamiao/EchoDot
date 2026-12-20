// Dev-only browser driver. The standalone preview has no runtime dependencies.
import {createRequire} from 'node:module';
const {chromium} = createRequire(import.meta.url)('playwright-core');
export function launch() {
  const executable = process.env.BROWSER_PATH
    ? {executablePath:process.env.BROWSER_PATH}
    : {channel:'chrome'};
  return chromium.launch({...executable,headless:true,args:['--disable-background-networking']});
}
