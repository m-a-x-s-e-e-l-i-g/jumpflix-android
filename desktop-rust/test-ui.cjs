// SPDX-License-Identifier: GPL-3.0-only
// Optional UI test. Playwright and its Chromium binary are development tools only.
const {chromium} = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const {items} = require('../app/src/main/assets/catalog-seed.json');
(async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM});
  try {
    const page = await browser.newPage({viewport:{width:1200,height:750}});
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    await page.addInitScript(() => { window.ipc = { postMessage: value => window.sent = value }; });
    await page.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.host === 'jumpflix.localhost') {
        const name = url.pathname.slice(1) || 'index.html';
        const files = {'index.html':'src/index.html','style.css':'src/style.css','app.js':'src/app.js',
          'community.js':'src/community.js','discovery.js':'src/discovery.js','account.js':'src/account.js','controls.js':'src/controls.js','player.js':'src/player.js','kernel.svg':'src/kernel.svg',
          'brand.ttf':'../app/src/main/res/font/bebas_neue.ttf','popcorn.png':'../app/src/main/res/drawable-nodpi/mascot_icon.png'};
        return files[name] ? route.fulfill({path:files[name]}) : route.abort();
      }
      if (url.host === 'media.example.test' && process.env.TEST_VIDEO) {
        const bytes = fs.readFileSync(process.env.TEST_VIDEO);
        const start = Number(route.request().headers().range?.match(/bytes=(\d+)-/)?.[1] || 0);
        return route.fulfill({status:206,body:bytes.subarray(start),contentType:'video/webm',
          headers:{'Accept-Ranges':'bytes','Content-Range':'bytes '+start+'-'+(bytes.length-1)+'/'+bytes.length}});
      }
      if (['www.youtube.com','player.vimeo.com'].includes(url.host)) {
        return route.fulfill({contentType:'text/html',body:'<script>window.commands=[];onmessage=e=>commands.push(JSON.parse(e.data))</script>'});
      }
      if (route.request().resourceType() === 'image' && process.env.SCREENSHOT) return route.continue();
      return route.abort();
    });
    await page.goto('https://jumpflix.localhost/');
    assert.deepEqual(errors,[]);
    assert.equal(await page.evaluate(() => window.sent), 'ready');
    await page.evaluate(() => {connectAccount('fixture');onAccount({op:'resumeSession',account:null})});
    page.setDefaultTimeout(4500);
    await page.evaluate(data => receive(data,false,false), items.filter(i => i.available));
    assert.equal(await page.locator('.card').count(), 30);
    if (process.env.SCREENSHOT) {
      fs.mkdirSync('target',{recursive:true});
      if (process.env.LIVE_CATALOG) {
        const live = JSON.parse(fs.readFileSync(process.env.LIVE_CATALOG, 'utf8'));
        await page.evaluate(data => receive(data,true,false), live);
      }
      await page.waitForTimeout(3800);
      await page.screenshot({path:'target/home.png'});
      await page.evaluate(data => receive(data,false,false), items.filter(i => i.available));
    }
    await page.keyboard.press('ArrowRight');
    await page.keyboard.press('Enter');
    assert.equal(await page.evaluate(() => document.activeElement.id), 'query');
    await page.evaluate(()=>onAccount({op:'music',data:{'movie:316':[{title:'Fixturé Song',artist:'Test Composer',start:42}]}}));
    await page.fill('#query','fixture song');
    assert.equal(await page.locator('.card').count(),1);
    assert.match(await page.textContent('.track'), /Test Composer/);
    await page.fill('#query','test composer');
    assert.equal(await page.locator('.card').count(),1);
    await page.fill('#query','The Commons Boston');
    await page.getByRole('button',{name:'The Commons Boston',exact:true}).click();
    assert.match(await page.textContent('#sheetBody'),/Ninety Nine/);
    await page.keyboard.press('Escape');
    await page.fill('#query','ninety nine');
    await page.locator('.card').first().click();
    assert.match(await page.textContent('#hero h1'),/Ninety Nine/);
    await page.locator('#extra .people button').first().click();
    assert.match(await page.textContent('#sheetTitle'),/Commons Boston/);
    await page.click('#closeSheet');
    await page.getByRole('button',{name:'Reviews',exact:true}).click();
    await page.evaluate(()=>onAccount({op:'reviews',id:'movie:316',offset:0,data:{entries:[
      {id:1,body:'Enjoyed it! <b>safe text</b>',author:'Guest',date:'2026-03-04'}],more:true}}));
    assert.match(await page.textContent('article'),/<b>safe text/);
    assert.equal(await page.locator('article b').count(),0);
    await page.getByText('More reviews').click();
    await page.evaluate(()=>onAccount({op:'reviews',id:'movie:316',offset:10,data:{entries:[
      {id:2,body:'Second',author:'Guest',date:'2026-03-03'}],more:false}}));
    assert.equal(await page.locator('article').count(),2);
    await page.keyboard.press('Escape');
    await page.getByRole('button',{name:'Spots & songs'}).click();
    await page.evaluate(()=>onAccount({op:'spots',id:'movie:316',data:[{title:'Plaza',start:15}]}));
    assert.match(await page.textContent('#sheetBody'),/0:15.*Plaza/);
    await page.getByText(/0:42.*Fixturé Song/).click();
    assert.match(await page.getAttribute('iframe','src'),/start=42/);
    assert.match(await page.getAttribute('iframe','src'),/controls=0/);
    await page.evaluate(()=>window.dispatchEvent(new MessageEvent('message',{source:playing.frame.contentWindow,
      origin:'https://www.youtube.com',data:{event:'infoDelivery',info:{duration:100,currentTime:42,playerState:1}}})));
    assert.equal(await page.textContent('#elapsed'),'00:42');
    await page.click('#toggle');
    await page.click('#sound');
    await page.click('#forward');
    const yt=page.frames().find(f=>f.url().includes('youtube.com'));
    await yt.waitForFunction(()=>commands.some(c=>c.func==='seekTo' && c.args[0]===52));
    assert.deepEqual(await yt.evaluate(()=>commands.filter(c=>c.func && c.func!=='addEventListener').map(c=>c.func)),['pauseVideo','mute','seekTo']);
    await page.click('#credits');
    await page.getByText(/Plaza/).click();
    assert.equal(await page.locator('#player').isVisible(),true);
    await page.click('#back');
    await page.locator('#hero .actions button').last().click();
    await page.click('#hero .primary');
    assert.match(await page.getAttribute('iframe','src'),/^https:\/\/www\.youtube\.com\/embed\//);
    await page.click('#back');
    await page.keyboard.press('Escape');
    assert.equal(await page.evaluate(() => document.activeElement.className),'card');
    await page.click('#list');
    assert.equal(await page.locator('.card').count(),1);
    await page.click('#home');
    assert.equal(await page.locator('#grid .card').count(),6);
    const order = () => page.locator('#picks .card').evaluateAll(cards=>cards.map(c=>c.dataset.id));
    const before = await order();
    await page.click('#shuffle');
    const shuffled = await order();
    assert.notDeepEqual(before,shuffled);
    await page.locator('#picks .card').first().click();
    await page.keyboard.press('Escape');
    assert.deepEqual(await order(),shuffled);
    assert.equal(await page.evaluate(()=>document.activeElement.dataset.id),shuffled[0]);
    await page.click('#more');
    assert.equal(await page.locator('.card').count(),60);
    await page.click('#account');
    await page.fill('#email','fixture@example.test');
    await page.fill('#password','fixture-password');
    await page.check('#remember');
    await page.click('#signin .primary');
    const sent = () => page.evaluate(() => JSON.parse(window.sent.slice(8)));
    assert.equal((await sent()).op,'login');
    assert.equal((await sent()).remember,true);
    assert.equal(await page.inputValue('#password'),'');
    const account = {
      profile:{id:'fixture',name:'Alex',email:'fixture@example.test',google:true},saved:[],
      history:{'movie:316':{time:55,seen:false,position:30,duration:100}},
      stats:{points:30,watched_items:3,ratings_count:1,reviews_count:0,watched_movies:3,catalog_movies:350,
        watched_series:0,watched_episodes:0,catalog_episodes:30,total_position_seconds:5500,average_rating:8,
        contributions:{units:0,approved:0,pending:1,declined:0}},
      ratings:{316:8},reviews:{}
    };
    const reply = (op,account) => page.evaluate(payload => onAccount(payload), {op,account});
    await reply('login',account);
    const communityReply = async data => {
      const {op,request}=await sent();
      assert.equal(op,'community');
      await page.evaluate(r=>onAccount(r),{op,request,data});
    };
    const modal = page.locator('#sheet');
    const action = name => modal.getByRole('button',{name,exact:true}).click();
    const profile={id:'fixture',name:'Alex',bio:'Jump!',instagram:'',youtube:'',points:30,watched:3,ratings:1,reviews:0,lists:[]};
    await page.click('#community');
    await communityReply({activity:[{day:'2026-01-01',active:3}],members:50,ratings:5,reviews:2,average:8,movies:200,series:5,episodes:40,
      leaders:[{id:'public',name:'Sky',points:25}],top:[{id:'movie:316',watchers:2}]});
    await action('Sky · 25 XPOP');
    assert.equal((await sent()).target,'public');
    await communityReply({...profile,id:'public',name:'Sky'});
    assert.equal(await modal.getByText('Edit profile').count(),0);
    await action('Close');
    await page.getByText('Profile & lists',{exact:true}).click();
    await communityReply(profile);
    await action('Edit profile');
    await modal.getByLabel('Bio').fill('Test bio');
    await action('Save');
    assert.equal((await sent()).change.bio,'Test bio');
    await communityReply({...profile,bio:'Test bio'});
    await action('New list');
    await modal.getByLabel('List name').fill('Trips');
    await action('Save');
    assert.deepEqual((await sent()).change,{action:'create',title:'Trips',visible:false});
    profile.lists=[{id:'list1',title:'Trips',visible:false,items:[]}];
    await communityReply(profile);
    await action('Trips · Private · 0');
    await action('Edit list');
    await modal.getByLabel('Public list').check();
    await action('Save');
    assert.deepEqual((await sent()).change,{action:'edit',list:'list1',title:'Trips',visible:true});
    profile.lists[0].visible=true;
    await communityReply(profile);
    await action('Delete list');
    await action('Cancel');
    await action('Close');
    assert.equal(await page.textContent('#points'),'30');
    await page.evaluate(() => onAccount({op:'support',google:true}));
    assert.equal(await page.getByText('Continue with Google').isVisible(),false);
    assert.equal(await page.getByText('Connect Google account').count(),0);
    assert.equal(await page.getByText('Google connected').count(),1);
    if (process.env.SCREENSHOT) await page.screenshot({path:'target/account.png'});
    await page.click('#list');
    assert.equal(await page.locator('.card').count(),0);
    await page.click('#home');
    await page.locator('#continuing .entry').click();
    await page.getByRole('button',{name:'Lists',exact:true}).click();
    await communityReply(profile);
    await action('＋  Trips · Public · 0');
    assert.deepEqual((await sent()).change,{action:'add',list:'list1',media:316});
    profile.lists[0].items.push(316);
    await communityReply(profile);
    await action('✓  Trips · Public · 1');
    assert.equal((await sent()).change.action,'remove');
    await communityReply(profile);
    await action('Close');
    assert.equal(await page.inputValue('#extra select'),'8');
    await page.fill('#reviewText','My review');
    await page.getByText('Publish review').click();
    assert.equal((await sent()).value,'My review');
    assert.equal((await sent()).owner,'fixture');
    account.reviews[316]='My review';
    await reply('review',account);
    await page.getByText('Resume',{exact:true}).click();
    assert.match(await page.getAttribute('iframe','src'),/start=30/);
    const tick = (origin,pos) => page.evaluate(([origin,pos])=>{
      window.dispatchEvent(new MessageEvent('message',{source:playing.frame.contentWindow,origin,
        data:{event:'infoDelivery',info:{duration:100,currentTime:pos}}}));
    },[origin,pos]);
    await tick('https://invalid.example',90);
    assert.equal((await sent()).op,'review');
    await tick('https://www.youtube.com',50);
    assert.equal((await sent()).position,50);
    await tick('https://www.youtube.com',85);
    assert.equal((await sent()).position,85);
    account.history['movie:316'].seen=true;
    await reply('progress',account);
    await page.click('#back');
    await page.getByText('Rewatch',{exact:true}).waitFor();
    await page.click('#account');
    await page.getByText('Sign out').click();
    assert.equal((await sent()).op,'logout');
    await reply('logout',null);
    assert.equal(await page.locator('#member').textContent(),'');
    assert.equal(await page.getByText('Continue with Google').isVisible(),true);
    await page.click('#list');
    assert.equal(await page.locator('.card').count(),1);
    assert.equal(await page.locator('.seen').count(),0);
    assert.deepEqual(errors,[]);
    await page.evaluate(() => {
      const film = films[0];
      const video = {...film,playback:{kind:'vimeo',url:'https://vimeo.com/987654'}};
      if (watchKey(video) !== film.id + ':vimeo:987654') throw Error('Vimeo key mismatch');
      const hls = {...film,playback:{kind:'hls',url:'https://cdn.example.test/video.m3u8'}};
      if (!nativeVideo(hls) || watchKey(hls)!==film.id+':hls:'+hls.playback.url) throw Error('HLS key mismatch');
    });
    const show = items.find(i=>i.type==='series' && i.available);
    const episodeId = show.id+':ep:example';
    const second = {...account, profile:{id:'other',name:'Sam',google:false},history:{[episodeId]:{position:100,duration:200,time:100}}};
    await reply('login',second);
    await page.click('#account');
    assert.equal(await page.getByText('Connect Google account').isVisible(),true);
    await page.click('#home');
    await page.locator('#continuing .entry').click();
    assert.equal((await sent()).op,'series');
    await page.evaluate(show=>onAccount({op:'series',slug:show.slug,series:{...show,paid:false,
      seasons:[{number:1,episodes:[{id:'example',title:'Fixture episode',position:1,
        playback:{kind:'vimeo',url:'https://vimeo.com/987654'}}]},
        {number:2,episodes:[{id:'skip',available:false,playback:{kind:'vimeo',url:'https://vimeo.com/123'}},
          {id:'next',position:2,title:'Second fixture',playback:{kind:'youtube',url:'https://www.youtube.com/watch?v=abcdefghijk'}}]}]}}),show);
    await page.locator('#seasons .primary').first().click();
    assert.match(await page.getAttribute('iframe','src'),/#t=100s/);
    await page.evaluate(()=>window.dispatchEvent(new MessageEvent('message',{source:playing.frame.contentWindow,
      origin:'https://player.vimeo.com',data:{event:'timeupdate',data:{duration:200,seconds:170}}})));
    assert.match(await page.getAttribute('iframe','src'),/controls=0/);
    await page.click('#rewind');
    await page.frames().find(f=>f.url().includes('vimeo.com')).waitForFunction(()=>commands.some(c=>c.method==='setCurrentTime' && c.value===160));
    assert.equal((await sent()).media,episodeId);
    assert.equal((await sent()).owner,'other');
    assert.deepEqual(errors,[]);
    assert.equal(await page.isVisible('#nextUp'),false);
    const endEpisode = () => page.evaluate(()=>window.dispatchEvent(new MessageEvent('message',{
      source:playing.frame.contentWindow,origin:'https://player.vimeo.com',
      data:{event:'ended',data:{duration:200,seconds:200}}})));
    await endEpisode();
    assert.match(await page.textContent('#nextLabel'),/8s.*Second fixture/);
    await page.keyboard.press('Escape');
    assert.equal(await page.isVisible('#nextUp'),false);
    assert.equal(await page.isVisible('#player'),true);
    await page.click('#back');
    await page.locator('#seasons .primary').first().click();
    await endEpisode();
    await page.click('#playNext');
    assert.match(await page.getAttribute('iframe','src'),/abcdefghijk/);
    await page.evaluate(()=>window.dispatchEvent(new MessageEvent('message',{source:playing.frame.contentWindow,
      origin:'https://www.youtube.com',data:{event:'infoDelivery',info:{duration:100,currentTime:100,playerState:0}}})));
    assert.equal(await page.isVisible('#nextUp'),false);
    await page.click('#back');
    await page.click('#account');
    await page.selectOption('#delay','5');
    await page.click('#home');
    await page.locator('#continuing .entry').click();
    await page.locator('#seasons .primary').first().click();
    await endEpisode();
    await page.locator('iframe[src*="abcdefghijk"]').waitFor({timeout:8000});
    await page.click('#back');
    await page.click('#account');
    await page.selectOption('#delay','0');
    await page.click('#home');
    await page.locator('#continuing .entry').click();
    await page.locator('#seasons .primary').first().click();
    await endEpisode();
    assert.equal(await page.isVisible('#nextUp'),false);
    await page.click('#back');
    if (process.env.TEST_VIDEO) {
      await page.waitForFunction(()=>!playing);
      await page.evaluate(()=>play({type:'movie',title:'Playback check',id:'movie:99001',playback:{kind:'direct',url:'https://media.example.test/test.webm'}}));
      await page.waitForFunction(()=>playing.running && playing.position>0 && playing.duration>20);
      assert.equal(await page.evaluate(()=>playing.frame.controls),false);
      await page.waitForFunction(()=>$('player').classList.contains('quiet'));
      await page.mouse.move(220,320);
      await page.waitForFunction(()=>!$('player').classList.contains('quiet'));
      await page.keyboard.press('Space');
      await page.waitForFunction(()=>playing.frame.paused);
      await page.keyboard.press('m');
      assert.equal(await page.evaluate(()=>playing.frame.muted),true);
      await page.click('#forward');
      await page.waitForFunction(()=>playing.position>10);
      await page.locator('#timeline').focus();
      await page.keyboard.press('Home');
      await page.waitForFunction(()=>playing.position<1);
      await page.click('#expand');
      assert.equal(await page.evaluate(()=>window.sent),'fullscreen');
      await page.evaluate(()=>setFullscreen(true));
      await page.keyboard.press('Escape');
      assert.equal(await page.evaluate(()=>window.sent),'exitfull');
      assert.equal(await page.isVisible('#player'),true);
      await page.evaluate(()=>setFullscreen(false));
      await page.screenshot({path:'target/controls.png'});
      await page.keyboard.press('Escape');
      assert.equal(await page.isVisible('#player'),false);
      console.log('Passed local WebM playback, seek, mute, pause, auto-hide, fullscreen and Escape');
    }
    await page.reload();
    assert.equal(await page.inputValue('#delay'),'0');
    await page.evaluate(()=>connectAccount('fixture'));
    await page.click('#account');
    assert.equal(await page.isDisabled('#signin .primary'),true);
    await page.evaluate(()=>onAccount({op:'resumeSession',account:null,error:'Offline'}));
    await page.click('#restore');
    await reply('resumeSession',second);
    assert.equal(await page.isVisible('#signin'),false);
    assert.equal(await page.textContent('#member h1'),'Sam');
    assert.deepEqual(errors,[]);
    console.log('Passed community stats, profile editing, private and public lists, browse, shuffle, profiles, music, public reviews, credits, account, playback and autoplay');
  } finally { await browser.close(); }
})().catch(err => {console.error(err); process.exitCode = 1;});
