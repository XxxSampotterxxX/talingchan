// แทรก scripts/pack-open.html ก่อน </body> ของเกมทั้ง 3 ชุด (แทนที่ของเดิมระหว่าง <!-- pk:start --> ... <!-- pk:end -->)
const fs=require('fs'),path=require('path');
const snip=fs.readFileSync(path.join(__dirname,'pack-open.html'),'utf8').trim();
for(const f of ['game/index.html','android/web/index.html','mobile/web/index.html']){
  const p=path.join(__dirname,'..',f);let s=fs.readFileSync(p,'utf8');
  const a=s.indexOf('<!-- pk:start -->'),b=s.indexOf('<!-- pk:end -->');
  if(a>=0&&b>a)s=s.slice(0,a)+snip+s.slice(b+'<!-- pk:end -->'.length);
  else{const i=s.lastIndexOf('</body>');s=s.slice(0,i)+snip+'\n'+s.slice(i)}
  fs.writeFileSync(p,s);console.log('ok',f);
}
