const $ = id => document.getElementById(id);
let config = {auth:false,search:false}, session = null, selected = null, jpeg = '', signup = false;
let guestHistory = [];
const icon = name => {
  const svg = document.createElementNS('http://www.w3.org/2000/svg','svg');
  svg.setAttribute('class','icon');
  const use = document.createElementNS(svg.namespaceURI,'use');
  use.setAttribute('href','#'+name); svg.append(use); return svg;
};
function notice(text, target='message') {
  $(target).textContent=text; $(target).hidden=!text;
}
function saveSession(value) {
  session=value;
  if(value) sessionStorage.setItem('stylscan-session',JSON.stringify(value));
  else sessionStorage.removeItem('stylscan-session');
  $('accountBtn').querySelector('span').textContent=value?'Hesabım':'Daxil ol';
}
async function api(path, data, token) {
  const headers={};
  if(data!==undefined) headers['Content-Type']='application/json';
  if(token) headers.Authorization='Bearer '+token;
  const r=await fetch(path,{method:data===undefined?'GET':'POST',headers,
    body:data===undefined?undefined:JSON.stringify(data)});
  const result=await r.json();
  if(!r.ok) throw new Error(result.error||'Sorğu alınmadı.');
  return result;
}
async function refresh() {
  if(!session?.refresh_token) return false;
  try {
    const result=await api('/api/auth/refresh',{refresh_token:session.refresh_token});
    if(!result.access_token) throw new Error();
    saveSession(result); return true;
  } catch {saveSession(null); return false;}
}
async function authorized(path,data) {
  if(!session) throw new Error('Əvvəlcə hesabınıza daxil olun.');
  try {return await api(path,data,session.access_token);}
  catch(error) {
    if(error.message.includes('Sessiya bitib') && await refresh())
      return api(path,data,session.access_token);
    throw error;
  }
}
async function init() {
  try {
    config=await api('/api/config');
    $('mode').replaceChildren(document.createElement('span'),document.createTextNode('Mağaza kataloqları'));
    $('uploadHint').textContent='Şəkil oxşarlıq üçün StylScan serverinə göndərilir.';
    const hash=new URLSearchParams(location.hash.slice(1));
    if(hash.get('access_token') && hash.get('refresh_token')) {
      saveSession({access_token:hash.get('access_token'),refresh_token:hash.get('refresh_token'),email:''});
      history.replaceState(null,'',location.pathname+location.search);
    } else {
      try {const saved=JSON.parse(sessionStorage.getItem('stylscan-session')); if(saved) saveSession(saved);} catch {saveSession(null);}
    }
  } catch { $('mode').textContent='Bağlantı yoxdur'; }
}
function pick() {$('file').click();}
$('heroBtn').onclick=pick;
$('drop').onclick=pick;
$('drop').onkeydown=e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();pick();}};
for(const name of ['dragenter','dragover']) $('drop').addEventListener(name,e=>{e.preventDefault();$('drop').classList.add('drag');});
for(const name of ['dragleave','drop']) $('drop').addEventListener(name,e=>{e.preventDefault();$('drop').classList.remove('drag');});
$('drop').ondrop=e=>loadFile(e.dataTransfer.files[0]);
$('file').onchange=()=>loadFile($('file').files[0]);
let fileVersion=0;
function loadFile(file) {
  if(!file) return;
  notice('');
  if(!['image/jpeg','image/png'].includes(file.type) || file.size>10*1024*1024) {
    notice('JPG və ya PNG seçin. Ölçü 10 MB-dan çox olmamalıdır.'); return;
  }
  const version=++fileVersion, reader=new FileReader();
  reader.onload=()=>{
    const img=new Image();
    img.onload=()=>{
      if(version!==fileVersion) return;
      const canvas=document.createElement('canvas'), scale=Math.min(1,1100/Math.max(img.width,img.height));
      canvas.width=Math.max(1,Math.round(img.width*scale)); canvas.height=Math.max(1,Math.round(img.height*scale));
      const ctx=canvas.getContext('2d'); ctx.fillStyle='white';ctx.fillRect(0,0,canvas.width,canvas.height);ctx.drawImage(img,0,0,canvas.width,canvas.height);
      const url=canvas.toDataURL('image/jpeg',.86);
      jpeg=url.split(',')[1]; selected=canvas;
      $('previewImg').src=url; $('fileName').textContent=file.name;
      $('drop').hidden=true; $('preview').hidden=false; $('scanBtn').disabled=false;
    };
    img.onerror=()=>notice('Şəkli oxumaq mümkün olmadı.');
    img.src=reader.result;
  };
  reader.onerror=()=>notice('Faylı oxumaq mümkün olmadı.');
  reader.readAsDataURL(file);
}
$('removeBtn').onclick=()=>{
  ++fileVersion; selected=null;jpeg='';$('file').value='';$('previewImg').removeAttribute('src');
  $('preview').hidden=true;$('drop').hidden=false;$('scanBtn').disabled=true;notice('');
};
function colorName(canvas) {
  const c=document.createElement('canvas');c.width=24;c.height=24;
  const ctx=c.getContext('2d');ctx.drawImage(canvas,0,0,24,24);
  const d=ctx.getImageData(0,0,24,24).data;
  const palette={black:[35,35,35],white:[235,235,235],gray:[135,135,135],beige:[190,170,135],brown:[110,70,40],red:[190,45,45],orange:[220,120,40],yellow:[220,195,50],green:[65,115,65],blue:[55,90,170],purple:[130,70,150],pink:[220,135,165]};
  const votes={};
  for(let i=0;i<d.length;i+=4) {
    let best='',dist=Infinity;
    for(const [name,p] of Object.entries(palette)) {
      const v=(d[i]-p[0])**2+(d[i+1]-p[1])**2+(d[i+2]-p[2])**2;
      if(v<dist){dist=v;best=name;}
    }
    votes[best]=(votes[best]||0)+1;
  }
  return Object.entries(votes).sort((a,b)=>b[1]-a[1])[0][0];
}
function showResults(items,note) {
  const grid=$('resultGrid');grid.replaceChildren();
  $('resultNote').textContent=note;
  for(const item of items) {
    const card=document.createElement('article');card.className='result';
    if(item.image && /^https:\/\//i.test(item.image)) {
      const img=document.createElement('img');img.src=item.image;img.alt=item.title;img.loading='lazy';card.append(img);
    }
    const content=document.createElement('div');content.className='result-content';
    const title=document.createElement('strong');title.textContent=item.title;content.append(title);
    if(item.price) {
      const price=document.createElement('small');price.textContent=item.price+' '+item.currency;content.append(price);
    }
    if(item.seller) {
      const seller=document.createElement('small');seller.textContent='Satıcı: '+item.seller;content.append(seller);
    }
    if(/^https:\/\/(www\.)?(tentree|allbirds|colorfulstandard|kith)\.com\/products\//i.test(item.url)) {
      const a=document.createElement('a');a.href=item.url;a.target='_blank';a.rel='noopener noreferrer';
      a.textContent='Mağazada aç ↗';content.append(a);
    }
    card.append(content);grid.append(card);
  }
  $('results').hidden=false;$('results').scrollIntoView({behavior:'smooth',block:'start'});
}
$('scanBtn').onclick=async()=>{
  if(!selected) return;
  notice('');
  $('scanBtn').disabled=true;$('scanBtn').textContent='Axtarılır…';
  try {
    const r=session?await authorized('/api/scan',{image:jpeg}):await api('/api/scan',{image:jpeg});
    if(!session) {
      guestHistory.unshift({items:r.items,date:new Date().toISOString()});
      guestHistory=guestHistory.slice(0,8);
    }
    showResults(r.items,'Rəng və görünüş üzrə təxmini oxşarlıq · '+r.stores.join(', ')+(session&&!r.saved?' · Tarixçə saxlanmadı.':''));
  } catch(e) {notice(e.message);}
  finally {$('scanBtn').disabled=false;$('scanBtn').replaceChildren(icon('scan'),document.createTextNode(' Axtar'));}
};
document.querySelectorAll('.category').forEach(b=>b.onclick=async()=>{
  b.disabled=true;notice('');
  try {
    const r=await api('/api/catalog?q='+b.dataset.query);
    showResults(r.items,r.items.length?'Kateqoriya üzrə məhsullar · '+r.stores.join(', '):'Bu kateqoriyada məhsul tapılmadı.');
  } catch(e){notice(e.message);}
  finally {b.disabled=false;}
});
function authMode() {
  $('authTitle').textContent=signup?'Qeydiyyat':'Hesaba daxil ol';
  $('authSubmit').textContent=signup?'Qeydiyyatdan keç':'Daxil ol';
  $('toggleAuth').textContent=signup?'Hesabın var? Daxil ol':'Hesabın yoxdur? Qeydiyyatdan keç';
  $('password').autocomplete=signup?'new-password':'current-password';
  notice('','authMessage');
}
function openAuth() {
  signup=false;authMode();
  const logged=!!session;
  $('authTitle').textContent=logged?'Hesabım':'Hesaba daxil ol';
  $('authForm').hidden=logged||!config.auth;
  $('toggleAuth').hidden=logged||!config.auth;
  $('signout').hidden=!logged;
  $('authNote').textContent=logged?(session.email||'Hesaba daxil olmusan.'):config.auth?'E-poçt və şifrənlə davam et.':'Hesab sistemi üçün layihə sahibi Supabase sazlamalarını əlavə etməlidir.';
  $('authDialog').showModal();
}
$('accountBtn').onclick=openAuth;
$('toggleAuth').onclick=()=>{signup=!signup;authMode();};
$('authForm').onsubmit=async e=>{
  e.preventDefault();notice('','authMessage');$('authSubmit').disabled=true;
  try {
    const result=await api('/api/auth/'+(signup?'signup':'login'),{email:$('email').value,password:$('password').value});
    $('password').value='';
    if(result.access_token){saveSession(result);$('authDialog').close();}
    else notice('E-poçtuna gələn təsdiq keçidini aç, sonra daxil ol.','authMessage');
  } catch(err){notice(err.message,'authMessage');}
  finally {$('authSubmit').disabled=false;}
};
$('signout').onclick=()=>{saveSession(null);$('authDialog').close();};
document.querySelectorAll('[data-close]').forEach(b=>b.onclick=()=>$(b.dataset.close).close());
$('historyBtn').onclick=async()=>{
  const list=$('historyList');list.replaceChildren(document.createTextNode('Yüklənir…'));$('historyDialog').showModal();
  try {
    const history=session?(await authorized('/api/history')).history:guestHistory;
    list.replaceChildren();
    if(!history.length) list.textContent='Hələ axtarış yoxdur.';
    history.forEach(entry=>{
      const b=document.createElement('button');
      b.textContent=new Date(entry.date).toLocaleString('az')+' · '+entry.items.length+' nəticə';
      b.onclick=()=>{$('historyDialog').close();showResults(entry.items,'Əvvəlki axtarışın nəticələri.');};
      list.append(b);
    });
  } catch(e){list.textContent=e.message;}
};
init();
