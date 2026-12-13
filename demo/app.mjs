import { receiver, winner, appCoordinate, wgs84ToSk42 } from './simulation.mjs';
import { strings } from './strings.mjs';
const $ = (id) => document.getElementById(id);
const rates = [4800, 9600, 19200, 38400, 57600, 115200];
const constellations = [['GPS','gps',20],['GLONASS','glo',24],['BeiDou','bds',20],['Galileo','gal',20],['QZSS','qzss',10],['Other','other',10]];
const initialRecipients = [
  {id:1,name:'broadcast',host:'',port:10110,protocol:'TCP',listen:true,enabled:true},
  {id:2,name:'pc',host:'192.168.0.195',port:10110,protocol:'TCP',listen:false,enabled:true},
  {id:3,name:'pc2',host:'192.168.0.238',port:10110,protocol:'UDP',listen:false,enabled:false},
];
let saved;
try { saved = JSON.parse(localStorage.getItem('nmea2ip-demo-preferences') || 'null'); } catch { saved = null; }
let language = saved?.language === 'en' ? 'en' : 'ru';
let theme = saved?.theme === 'light' ? 'light' : 'dark';
let baud = rates.includes(saved?.baud) ? saved.baud : 9600;
let selectedBaud = baud;
let recipients = Array.isArray(saved?.recipients) && saved.recipients.every(r => Number.isInteger(r.id) && typeof r.name === 'string' && typeof r.host === 'string' && Number.isInteger(r.port) && r.port > 0 && r.port < 65536 && ['TCP','UDP'].includes(r.protocol) && typeof r.enabled === 'boolean' && typeof r.listen === 'boolean') ? saved.recipients : initialRecipients;
let nextId = Math.max(0,...recipients.map(r=>r.id)) + 1;
let mode = 'phone', format = 'd', datum = 'wgs84', screen = 'home';
let seconds = 0, sent = 0, timer, lastDate = new Date(), active, lastValid = null, lostAt = null;
let editingId = null, dialogOpener;
const t = (key,...args) => (strings[language][key] ?? key).replace(/%(\d+)\$[ds]/g, (_,n)=>String(args[Number(n)-1] ?? ''));
function save() {
  try { localStorage.setItem('nmea2ip-demo-preferences',JSON.stringify({language,theme,baud,recipients})); } catch { /* The demo also works with browser storage blocked. */ }
}
function select(group,value) {
  document.querySelectorAll(`button[data-${group}]`).forEach(b=>b.setAttribute('aria-pressed',String(b.dataset[group]===value)));
}
function localize() {
  document.documentElement.lang = language;
  document.documentElement.dataset.theme = theme;
  document.title = `NMEA2IP — ${t('demo_title')}`;
  document.querySelectorAll('[data-i18n]').forEach(e=>e.textContent=t(e.dataset.i18n));
  document.querySelectorAll('[data-label]').forEach(e=>e.setAttribute('aria-label',t(e.dataset.label)));
  document.querySelectorAll('[data-placeholder]').forEach(e=>e.placeholder=t(e.dataset.placeholder));
  select('language',language); select('theme',theme);
  syncSignatureTheme();
  $('status').textContent = '';
  render(); renderRecipients(); refreshBaud();
}
for (const [name,color] of constellations) {
  const row = document.createElement('div'); row.className='satellite'; row.style.setProperty('--sat',`var(--${color})`);
  row.innerHTML=`<span class="used">0</span><span class="sat-name">${name}</span><div class="bar" aria-hidden="true"><div class="fill"></div></div><span class="visible">0</span>`;
  $('satellites').append(row);
}
function sourceName(source) { return t(source==='usb'?'source_external':source==='combined'?'source_combined':'source_phone').replace(/^\S+\s/,''); }
function render() {
  const running=$('simulation').checked;
  const phone=receiver('phone',seconds,running&&$('phone-signal').checked,lastDate);
  const usb=receiver('usb',seconds,running&&$('usb-signal').checked,lastDate);
  active=mode==='combined'?winner(phone,usb):mode==='usb'?usb:phone;
  const fixed=running&&active.quality>0;
  if(fixed) { lastValid=active; lostAt=null; }
  else if(running&&lastValid&&!lostAt) lostAt=Date.now();
  if(!running) { lastValid=null; lostAt=null; }
  $('simulation-state').textContent=t(running?'running':'stopped');
  $('phone-signal').disabled=$('usb-signal').disabled=!running;
  for(const fix of [phone,usb]) $(`${fix.source}-quality`).textContent=fix.quality?t('sat_quality',fix.used,fix.hdop.toFixed(1)):t('no_signal');
  $('source-caption').textContent=mode==='phone'?t('virtual_phone'):running?`USB: ${t('virtual_usb')} · ${baud}`:t('usb_no_device');
  if(mode==='combined'&&running) $('source-caption').textContent=`${sourceName(active.source)} · ${t('selected_source')}`;
  $('fix-info').classList.toggle('active',fixed);
  $('fix-label').textContent=fixed?t('fix_3d',active.used):lostAt?t('fix_stale',Math.floor((Date.now()-lostAt)/1000)):t('fix_none');
  const position=fixed?active:running?lastValid:null;
  let coordinates=position?[position.lat,position.lon]:null;
  if(coordinates&&datum==='sk42') coordinates=wgs84ToSk42(...coordinates);
  $('latitude').textContent=coordinates?appCoordinate(coordinates[0],format):'—';
  $('longitude').textContent=coordinates?appCoordinate(coordinates[1],format):'—';
  document.querySelector('.coordinates').classList.toggle('compact',format!=='d');
  document.querySelector('.coordinates').setAttribute('aria-label',datum==='wgs84'?'WGS-84':t('coord_sys_sk42'));
  document.querySelectorAll('.satellite').forEach((row,i)=>{
    const sat=active.satellites[i]; row.querySelector('.used').textContent=sat.used; row.querySelector('.visible').textContent=sat.visible;
    row.querySelector('.fill').style.width=`${sat.visible/constellations[i][2]*100}%`;
    row.setAttribute('aria-label',`${constellations[i][0]}: ${sat.used} / ${sat.visible}`);
  });
  $('nmea').textContent=running?active.sentences.join('\n'):'—';
  $('active-source').textContent=!running?sourceName(mode):fixed?sourceName(active.source):t('no_signal');
  $('sent-count').textContent=sent.toLocaleString(language);
  $('clock').textContent=running?lastDate.toLocaleTimeString(language==='ru'?'ru-RU':'en-GB',{timeZone:'Europe/Moscow'}):'—';
  $('receiver-count').textContent=recipients.filter(r=>r.enabled).length;
}
function tick() {
  seconds++; lastDate=new Date(); render();
  sent+=active.sentences.length*recipients.filter(r=>r.enabled).length;
  $('sent-count').textContent=sent.toLocaleString(language);
}
$('simulation').addEventListener('change',()=>{
  clearInterval(timer); lastDate=new Date();
  if($('simulation').checked) timer=setInterval(tick,1000);
  render(); refreshBaud(); $('status').textContent=t($('simulation').checked?'status_started':'status_stopped');
});
for(const id of ['phone-signal','usb-signal']) $(id).addEventListener('change',render);
for(const group of ['source','format','datum']) document.querySelectorAll(`[data-${group}]`).forEach(button=>button.addEventListener('click',()=>{
  const value=button.dataset[group];
  if(group==='source') { mode=value; lastValid=null; lostAt=null; }
  if(group==='format') format=value;
  if(group==='datum') datum=value;
  select(group,value); render();
}));
function navigate(next) {
  screen=next; $('home-screen').hidden=next!=='home'; $('receivers-screen').hidden=next!=='receivers';
  if(next==='receivers') { renderRecipients(); $('back').focus(); } else $('receivers').focus();
}
$('receivers').addEventListener('click',()=>{ history.pushState({screen:'receivers'},'', '#receivers'); navigate('receivers'); });
$('back').addEventListener('click',()=>{ if(history.state?.screen==='receivers') history.back(); else { history.replaceState(null,'',location.pathname); navigate('home'); } });
window.addEventListener('popstate',()=>navigate(location.hash==='#receivers'?'receivers':'home'));
function placeDialog(dialog) {
  const rect=document.querySelector('.device').getBoundingClientRect();
  const width=Math.min(rect.width*(dialog.id==='info-dialog'?.95:.86),innerWidth-24);
  dialog.style.width=`${width}px`;
  dialog.style.left=`${Math.max(12,Math.min(innerWidth-width-12,rect.left+(rect.width-width)/2))}px`;
  const available=Math.min(innerHeight-32,rect.height*.9);
  dialog.style.maxHeight=`${available}px`;
  const height=Math.min(dialog.getBoundingClientRect().height,available);
  dialog.style.top=`${Math.max(16,Math.min(innerHeight-height-16,rect.top+(rect.height-height)/2))}px`;
}
function openDialog(dialog) {
  dialogOpener=document.activeElement;
  dialog.showModal(); placeDialog(dialog);
  const focus=dialog.querySelector('[data-close]')||dialog.querySelector('input'); focus?.focus();
}
for(const dialog of document.querySelectorAll('dialog')) {
  dialog.querySelectorAll('[data-close]').forEach(b=>b.addEventListener('click',()=>dialog.close()));
  dialog.addEventListener('close',()=>{closeBaud(false); if(dialogOpener?.isConnected&&!dialogOpener.closest('[hidden]')) dialogOpener.focus();else (screen==='receivers'?$('add-receiver'):$('settings')).focus();});
}
window.addEventListener('resize',()=>{const dialog=document.querySelector('dialog[open]');if(dialog)placeDialog(dialog);closeBaud(false);});
function syncSignatureTheme() {
  const root=$('signature').contentDocument?.documentElement;
  if(root) { root.style.backgroundColor=getComputedStyle($('settings-dialog')).backgroundColor; root.style.colorScheme=theme; }
}
$('signature').addEventListener('load',syncSignatureTheme);
$('settings').addEventListener('click',()=>{
  selectedBaud=baud; refreshBaud();
  $('signature').src=`./signature-touch.html?theme=${theme}`;
  openDialog($('settings-dialog'));
});
$('settings-dialog').addEventListener('close',()=>{$('signature').src='about:blank';});
document.querySelectorAll('[data-language]').forEach(b=>b.addEventListener('click',()=>{language=b.dataset.language;save();localize();placeDialog($('settings-dialog'));}));
document.querySelectorAll('button[data-theme]').forEach(b=>b.addEventListener('click',()=>{theme=b.dataset.theme;save();localize();}));
function refreshBaud() {
  const present=$('simulation').checked;
  $('baud-field').disabled=!present; $('baud-value').textContent=selectedBaud;
  $('apply-baud').disabled=!present||selectedBaud===baud;
  $('baud-hint').textContent=present?'':t('usb_absent');
  if(!present)closeBaud(false);
}
function closeBaud(focus=true) { $('baud-options').hidden=true;$('baud-field').setAttribute('aria-expanded','false');if(focus)$('baud-field').focus(); }
function openBaud() {
  const popup=$('baud-options');popup.replaceChildren();
  rates.forEach(rate=>{
    const option=document.createElement('button');option.type='button';option.role='option';option.textContent=rate;option.tabIndex=-1;
    option.setAttribute('aria-selected',String(rate===selectedBaud));
    option.addEventListener('click',()=>{selectedBaud=rate;refreshBaud();closeBaud();});
    popup.append(option);
  });
  popup.hidden=false;$('baud-field').setAttribute('aria-expanded','true');
  const rect=$('baud-field').getBoundingClientRect();popup.style.left=`${rect.left}px`;popup.style.width=`${rect.width}px`;
  const room=innerHeight-rect.bottom-16;popup.style.maxHeight=`${Math.min(216,Math.max(100,room))}px`;
  popup.style.top=`${room>=160?rect.bottom+2:Math.max(8,rect.top-218)}px`;
  popup.querySelector('[aria-selected="true"]').focus();
}
$('baud-field').addEventListener('click',()=>{$('baud-options').hidden?openBaud():closeBaud();});
$('baud-field').addEventListener('keydown',e=>{if(['ArrowDown','ArrowUp'].includes(e.key)){e.preventDefault();openBaud();}});
$('baud-options').addEventListener('keydown',e=>{
  const options=[...$('baud-options').children];let index=options.indexOf(document.activeElement);
  if(['ArrowDown','ArrowUp','Home','End'].includes(e.key)){e.preventDefault();index=e.key==='Home'?0:e.key==='End'?options.length-1:(index+(e.key==='ArrowDown'?1:-1)+options.length)%options.length;options[index].focus();}
  if(e.key==='Escape'){e.preventDefault();e.stopPropagation();closeBaud();}
  if(e.key==='Tab')closeBaud(false);
});
$('settings-dialog').addEventListener('click',e=>{if(!$('baud-options').hidden&&!$('baud-options').contains(e.target)&&!$('baud-field').contains(e.target))closeBaud(false);});
$('apply-baud').addEventListener('click',()=>{baud=selectedBaud;save();render();refreshBaud();$('status').textContent=t('baud_saved',baud);});
function renderRecipients() {
  const list=$('recipient-list');list.replaceChildren();
  if(!recipients.length){const empty=document.createElement('p');empty.className='empty';empty.textContent=t('no_receivers');list.append(empty);}
  for(const recipient of recipients){
    const card=document.createElement('div');card.className=`receiver${recipient.enabled?' enabled':''}`;
    const label=document.createElement('label');label.className='receiver-toggle';
    const toggle=document.createElement('input');toggle.type='checkbox';toggle.role='switch';toggle.checked=recipient.enabled;toggle.setAttribute('aria-label',recipient.name);
    const track=document.createElement('span');track.className='switch-track';track.setAttribute('aria-hidden','true');label.append(toggle,track);
    toggle.addEventListener('change',()=>{recipient.enabled=toggle.checked;card.classList.toggle('enabled',toggle.checked);save();render();});
    const info=document.createElement('div');info.className='receiver-info';
    const nameRow=document.createElement('div');nameRow.className='receiver-name';
    const name=document.createElement('strong');name.textContent=recipient.name;
    const badge=document.createElement('span');badge.className=`protocol-badge ${recipient.listen?'server':recipient.protocol.toLowerCase()}`;badge.textContent=recipient.listen?'SERVER':recipient.protocol;nameRow.append(name,badge);
    const address=document.createElement('p');address.className='receiver-address';address.textContent=recipient.listen?t('listening_port_fmt',recipient.port):t('addr_port_fmt',recipient.host,recipient.port);info.append(nameRow,address);
    const actions=document.createElement('div');actions.className='receiver-actions';
    const edit=document.createElement('button');edit.textContent='✎';edit.setAttribute('aria-label',`${t('edit')}: ${recipient.name}`);edit.addEventListener('click',()=>editRecipient(recipient));
    const remove=document.createElement('button');remove.textContent='✕';remove.className='remove';remove.setAttribute('aria-label',`${t('delete')}: ${recipient.name}`);
    remove.addEventListener('click',()=>{recipients=recipients.filter(r=>r.id!==recipient.id);save();renderRecipients();render();$('add-receiver').focus();});
    actions.append(edit,remove);card.append(label,info,actions);list.append(card);
  }
}
function updateListen() {
  const tcp=document.querySelector('[name="protocol"]:checked').value==='TCP';
  if(!tcp)$('recipient-listen').checked=false;
  $('recipient-listen').disabled=!tcp;
  $('recipient-host').disabled=tcp&&$('recipient-listen').checked;
}
function editRecipient(recipient=null) {
  editingId=recipient?.id??null;
  $('editor-title').textContent=t(recipient?'edit_receiver':'new_receiver');
  $('recipient-name').value=recipient?.name??'';$('recipient-host').value=recipient?.host??'';$('recipient-port').value=recipient?.port??10110;
  document.querySelector(`[name="protocol"][value="${recipient?.protocol??'UDP'}"]`).checked=true;
  $('recipient-listen').checked=recipient?.listen??false;
  $('form-error').textContent='';for(const id of ['recipient-host','recipient-port'])$(id).removeAttribute('aria-invalid');
  updateListen();openDialog($('editor-dialog'));$('recipient-name').focus();
}
$('add-receiver').addEventListener('click',()=>editRecipient());
document.querySelectorAll('[name="protocol"]').forEach(r=>r.addEventListener('change',updateListen));$('recipient-listen').addEventListener('change',updateListen);
$('recipient-form').addEventListener('submit',e=>{
  e.preventDefault();
  const name=$('recipient-name').value.trim()||t('unnamed'),host=$('recipient-host').value.trim(),port=Number($('recipient-port').value);
  const protocol=document.querySelector('[name="protocol"]:checked').value,listen=protocol==='TCP'&&$('recipient-listen').checked;
  for(const id of ['recipient-host','recipient-port'])$(id).removeAttribute('aria-invalid');
  const invalid=!listen&&(!/^(\d{1,3}\.){3}\d{1,3}$/.test(host)||host.split('.').some(p=>Number(p)>255))?['recipient-host','bad_ip']:!Number.isInteger(port)||port<1||port>65535?['recipient-port','bad_port']:null;
  if(invalid){$('form-error').textContent=t(invalid[1]);$(invalid[0]).setAttribute('aria-invalid','true');$(invalid[0]).focus();return;}
  const existing=recipients.find(r=>r.id===editingId);
  if(existing)Object.assign(existing,{name,host,port,protocol,listen});else recipients.push({id:nextId++,name,host,port,protocol,listen,enabled:false});
  save();renderRecipients();render();$('editor-dialog').close();$('add-receiver').focus();
});
$('fix-info').addEventListener('click',()=>{
  const fixed=$('simulation').checked&&active.quality>0;
  const source=mode==='combined'?t('source_combined_fmt',sourceName(active.source)):t(active.source==='usb'?'source_external_gnss':'source_phone_gps');
  $('info-title').textContent=t(fixed?'fix_popup_3d_title':lostAt?'fix_popup_stale_title':'fix_popup_none_title');
  $('info-content').textContent=fixed?t('fix_popup_3d_msg',source):lostAt?t('fix_popup_stale_msg',Math.floor((Date.now()-lostAt)/1000),source):t('fix_popup_none_msg',source);
  openDialog($('info-dialog'));
});
$('nmea-help').addEventListener('click',()=>{
  $('info-title').textContent=t('nmea_details_title');$('info-content').replaceChildren();
  if(!$('simulation').checked)$('info-content').textContent=t('nmea_details_empty');
  else for(const sentence of active.sentences){
    const section=document.createElement('div');section.className='nmea-explanation';const raw=document.createElement('code');raw.textContent=sentence;
    const explanation=document.createElement('p');const type=sentence.slice(3,6).toLowerCase(),talker=sentence.slice(1,3).toLowerCase();
    explanation.textContent=`(${type.toUpperCase()}, ${t('nmea_sys_'+talker)} — ${t('nmea_expl_'+type)})`;section.append(raw,explanation);$('info-content').append(section);
  }
  openDialog($('info-dialog'));
});
localize();if(location.hash==='#receivers')navigate('receivers');
