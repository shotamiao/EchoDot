// The same indexed PNG is the Android launcher and the largest ICO entry.
// Only this repository asset is parsed here. User photos go through native decoders.
import {readFileSync,writeFileSync} from 'node:fs';
import {inflateSync} from 'node:zlib';
const source=readFileSync(new URL('../android/res/drawable-nodpi/echo_suzu.png',import.meta.url));
if(source.subarray(16,29).toString('hex')!=='00000100000001000803000000')
  throw Error('Expected a 256 x 256 non-interlaced indexed PNG');
const chunks=[];
let palette;
for(let i=8;i<source.length;i+=source.readUInt32BE(i)+12){
  const type=source.toString('ascii',i+4,i+8);
  const data=source.subarray(i+8,i+8+source.readUInt32BE(i));
  if(type==='PLTE')palette=data;
  if(type==='IDAT')chunks.push(data);
}
const raw=inflateSync(Buffer.concat(chunks),{maxOutputLength:257*256});
const indexes=Buffer.alloc(256*256);
function paeth(a,b,c){
  const p=a+b-c,x=Math.abs(p-a),y=Math.abs(p-b),z=Math.abs(p-c);
  return x<=y && x<=z?a:y<=z?b:c;
}
for(let y=0;y<256;y++)for(let x=0;x<256;x++){
  const pos=y*256+x,filter=raw[y*257];
  const a=x?indexes[pos-1]:0,b=y?indexes[pos-256]:0,c=x&&y?indexes[pos-257]:0;
  if(filter>4)throw Error('Unsupported PNG filter');
  indexes[pos]=raw[pos+y+1]+[0,a,b,(a+b)>>1,paeth(a,b,c)][filter];
}
function bitmap(n){
  if(n===256)return source;
  const pixels=4*n*n, stride=Math.ceil(n/32)*4;
  const bmp=Buffer.alloc(40+pixels+stride*n);
  bmp.writeUInt32LE(40,0);bmp.writeUInt32LE(n,4);bmp.writeUInt32LE(n*2,8);
  bmp.writeUInt16LE(1,12);bmp.writeUInt16LE(32,14);bmp.writeUInt32LE(pixels,20);
  for(let y=0;y<n;y++)for(let x=0;x<n;x++){
    const rgb=[0,0,0],samples=Math.ceil(256/n);
    for(let i=0;i<samples;i++)for(let j=0;j<samples;j++){
      const u=Math.floor(256*(x+(i+.5)/samples)/n);
      const v=Math.floor(256*(y+(j+.5)/samples)/n);
      const p=3*indexes[v*256+u];
      for(let k=0;k<3;k++)rgb[k]+=palette[p+2-k];
    }
    const offset=40+4*((n-y-1)*n+x);
    for(let k=0;k<3;k++)bmp[offset+k]=Math.round(rgb[k]/(samples*samples));
    bmp[offset+3]=255;
  }
  return bmp;
}
const sizes=[16,20,24,32,48,256];
const dir=Buffer.alloc(6+sizes.length*16);
dir.writeUInt16LE(1,2);dir.writeUInt16LE(sizes.length,4);
let offset=dir.length;
const icons=sizes.map((n,i)=>{
  const bytes=bitmap(n),p=6+i*16;
  dir[p]=dir[p+1]=n&255;
  dir.writeUInt16LE(1,p+4);dir.writeUInt16LE(32,p+6);
  dir.writeUInt32LE(bytes.length,p+8);dir.writeUInt32LE(offset,p+12);
  offset+=bytes.length;
  return bytes;
});
writeFileSync(new URL('../.build/logo.ico',import.meta.url),Buffer.concat([dir,...icons]));
