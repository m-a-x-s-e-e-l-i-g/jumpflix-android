// SPDX-License-Identifier: GPL-3.0-only
'use strict';
let communityRequest = 0;
function community(target = '', film = null) {
  if (busy) return;
  openSheet('community',film,target ? 'Profile & lists' : 'Community stats');
  sheet.target = target;
  requestCommunity();
}
function requestCommunity(change) {
  if (busy || sheet?.type !== 'community') return;
  sheet.request = ++communityRequest;
  sheet.change = change;
  sheet.status?.remove();
  $('sheet').scrollTop = 0;
  sheet.status = text('p', change ? 'Saving…' : 'Loading…');
  sheet.status.setAttribute('role','status');
  $('sheetBody').prepend(sheet.status);
  command('community',{target:sheet.target,request:sheet.request,change});
}
function communityReply(reply) {
  notice('');
  if (reply.expired) {
    onAccount({op:'logout',account:null,error:reply.error});
    return;
  }
  if (!$('sheet').open || sheet?.type !== 'community' || sheet.request !== reply.request) return;
  if (reply.error || !reply.data) {
    sheet.status.textContent = reply.error || 'Could not load JUMPFLIX.';
    if (!sheet.data) sheet.status.append(button('Retry',()=>requestCommunity()));
    return;
  }
  sheet.data = reply.data;
  if (sheet.change?.action === 'delete') sheet.list = null;
  drawCommunity();
}
const listedFilm = id => films.find(f=>numberOf(f)===String(id));
function communityTitle(film, label) {
  return button(label, () => { $('sheet').close(); show(film); }, 'entry');
}
function drawCommunity() {
  const panel = $('sheetBody');
  panel.replaceChildren();
  $('closeSheet').focus();
  $('sheet').scrollTop = 0;
  const {target,film,data} = sheet;
  if (!target) {
    const metrics = text('div','','metrics');
    for (const [label,value] of [['Members',data.members],['Ratings',data.ratings],['Reviews',data.reviews],['Average',Number(data.average).toFixed(1)]]) {
      const box = text('div','');
      box.append(text('strong',value),text('span',label));
      metrics.append(box);
    }
    const trend=text('div','','trend');
    const active=(data.activity||[]).map(row=>Number(row.active));
    const peak=Math.max(0,...active);
    for (const row of data.activity||[]) {
      const bar=text('span','');
      bar.title=row.day+' · '+row.active+' active viewers';
      bar.style.height=100*row.active/(peak||1)+'%';
      trend.append(bar);
    }
    panel.append(text('p',data.movies+' films · '+data.series+' series · '+data.episodes+' episodes'),
      metrics);
    if (peak) panel.append(text('p','Daily active viewers · peak '+peak),trend);
    panel.append(text('h3','Top contributors'));
    for (const leader of data.leaders) panel.append(button(leader.name+' · '+leader.points+' XPOP',()=>community(leader.id),'entry'));
    panel.append(text('h3','Most watched'));
    for (const row of data.top) {
      const item = listedFilm(row.id.split(':')[1]);
      if (item) panel.append(communityTitle(item,item.title+' · '+row.watchers+' viewers'));
    }
    return;
  }
  const own = target === 'me';
  const list = data.lists.find(l=>l.id===sheet.list);
  $('sheetTitle').textContent = list ? list.title : film ? 'Add to a list' : data.name;
  if (list) {
    panel.append(button('← All lists',()=>{sheet.list=null; drawCommunity();}));
    if (own) panel.append(button('Edit list',()=>communityForm('edit',list)));
    const visible = list.items.map(listedFilm).filter(Boolean);
    if (!visible.length) panel.append(text('p',own ? 'Choose Lists on a film or series to add a title.' : 'No available titles.'));
    for (const item of visible) {
      const row = text('div','','actions');
      row.append(communityTitle(item,item.title));
      if (own) row.append(button('Remove',()=>requestCommunity({action:'remove',list:list.id,media:Number(numberOf(item))})));
      panel.append(row);
    }
    if (own) panel.append(button('Delete list',()=>communityForm('delete',list)));
    return;
  }
  if (film) panel.append(text('h3',film.title));
  else {
    if (!own) panel.append(button('← Community stats',()=>community()));
    if (data.credit && data.credit!==data.name) panel.append(text('h3','Credited as '+data.credit));
    if (data.bio) panel.append(text('p',data.bio));
    if (data.instagram) panel.append(text('p','Instagram · @'+data.instagram));
    if (data.youtube) panel.append(text('p','YouTube · '+data.youtube.replace('https://www.youtube.com/','')));
    panel.append(text('p',[data.points==null?'':data.points+' XPOP',data.watched+' watched',
      data.ratings+' ratings',data.reviews+' reviews'].filter(Boolean).join(' · ')));
    if (own) panel.append(button('Edit profile',()=>communityForm('profile')));
  }
  panel.append(text('h3',own?'Your lists':'Public lists'));
  if (own) panel.append(button('New list',()=>communityForm('create'),'primary'));
  if (!data.lists.length) panel.append(text('p','No lists yet.'));
  for (const row of data.lists) {
    const media = film && Number(numberOf(film));
    const included = row.items.includes(media);
    const label = (film ? (included?'✓  ':'＋  ') : '')+row.title+' · '+(row.visible?'Public':'Private')+' · '+row.items.length;
    panel.append(button(label,()=>{
      if (film) requestCommunity({action:included?'remove':'add',list:row.id,media});
      else {sheet.list=row.id;drawCommunity();}
    },'entry'));
  }
}
function communityForm(action,list) {
  const panel = $('sheetBody');
  const data = sheet.data;
  panel.replaceChildren();
  $('sheetTitle').textContent = ({profile:'Edit public profile',create:'New list',edit:'Edit list',delete:'Delete list?'})[action];
  const change = {action,list:list?.id};
  function field(key,label,value,limit) {
    const container = text('label',label,'member-field');
    const input = document.createElement(key==='bio'?'textarea':'input');
    input.maxLength=limit;
    input.value=change[key]=value || '';
    input.oninput=()=>change[key]=input.value;
    container.append(input);
    panel.append(container);
  }
  if (action==='profile') {
    panel.append(text('p','These details appear on your public profile.'));
    field('bio','Bio',data.bio,400);
    field('instagram','Instagram handle',data.instagram,31);
    field('youtube','YouTube channel URL or @handle',data.youtube,250);
  } else if (action==='delete') {
    panel.append(text('p','Delete “'+list.title+'” and all its entries? This cannot be undone.'));
  } else {
    field('title','List name',list?.title,80);
    const label=text('label','Public list','member-field');
    const toggle=document.createElement('input');
    toggle.type='checkbox';
    toggle.checked=change.visible=!!list?.visible;
    toggle.onchange=()=>change.visible=toggle.checked;
    label.prepend(toggle);
    panel.append(label);
  }
  panel.append(button('Cancel',drawCommunity),button(action==='delete'?'Confirm deletion':'Save',()=>{
    if ('title' in change && !change.title.trim()) return panel.querySelector('input').focus();
    requestCommunity(change);
  },'primary'));
  panel.querySelector('input,textarea,button').focus();
}
$('community').onclick=()=>community();
$('namedLists').onclick=()=>community('me');
