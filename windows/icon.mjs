// Rasterize the same two points and open ring as the Android vector at native icon sizes.
import { writeFileSync } from 'node:fs';
const sizes = [16, 20, 24, 32, 48];
const dir = Buffer.alloc(6 + sizes.length * 16);
dir.writeUInt16LE(1,2);
dir.writeUInt16LE(sizes.length,4);
let offset = dir.length;
const icons = sizes.map((n, i) => {
  const pixels = 4*n*n;
  const bmp = Buffer.alloc(40 + pixels + Math.ceil(n/32)*4*n);
  bmp.writeUInt32LE(40,0); bmp.writeUInt32LE(n,4); bmp.writeUInt32LE(2*n,8);
  bmp.writeUInt16LE(1,12); bmp.writeUInt16LE(32,14); bmp.writeUInt32LE(pixels,20);
  for (let y=0; y<n; y++) for (let x=0; x<n; x++) {
    let r=0,g=0,b=0,a=0;
    for (let sy=0;sy<4;sy++) for (let sx=0;sx<4;sx++) {
      const u = (x+(sx+.5)/4)*48/n-24, v=(y+(sy+.5)/4)*48/n-24;
      const d = Math.hypot(u,v);
      if (d>23.8) continue;
      const white = d<5 || Math.hypot(u-10,v+10)<4.4;
      const ring = Math.abs(d-13)<1.65 && (u<1 || v>-1);
      r+=white?255:ring?183:0; g+=white?255:ring?244:104; b+=white?255:ring?221:93; a++;
    }
    if(a) bmp.set([b/a,g/a,r/a,Math.round(255*a/16)],40+4*((n-1-y)*n+x));
  }
  const p = 6 + 16*i;
  dir[p]=dir[p+1]=n; dir.writeUInt16LE(1,p+4); dir.writeUInt16LE(32,p+6);
  dir.writeUInt32LE(bmp.length,p+8); dir.writeUInt32LE(offset,p+12);
  offset += bmp.length;
  return bmp;
});
writeFileSync(new URL('../.build/logo.ico',import.meta.url),Buffer.concat([dir,...icons]));
