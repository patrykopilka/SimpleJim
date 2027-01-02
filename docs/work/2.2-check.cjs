// Run from the repo root with playwright-core and a local Chrome. See 2.2.md.
const assert = require('node:assert/strict');
const { pathToFileURL } = require('node:url');
const { chromium } = require('playwright-core');

async function checkShortScreens(browser) {
  const page = await browser.newPage({ offline: true, isMobile: true, hasTouch: true, colorScheme: 'light' });
  page.setDefaultTimeout(4000);
  const button = name => page.getByRole('button', { name, exact: true });
  // Exercise the compact footer breakpoint on both sides, plus short portrait and landscape.
  for (const [width, height] of [[320, 568], [360, 570], [360, 571], [640, 360]]) {
    await page.setViewportSize({ width, height });
    await page.goto(pathToFileURL('docs/SimpleJim-2.2.html').href);
    // A size check on visible controls alone would miss a hidden header.
    await button('Large text').tap();
    assert.equal(await button('Large text').getAttribute('aria-pressed'), 'true');
    await button('Use dark mode').tap();
    assert(await button('Use light mode').isVisible());
    await button('More').tap();
    await button('Try another example').tap();
    await page.getByRole('button', { name: /^Unfinished set/ }).tap();
    assert.match(await page.locator('main').innerText(), /Set 2 unfinished/);
    console.log('Short-screen controls passed', { width, height });
  }
  await page.close();
}

async function exercisePreview(browser, width, dark, large) {
  const context = await browser.newContext({
    offline: true, isMobile: true, hasTouch: true, deviceScaleFactor: 1,
    viewport: { width, height: width === 320 ? 700 : 844 }, colorScheme: 'light',
  });
  const page = await context.newPage();
  page.setDefaultTimeout(4000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('request', request => {
    if (request.url().startsWith('http')) errors.push(request.url());
  });
  const action = id => page.locator(`[data-action="${id}"]`).first();
  const tap = id => action(id).tap();
  const input = key => page.locator(`[data-set="${key}"]`);
  const content = () => page.locator('main').innerText();
  async function example(name) {
    await tap('more');
    await tap('examples');
    await tap('reset:' + name);
  }
  async function checkLayout() {
    const issues = await page.evaluate(() => {
      const controls = [...document.querySelectorAll('button,input,select,textarea')];
      const small = controls.filter(el => el.offsetHeight && (el.offsetWidth < 48 || el.offsetHeight < 48));
      const clipped = document.querySelector('#viewport').scrollWidth > document.documentElement.clientWidth;
      return { small: small.map(el => el.outerHTML), clipped };
    });
    assert.deepEqual(issues, { small: [], clipped: false });
  }

  await page.goto(pathToFileURL('docs/SimpleJim-2.2.html').href);
  if (dark) await tap('theme');
  if (large) await tap('size');
  assert.equal(await page.locator('html.dark').count(), Number(dark));
  assert.equal(await page.locator('html.large').count(), Number(large));
  await checkLayout();
  await tap('resume');
  await tap('copy:0');
  assert.equal(await input('0:1:r').inputValue(), '6');
  assert.match(await page.locator('.reference').innerText(), /95 lb × 8/);
  assert(await page.locator('.reference').evaluate(el => {
    const box = el.getBoundingClientRect();
    const view = document.querySelector('#viewport').getBoundingClientRect();
    return box.top >= view.top && box.bottom <= view.bottom;
  }));
  await tap('plus:0:1:w');
  await tap('plus:0:1:r');
  assert.equal(await input('0:1:w').inputValue(), '100');
  assert.equal(await input('0:1:r').inputValue(), '7');
  assert.equal(await input('0:0:w').inputValue(), '95');
  assert.equal(await input('0:0:r').inputValue(), '6');
  await checkLayout();
  await tap('repeat');
  await tap('close');
  await tap('mode:1');
  await page.locator('[data-run=distance]').fill('5');
  await page.locator('[data-run=duration]').fill('28:30');
  await tap('saveRun');
  assert.match(await content(), /28:30/);
  await tap('tab:0');
  await tap('resume');
  assert.equal(await input('0:1:r').inputValue(), '7');
  await tap('save');
  assert.match(await content(), /2 sets/);

  await tap('tab:3');
  await checkLayout();
  await page.getByRole('button', { name: /4 reps/ }).tap();
  assert.match(await content(), /21 Dec 2026 · 17:30/);
  assert.match(await content(), /105 lb × 4/);
  await tap('back');
  assert.equal(await page.locator('#lift option:checked').innerText(), 'Squat');
  await page.locator('.chart').tap({ position: { x: 5, y: 84 } });
  await tap('delete');
  await tap('deleteNow');
  await tap('undo');
  assert.match(await content(), /Squat/);

  await example('partial');
  await tap('resume');
  assert.equal(await input('0:1:w').inputValue(), '102.');
  assert(await action('copy:0').isDisabled());
  await tap('save');
  assert.equal(await input('0:1:w').inputValue(), '102.');
  await tap('addSet:0');
  await input('0:2:w').fill('95');
  await input('0:2:r').fill('5');
  await tap('tab:0');
  assert.match(await content(), /Set 2 unfinished/);
  await tap('resume');
  assert(await input('0:1:w').evaluate(el => {
    const box = el.getBoundingClientRect();
    return box.top >= document.querySelector('.reference').getBoundingClientRect().bottom &&
      box.bottom <= document.querySelector('#viewport').getBoundingClientRect().bottom;
  }));
  await tap('repeat');
  await tap('repeatNow');
  await tap('done:0:0');
  await tap('save');
  await page.locator('.calendar-row').first().tap();
  assert.match(await content(), /95 lb × 8/);
  assert.doesNotMatch(await content(), /Paused Bench Press/);

  await example('first');
  await tap('resume');
  await tap('preset:0');
  await input('0:0:w').fill('82,5');
  await input('0:0:r').fill('8');
  await tap('save');
  await tap('tab:3');
  assert.match(await content(), /82.5 lb/);
  assert.deepEqual(errors, []);
  await context.close();
  console.log('Passed', { width, dark, large });
}

(async () => {
  const browser = await chromium.launch({ executablePath: process.env.CHROME || '/usr/bin/google-chrome' });
  try {
    await checkShortScreens(browser);
    for (const [width, dark, large] of [[390, false, false], [320, true, true], [390, true, false], [502, false, true]]) {
      await exercisePreview(browser, width, dark, large);
    }
  } finally {
    await browser.close();
  }
})();
