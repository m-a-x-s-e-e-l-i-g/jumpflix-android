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
          'brand.ttf':'../app/src/main/res/font/bebas_neue.ttf','popcorn.png':'../app/src/main/res/drawable-nodpi/mascot_icon.png'};
        return files[name] ? route.fulfill({path:files[name]}) : route.abort();
      }
      if (route.request().resourceType() === 'image' && process.env.SCREENSHOT) return route.continue();
      return route.abort();
    });
    await page.goto('https://jumpflix.localhost/');
    assert.equal(await page.evaluate(() => window.sent), 'ready');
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
    await page.fill('#query','ninety nine');
    await page.locator('.card').first().click();
    assert.match(await page.textContent('h1'),/Ninety Nine/);
    await page.locator('.actions button').last().click();
    await page.click('.primary');
    assert.match(await page.getAttribute('iframe','src'),/^https:\/\/www\.youtube\.com\/embed\//);
    await page.click('#back');
    await page.keyboard.press('Escape');
    assert.equal(await page.evaluate(() => document.activeElement.className),'card');
    await page.click('#list');
    assert.equal(await page.locator('.card').count(),1);
    await page.click('#home');
    await page.click('#more');
    assert.equal(await page.locator('.card').count(),60);
    assert.deepEqual(errors,[]);
    console.log('Home, keyboard, search, details, save, player frame, Back and pagination passed');
  } finally { await browser.close(); }
})().catch(err => {console.error(err); process.exitCode = 1;});
