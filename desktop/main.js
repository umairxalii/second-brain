// Second Brain for Windows.
// A small wrapper around the live web app (https://umairxalii.github.io/second-brain/) that adds:
//  - its own window + tray icon, and starts with Windows (hidden in the tray)
//  - reminders shown as "Second Brain" notifications (so only this app needs to be allowed through Do Not Disturb)
//  - meeting recording of the PC's sound without Chrome's screen-share picker
//  - command-line control for a Stream Deck: --notetaker=toggle|start|stop and --goto=<page>
// The app's pages and data still come from the website, so merged pull requests update it automatically.
const { app, BrowserWindow, Tray, Menu, Notification, shell, session, desktopCapturer, ipcMain, nativeImage, clipboard, nativeTheme, screen, globalShortcut, net } = require('electron');
const path = require('path');

const APP_URL = process.env.SB_URL || 'https://umairxalii.github.io/second-brain/';
const APP_ORIGIN = new URL(APP_URL).origin;
const APP_PATH = new URL(APP_URL).pathname;
const ICON = path.join(__dirname, 'icon.png');

if (process.env.SB_USER_DATA) app.setPath('userData', process.env.SB_USER_DATA); // test runs only: keep them apart from the installed app
const APP_ID = process.env.SB_USER_DATA ? 'com.umairxalii.secondbrain.test' : 'com.umairxalii.secondbrain'; // test runs get their own ID so Windows doesn't mix up their icon with the real app's
app.setAppUserModelId(APP_ID); // must match "appId" in package.json, so Windows names notifications "Second Brain"
if (!app.requestSingleInstanceLock()) { app.quit(); return; }

// Google refuses sign-in from browsers that call themselves "Electron"; present as plain Chrome instead.
app.userAgentFallback = app.userAgentFallback.replace(/\s(Electron|SecondBrain|second-brain-desktop|Second Brain)\/\S+/g, '');

let win = null, tray = null, quitting = false;
// Command line (also from a second copy started while the app runs, e.g. a Stream Deck key):
//   --notetaker=toggle|start|stop   start or stop the meeting notetaker without bringing the window forward
//   --goto=<page>                   show the window on that page (capture, myday, notetaker, ...)
function cliOf(argv) {
  const o = { notetaker: '', goto: '' };
  for (const a of argv || []) {
    let m = /^--notetaker(?:=(\w+))?$/i.exec(String(a)); if (m) { const v = (m[1] || 'toggle').toLowerCase(); if (['toggle', 'start', 'stop'].includes(v)) o.notetaker = v; continue; }
    m = /^--goto=([\w-]{1,40})$/i.exec(String(a)); if (m) o.goto = m[1];
  }
  return o;
}
const cli = cliOf(process.argv);
const startHidden = process.argv.includes('--hidden') || (!!cli.notetaker && !cli.goto); // a notetaker command must not pop the window up
const isApp = url => { try { const u = new URL(url); return u.origin === APP_ORIGIN && u.pathname.startsWith(APP_PATH); } catch (e) { return false; } };
const isGoogleSignIn = url => { try { const u = new URL(url); return u.protocol === 'https:' && (u.hostname === 'accounts.google.com' || u.hostname.endsWith('.google.com')); } catch (e) { return false; } };
// Links opened outside the app: web pages, email, and the Zoom / Teams apps (zoommtg: opens Zoom directly)
const isMeetUrl = url => /^(?:zoommtg|msteams):\/\//i.test(url) || /^https:\/\/(?:[\w-]+\.)?(?:meet\.google\.com\/|zoom\.us\/(?:j|my|w|s)\/|teams\.microsoft\.com\/l\/meetup-join\/|teams\.live\.com\/meet\/|webex\.com\/meet\/)/i.test(url);
const openOutside = (url, fromJoin) => { try { const u = new URL(url); if (['https:', 'http:', 'mailto:', 'zoommtg:', 'msteams:'].includes(u.protocol)) { shell.openExternal(u.href); if (!fromJoin && isMeetUrl(u.href)) joinedMeeting(); } } catch (e) {} };

function showWin() { if (!win) return; if (win.isMinimized()) win.restore(); win.show(); win.focus(); }
// Ctrl+Shift+Space anywhere in Windows: bring the window up, or tuck it away again if it is already in front.
const SHORTCUT = 'CommandOrControl+Shift+Space';
function toggleWin() { if (!win || win.isDestroyed()) return; if (win.isVisible() && win.isFocused() && !win.isMinimized()) win.hide(); else showWin(); }
// Tray quick actions: show the window and ask the page to open a route ("capture" opens the quick-capture box).
function goto(h) { showWin(); if (win && !win.isDestroyed()) win.webContents.send('sb:goto', String(h || 'home')); }

// Always load the newest version of the site: drop the saved copy of the pages first.
// (This clears only downloaded files. Notes, tasks and settings are stored separately and are kept.)
let loadedAt = 0;
function loadFresh() {
  if (!win) return;
  win.webContents.session.clearCache().catch(() => {}).finally(() => {
    if (!win) return;
    loadedAt = Date.now();
    win.loadURL(APP_URL, { extraHeaders: 'Cache-Control: no-cache\nPragma: no-cache\n' });
  });
}
// While the app sits in the tray for days, refresh it quietly once the page is over 6 hours old,
// but only while the window is hidden and nothing is recording or waiting on Claude.
const BUSY_CHECK = `(()=>{try{return !!((typeof rec!=='undefined'&&(rec.on||rec.starting||rec.finishing))||(typeof state!=='undefined'&&((state.cp&&state.cp.busy)||(state.food&&state.food.busy))))}catch(e){return true}})()`;
setInterval(() => {
  if (!win || win.isVisible() || Date.now() - loadedAt < 6 * 3600e3) return;
  win.webContents.executeJavaScript(BUSY_CHECK, true).then(busy => { if (!busy && win && !win.isVisible()) loadFresh(); }).catch(() => {});
}, 3600e3);

// One slim bar instead of two: Windows' own title strip is hidden and its minimise / maximise / close buttons
// float over the right end of the page's top bar, coloured to match the page (light or dark).
const TITLE_H = 40;
let appTheme = 'auto';
const isDarkNow = () => appTheme === 'dark' || (appTheme !== 'light' && nativeTheme.shouldUseDarkColors);
const barColors = () => isDarkNow() ? { color: '#0a0b0e', symbolColor: '#e6e8ee', height: TITLE_H } : { color: '#f7f8fa', symbolColor: '#181a20', height: TITLE_H };
nativeTheme.on('updated', () => { try { if (win) win.setTitleBarOverlay(barColors()); } catch (e) {} });

// The window remembers its size and place (also on a second monitor). A saved place is only used while it still
// lands on a monitor that is plugged in. Windows gets the size slightly wrong the first time a window opens on a
// monitor with a different scale than the main one, so the saved size is applied once more after the window shows.
const MIN_W = 520, MIN_H = 480;
function savedBounds() {
  const b = readSettings().bounds; if (!b || typeof b !== 'object') return null;
  const { x, y, width, height } = b; if (![x, y, width, height].every(Number.isFinite)) return null;
  const onScreen = screen.getAllDisplays().some(d => { const a = d.workArea; return x < a.x + a.width - 80 && x + width > a.x + 80 && y < a.y + a.height - 80 && y + height > a.y + 40; });
  return onScreen ? { x: Math.round(x), y: Math.round(y), width: Math.max(MIN_W, Math.round(width)), height: Math.max(MIN_H, Math.round(height)), max: !!b.max } : null;
}
let boundsTimer = null;
function rememberBounds() {
  clearTimeout(boundsTimer);
  boundsTimer = setTimeout(() => {
    if (!win || win.isDestroyed() || win.isMinimized() || !win.isVisible()) return;
    const max = win.isMaximized(); const b = win.getNormalBounds();
    saveSettings({ bounds: { x: b.x, y: b.y, width: b.width, height: b.height, max } });
  }, 400);
}

function createWindow() {
  const sb = savedBounds();
  win = new BrowserWindow({
    width: sb ? sb.width : 1360, height: sb ? sb.height : 880, x: sb ? sb.x : undefined, y: sb ? sb.y : undefined,
    minWidth: MIN_W, minHeight: MIN_H, show: !startHidden,
    title: 'Second Brain', icon: ICON, backgroundColor: isDarkNow() ? '#0a0b0e' : '#f7f8fa', autoHideMenuBar: true,
    titleBarStyle: 'hidden', titleBarOverlay: barColors(),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false, backgroundThrottling: false, spellcheck: true },
  });
  win.removeMenu();
  if (sb) {
    const fit = () => { if (!win || win.isDestroyed() || sb.max) return; const n = win.getNormalBounds(); if (Math.abs(n.width - sb.width) > 2 || Math.abs(n.height - sb.height) > 2 || Math.abs(n.x - sb.x) > 2 || Math.abs(n.y - sb.y) > 2) win.setBounds(sb); };
    fit(); win.once('show', () => { setTimeout(fit, 60); setTimeout(fit, 400); });
    if (sb.max) win.maximize();
  }
  ['resize', 'move', 'maximize', 'unmaximize'].forEach(ev => win.on(ev, rememberBounds));
  // Tell the taskbar to use this app's own brain icon (stops Windows showing a remembered Electron icon instead).
  if (process.platform === 'win32' && app.isPackaged) win.setAppDetails({ appId: APP_ID, appIconPath: process.execPath, appIconIndex: 0, relaunchCommand: '"' + process.execPath + '"', relaunchDisplayName: 'Second Brain' });
  loadFresh();
  // No internet at start-up: try again every 15 seconds.
  win.webContents.on('did-fail-load', (e, code, desc, url, isMain) => { if (isMain && code !== -3) setTimeout(loadFresh, 15000); });
  // Command-line commands wait until the page is up (cold start, or the first load after being offline).
  win.webContents.on('did-finish-load', () => { if (!win || !isApp(win.webContents.getURL())) return; pageReady = true; const c = pendingCli; pendingCli = null; if (c) setTimeout(() => runCli(c, true), 300); });
  // (a real page load only, not a frame inside the page or a #hash change)
  win.webContents.on('did-start-navigation', (e, a, b, c) => { const d = a && typeof a === 'object' ? a : { isSameDocument: b, isMainFrame: c }; if (d.isMainFrame && !d.isSameDocument) { pageReady = false; writeState({ state: 'idle' }); } });
  win.webContents.on('render-process-gone', () => { pageReady = false; writeState({ state: 'idle' }); });
  // Closing the window keeps the app running in the tray, so reminders and recordings carry on.
  win.on('close', e => { if (!quitting) { e.preventDefault(); win.hide(); } });
  // Links: the app stays in the window, Google sign-in opens as a pop-up, everything else opens in the normal browser.
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (isGoogleSignIn(url)) return { action: 'allow', overrideBrowserWindowOptions: { width: 520, height: 680, autoHideMenuBar: true, icon: ICON } };
    openOutside(url); return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (e, url) => { if (!isApp(url)) { e.preventDefault(); openOutside(url); } });
  // Reload keys (Ctrl+Shift+R, Ctrl+R, F5) always fetch the newest version.
  win.webContents.on('before-input-event', (e, i) => {
    if (i.type !== 'keyDown') return;
    const k = (i.key || '').toLowerCase();
    if ((i.control && k === 'r') || k === 'f5') { e.preventDefault(); loadFresh(); }
  });
}

function createTray() {
  tray = new Tray(nativeImage.createFromPath(ICON).resize({ width: 16, height: 16 }));
  tray.setToolTip('Second Brain');
  const menu = () => Menu.buildFromTemplate([
    ...(() => { const nx = nextMeeting(); if (!nx) return [{ label: 'No meetings in the next 12 hours', enabled: false }, { type: 'separator' }];
      const now = Date.now(); const items = agenda.filter(x => (x.end || x.start + 3600e3) > now && x.start - now < 12 * 3600e3).sort((a, b) => a.start - b.start).slice(0, 6);
      return [{ label: (nx.join ? 'Join: ' : 'Next: ') + nx.title.slice(0, 40) + ' · ' + fmtIn(nx), click: () => { if (nx.join) { joined.set(nx.id, Date.now()); openOutside(nx.join, true); joinedMeeting(); } else goto('calendar'); } },
        ...items.slice(nx.join ? 0 : 1).filter(x => x !== nx || !nx.join).map(x => ({ label: fmtAt(x.start) + '  ' + x.title.slice(0, 40) + (x.join ? '  ·  Join' : ''), click: () => { if (x.join) { joined.set(x.id, Date.now()); openOutside(x.join, true); joinedMeeting(); } else goto('calendar'); } })),
        { label: 'Join next meeting', accelerator: JOIN_SHORTCUT, click: joinNext }, { type: 'separator' }]; })(),
    { label: 'Open Second Brain', accelerator: SHORTCUT, click: showWin },
    { label: 'Quick capture', click: () => goto('capture') },
    { label: 'Record a meeting', click: () => goto('notetaker') },
    { label: 'My Day', click: () => goto('myday') },
    { type: 'separator' },
    ...(updateReady ? [{ label: 'Restart to update to ' + updateReady, click: installUpdate }] : updater && app.isPackaged ? [{ label: 'Check for updates', click: () => checkUpdates(true) }] : []),
    { label: 'Banner position', submenu: [
      { label: 'Bottom right', type: 'radio', checked: bannerPos() === 'bottom', click: () => setBannerPos('bottom') },
      { label: 'Top right', type: 'radio', checked: bannerPos() === 'top', click: () => setBannerPos('top') },
      { type: 'separator' },
      { label: 'Second monitor', type: 'radio', checked: bannerScreen() === 'secondary', click: () => setBannerScreen('secondary') },
      { label: 'Main monitor', type: 'radio', checked: bannerScreen() === 'primary', click: () => setBannerScreen('primary') },
      { label: 'Monitor the mouse is on', type: 'radio', checked: bannerScreen() === 'mouse', click: () => setBannerScreen('mouse') }] },
    { label: 'Ask to record when a call starts', type: 'checkbox', checked: askRecord(), click: i => { saveSettings({ askRecord: i.checked }); if (!i.checked) dropRecCard(); } },
    { label: 'Start with Windows', type: 'checkbox', checked: app.getLoginItemSettings().openAtLogin,
      click: i => app.setLoginItemSettings({ openAtLogin: i.checked, args: ['--hidden'] }) },
    { label: 'Reload', click: loadFresh },
    { type: 'separator' },
    { label: 'Quit', click: () => { quitting = true; app.quit(); } },
  ]);
  tray.setContextMenu(menu());
  tray.on('right-click', () => tray.setContextMenu(menu()));
  tray.on('click', showWin);
  refreshTray = () => { try { tray.setContextMenu(menu()); const nx = nextMeeting(); tray.setToolTip(nx ? nx.title.slice(0, 60) + ' · ' + fmtIn(nx) : 'Second Brain'); } catch (e) {} };
  setInterval(refreshTray, 30e3);
}
let refreshTray = () => {};

// Updates: new installers are published as GitHub Releases of this repository (see package.json "publish").
// The app checks quietly, downloads in the background, verifies the file against the release's checksum,
// then offers "Restart now" on a card; otherwise it installs the next time the app quits.
let updater = null, updateReady = '', manualCheck = false;
try { updater = require('electron-updater').autoUpdater; } catch (e) { updater = null; }
function checkUpdates(manual) { if (!updater) return; manualCheck = !!manual; updater.checkForUpdates().catch(() => { if (manual) infoCard('Couldn’t check for updates', 'Check your internet connection and try again from the tray menu.'); }); }
function installUpdate() { if (!updater || !updateReady) return; quitting = true; updater.quitAndInstall(false, true); }
function setupUpdates() {
  if (!updater || !app.isPackaged || process.env.SB_USER_DATA) return;
  updater.autoDownload = true; updater.autoInstallOnAppQuit = true; updater.allowPrerelease = false; updater.logger = null;
  updater.on('update-downloaded', info => {
    updateReady = String(info && info.version || ''); refreshTray();
    infoCard('Second Brain ' + updateReady + ' is ready', 'Click to restart and update now, or it installs by itself the next time the app quits.', true);
  });
  updater.on('update-not-available', () => { if (manualCheck) infoCard('You’re on the latest version', 'Second Brain ' + app.getVersion() + ' is up to date.'); manualCheck = false; });
  updater.on('error', () => { if (manualCheck) infoCard('Couldn’t check for updates', 'Check your internet connection and try again from the tray menu.'); manualCheck = false; });
  setTimeout(() => checkUpdates(false), 20e3); setInterval(() => checkUpdates(false), 6 * 3600e3);
}
function infoCard(title, body, update) { try { addCard({ id: 'c' + (++cardSeq), title, body, kind: 'info', at: Date.now(), url: 'home', join: '', copy: '', chat: false, sticky: !!update, sound: false, update: !!update }); } catch (e) { nativeToast({ title, body, url: 'home', sound: false, update: !!update }); } }

// Only the Second Brain page itself may ask for notifications.
const fromApp = e => isApp(e.senderFrame ? e.senderFrame.url : '');

// Reminders work like Notion Calendar's (ex-Cron):
//  - an upcoming MEETING (one with a conference link) gets the app's own compact banner at the top right
//    (notify.html): title, "in 1m · 8 – 9:30 AM", a "Join Zoom / Meet / Teams" button, an email-participants
//    button, a snooze menu and a small ×. It stays until acted on, plays a sound once, shows over full-screen
//    apps and through Do Not Disturb, and is skipped if the meeting was already joined.
//  - everything else (namaz, check-ins, personal to-dos, updates) uses the same banner with one action and a snooze menu.
//  - the tray shows the next meeting with a countdown and an agenda with Join; Ctrl+Shift+J joins the next meeting.
const CARD_W = 460;
let nwin = null, nReady = false; const nQueue = [], cards = new Map(), muted = {};
const SNOOZE_MS = { snooze1: 60e3, snooze5: 5 * 60e3, snooze10: 10 * 60e3, snooze15: 15 * 60e3, snooze30: 30 * 60e3, snooze60: 60 * 60e3 };
const joined = new Map(); // meeting id -> time it was joined (no pop-up again for that meeting)
const shownMeet = new Map(); // meeting id + phase -> start time it was shown for
let agenda = []; // next meetings from the page: {id,title,start,end,join}
const snoozeScale = process.env.SB_TEST_FAST ? 1 / 200 : 1; // test runs only: 10 minutes become 3 seconds
const endOfToday = () => { const d = new Date(); d.setHours(23, 59, 59, 999); return d.getTime(); };
function addCard(c) { cards.set(c.id, c); const w = cardWindow(); if (nReady) w.webContents.send('sbn:add', c); else nQueue.push(c); }
function cardWindow() {
  if (nwin && !nwin.isDestroyed()) return nwin;
  nReady = false;
  nwin = new BrowserWindow({
    width: CARD_W, height: 10, show: false, frame: false, transparent: true, alwaysOnTop: true, skipTaskbar: true, focusable: true,
    resizable: false, movable: false, minimizable: false, maximizable: false, fullscreenable: false, hasShadow: false, backgroundColor: '#00000000',
    webPreferences: { preload: path.join(__dirname, 'notify-preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false, backgroundThrottling: false },
  });
  nwin.removeMenu();
  nwin.setAlwaysOnTop(true, 'screen-saver');
  nwin.setVisibleOnAllWorkspaces(true, { visibleOnFullScreen: true });
  nwin.webContents.on('did-finish-load', () => { nReady = true; nwin.webContents.send('sbn:theme', appTheme); nQueue.splice(0).forEach(c => nwin.webContents.send('sbn:add', c)); });
  nwin.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  nwin.webContents.on('will-navigate', e => e.preventDefault());
  nwin.on('closed', () => { nwin = null; nReady = false; });
  nwin.loadFile(path.join(__dirname, 'notify.html'));
  return nwin;
}
ipcMain.on('sb:theme', (e, t) => {
  if (!fromApp(e)) return;
  appTheme = t === 'light' || t === 'dark' ? t : 'auto';
  try { if (win && !win.isDestroyed()) win.setTitleBarOverlay(barColors()); } catch (err) {}
  try { if (nwin && !nwin.isDestroyed() && nReady) nwin.webContents.send('sbn:theme', appTheme); } catch (err) {}
});
// Banners go on the monitor the mouse is on (the one being looked at), not wherever the app window happens to sit
// Where banners sit: bottom right (like Windows notifications) by default, or top right (like Notion Calendar) from the tray menu
const bannerPos = () => (readSettings().bannerPos === 'top' ? 'top' : 'bottom');
function setBannerPos(p) { saveSettings({ bannerPos: p === 'top' ? 'top' : 'bottom' }); refreshTray(); try { if (nwin && !nwin.isDestroyed() && nwin.isVisible()) placeCards(nwin.getBounds().height); } catch (e) {} }
// Which monitor banners go on: the second monitor by default (falls back to the main one when only one is connected),
// or the main monitor, or whichever the mouse is on; chosen from the tray menu and remembered.
const bannerScreen = () => { const v = readSettings().bannerScreen; return v === 'primary' || v === 'mouse' ? v : 'secondary'; };
function setBannerScreen(v) { saveSettings({ bannerScreen: v }); refreshTray(); try { if (nwin && !nwin.isDestroyed() && nwin.isVisible()) placeCards(nwin.getBounds().height); } catch (e) {} }
function bannerDisplay() {
  const primary = screen.getPrimaryDisplay(); const mode = bannerScreen();
  if (mode === 'mouse') { try { return screen.getDisplayNearestPoint(screen.getCursorScreenPoint()) || primary; } catch (e) { return primary; } }
  if (mode === 'secondary') { const others = screen.getAllDisplays().filter(d => d.id !== primary.id).sort((a, b) => a.bounds.x - b.bounds.x); return others[0] || primary; }
  return primary;
}
function placeCards(h) {
  const d = bannerDisplay();
  const a = d.workArea; const height = Math.max(1, Math.min(h, a.height - 32));
  const top = bannerPos() === 'top';
  nwin.setBounds({ x: a.x + a.width - CARD_W - 16, y: top ? a.y + 16 : a.y + a.height - height - 16, width: CARD_W, height });
}
ipcMain.on('sbn:size', (e, h) => {
  if (!nwin || nwin.isDestroyed() || e.sender !== nwin.webContents) return;
  h = Math.round(+h || 0);
  if (h <= 0) { nwin.hide(); cards.clear(); recCard = ''; return; }
  placeCards(h); if (!nwin.isVisible()) nwin.showInactive();
});
ipcMain.on('sbn:act', (e, o) => {
  if (!nwin || nwin.isDestroyed() || e.sender !== nwin.webContents || !o || typeof o !== 'object') return;
  const c = cards.get(String(o.id || '')); if (!c) return; cards.delete(c.id);
  if (o.act === 'open') { showWin(); if (c.url && win && !win.isDestroyed()) win.webContents.send('sb:goto', c.url); }
  else if (o.act === 'join') { if (c.mid) joined.set(c.mid, Date.now()); if (c.copy) clipboard.writeText(c.copy); if (c.join) openOutside(c.join, true); }
  else if (o.act === 'joinrecord') { if (c.mid) joined.set(c.mid, Date.now()); if (c.join) openOutside(c.join, true); notetakerCmd('start'); }
  else if (o.act === 'email') { if (c.emails && c.emails.length) openOutside('mailto:' + c.emails.join(',') + '?subject=' + encodeURIComponent('Running a few minutes late: ' + c.title), true); }
  else if (o.act === 'snoozestart') { const ms = Math.max(1000, (c.start || 0) - Date.now()); setTimeout(() => { try { if (!joined.has(c.mid)) addCard({ ...c, id: 'c' + (++cardSeq), snoozed: true }); } catch (e) {} }, Math.min(ms, 6 * 3600e3) * snoozeScale); }
  else if (SNOOZE_MS[o.act]) { setTimeout(() => { try { if (!c.mid || !joined.has(c.mid)) addCard({ ...c, id: 'c' + (++cardSeq), snoozed: true, sticky: true }); } catch (e) {} }, SNOOZE_MS[o.act] * snoozeScale); }
  else if (o.act === 'mute') { if (c.kind) muted[c.kind] = endOfToday(); }
  else if (o.act === 'muteRec1h') { recMuteUntil = Date.now() + 60 * 60e3; }
  else if (o.act === 'masjid' || o.act === 'home') { if (c.prayer && win && !win.isDestroyed()) win.webContents.send('sb:action', { type: 'pray', prayer: c.prayer, where: o.act, date: c.date || '' }); }
  else if (o.act === 'tdone') { if (c.tid && win && !win.isDestroyed()) win.webContents.send('sb:action', { type: 'tdone', tid: c.tid, date: c.date || '' }); }
  else if (o.act === 'update') { installUpdate(); }
  else if (o.act === 'record') { if (recCard === c.id) recCard = ''; notetakerCmd('start'); }
  if (c.id === recCard) recCard = ''; // dismissed / not now / evicted
  if (o.act === 'join' && !c.chat) joinedMeeting();
});
// Upcoming-meeting pop-up (the page sends it at the lead time it was set to; 1 to 10 minutes before, and optionally at start)
ipcMain.on('sb:meeting', (e, o) => {
  if (!fromApp(e) || !o || typeof o !== 'object') return;
  const mid = String(o.id || '').slice(0, 120); const start = +o.start || 0; if (!mid || !start) return;
  const phase = o.phase === 'start' ? 'start' : 'lead';
  const join = typeof o.join === 'string' && /^(https|zoommtg|msteams):\/\//.test(o.join) ? o.join : '';
  if (joined.has(mid)) return; // already joined this one
  const sk = mid + '|' + phase;
  if (shownMeet.get(sk) === start) return; // already shown for this phase & start time
  // if the lead card is still visible on screen, don't duplicate it at start
  if (phase === 'start' && [...cards.values()].some(x => x.mid === mid)) return;
  shownMeet.set(sk, start); if (shownMeet.size > 200) shownMeet.delete(shownMeet.keys().next().value);
  const c = { id: 'c' + (++cardSeq), mid, kind: 'meeting', title: String(o.title || 'Meeting').slice(0, 140), start, end: +o.end || 0, join, loc: String(o.loc || '').slice(0, 120),
    color: /^#[0-9a-fA-F]{6}$/.test(String(o.color || '')) ? String(o.color) : '', url: 'calendar', sound: o.sound !== false, sticky: true,
    emails: (Array.isArray(o.emails) ? o.emails : []).map(x => String(x || '').trim()).filter(x => /^[^\s@,]+@[^\s@,]+\.[^\s@,]+$/.test(x)).slice(0, 20) };
  try { addCard(c); } catch (err) { cards.delete(c.id); nativeToast({ title: c.title, body: 'Starts at ' + new Date(start).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }), url: 'calendar', join }); }
});
ipcMain.on('sb:preview-record', e => {
  if (!fromApp(e)) return;
  offerRecord('Preview', true);
});
// Agenda for the tray: next meetings with their links (the page refreshes it every few seconds)
ipcMain.on('sb:agenda', (e, list) => { if (!fromApp(e) || !Array.isArray(list)) return; agenda = list.filter(x => x && x.start && x.title).slice(0, 30); refreshTray(); });
const nextMeeting = () => { const now = Date.now(); return agenda.filter(x => (x.end || x.start + 3600e3) > now && x.start - now < 12 * 3600e3).sort((a, b) => a.start - b.start)[0] || null; };
const fmtIn = x => { const d = x.start - Date.now(); if (d > 0) return d < 60e3 ? 'in <1m' : d < 3600e3 ? 'in ' + Math.round(d / 60e3) + 'm' : 'in ' + Math.floor(d / 3600e3) + 'h ' + Math.round(d % 3600e3 / 60e3) + 'm'; const left = (x.end || x.start + 3600e3) - Date.now(); return left > 0 ? Math.max(1, Math.round(left / 60e3)) + 'm left' : 'ended'; };
const fmtAt = t => new Date(t).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
// Ctrl+Shift+J anywhere: join the meeting that is on now or starts within 10 minutes
const JOIN_SHORTCUT = 'CommandOrControl+Shift+J';
function joinNext() {
  const now = Date.now(); const m = agenda.filter(x => x.join && (x.end || x.start + 3600e3) > now && x.start - now < 10 * 60e3).sort((a, b) => a.start - b.start)[0];
  if (!m) { infoCard('No meeting to join right now', nextMeeting() ? 'Next: ' + nextMeeting().title + ' ' + fmtIn(nextMeeting()) : 'Nothing coming up in the next 12 hours.'); return; }
  joined.set(m.id, now); openOutside(m.join, true); joinedMeeting();
}
// Plain Windows notification (used for everything that is not an upcoming meeting)
function nativeToast(c) {
  try {
    const n = new Notification({ title: c.title, body: c.body || '', icon: ICON, silent: c.sound === false, timeoutType: c.sticky ? 'never' : 'default' });
    n.on('click', () => { if (c.chat && c.join) { if (c.copy) clipboard.writeText(c.copy); openOutside(c.join, true); return; } if (c.update) { installUpdate(); return; } showWin(); if (c.url && win && !win.isDestroyed()) win.webContents.send('sb:goto', c.url); });
    n.show();
    if (process.env.SB_TEST_LOG) console.log('TOAST ' + c.title + ' | ' + (c.body || '')); // test runs only
  } catch (e) {}
}
let cardSeq = 0;
ipcMain.on('sb:notify', (e, o) => {
  if (!fromApp(e) || !o || typeof o !== 'object') return;
  const c = {
    id: 'c' + (++cardSeq), title: String(o.title || 'Second Brain').slice(0, 120), body: String(o.body || '').slice(0, 300),
    kind: /^[a-z-]{1,20}$/.test(String(o.kind || '')) ? String(o.kind) : '', at: Number.isFinite(+o.at) && +o.at > 0 ? +o.at : Date.now(),
    url: /^#?[\w-]{1,40}$/.test(String(o.url || '')) ? String(o.url).replace(/^#/, '') : 'home',
    join: typeof o.join === 'string' && /^(https|zoommtg|msteams):\/\//.test(o.join) ? o.join : '',
    copy: typeof o.copy === 'string' ? o.copy.slice(0, 1000) : '', chat: !!o.chat, sticky: !!o.sticky, sound: o.sound !== false,
    prayer: /^[a-z]{3,10}$/.test(String(o.prayer || '')) ? String(o.prayer) : '',
    date: /^\d{4}-\d{2}-\d{2}$/.test(String(o.date || '')) ? String(o.date) : '',
    tid: /^[\w-]{1,80}$/.test(String(o.tid || '')) ? String(o.tid) : '',
  };
  if (c.kind && muted[c.kind] > Date.now() && c.kind !== 'test') return;
  try { addCard({ ...c, sticky: true }); } catch (err) { cards.delete(c.id); nativeToast(c); }
});
ipcMain.on('sb:show', e => { if (fromApp(e)) showWin(); });

// Tailored CVs: the page sends a finished CV; it is turned into a PDF here and saved straight into
// the folder he picked once (remembered in this app's settings file, never in the code).
const fs = require('fs');
const { dialog } = require('electron');
const settingsFile = () => path.join(app.getPath('userData'), 'desktop-settings.json');
const readSettings = () => { try { return JSON.parse(fs.readFileSync(settingsFile(), 'utf8')) || {}; } catch (e) { return {}; } };
const saveSettings = o => { try { fs.writeFileSync(settingsFile(), JSON.stringify({ ...readSettings(), ...o }, null, 1)); } catch (e) {} };
const cvDirNow = () => { const d = readSettings().cvDir; return d && fs.existsSync(d) ? d : ''; };
async function pickCvDir() {
  const r = await dialog.showOpenDialog(win, { title: 'Choose the folder for your tailored CVs', defaultPath: cvDirNow() || app.getPath('desktop'), buttonLabel: 'Save CVs here', properties: ['openDirectory', 'createDirectory'] });
  if (r.canceled || !r.filePaths[0]) return '';
  saveSettings({ cvDir: r.filePaths[0] }); return r.filePaths[0];
}
ipcMain.handle('sb:cvfolder', async (e, choose) => (!fromApp(e) ? '' : choose ? pickCvDir() : cvDirNow()));
ipcMain.handle('sb:savecv', async (e, o) => {
  if (!fromApp(e) || !o || typeof o.html !== 'string' || o.html.length > 2e6) return { error: 'Nothing to save.' };
  const name = String(o.name || 'CV').replace(/[\\/:*?"<>|\x00-\x1f]+/g, ' ').replace(/\s+/g, ' ').trim().replace(/[. ]+$/, '').slice(0, 120) || 'CV';
  const dir = cvDirNow() || await pickCvDir();
  if (!dir) return { cancelled: true };
  // a hidden window with scripts off: it only lays out the CV for the PDF
  const pdfWin = new BrowserWindow({ show: false, webPreferences: { javascript: false, sandbox: true, contextIsolation: true } });
  pdfWin.webContents.on('will-navigate', ev => ev.preventDefault());
  try {
    await pdfWin.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent(o.html));
    const pdf = await pdfWin.webContents.printToPDF({ pageSize: 'Letter', printBackground: true, preferCSSPageSize: true });
    const file = path.join(dir, name + '.pdf');
    fs.writeFileSync(file, pdf);
    return { path: file, dir };
  } catch (err) {
    return { error: err && err.code === 'EBUSY' ? 'That PDF is open in another program. Close it and save again.' : 'Couldn’t save the PDF: ' + String(err && err.message || err).slice(0, 200) };
  } finally { pdfWin.destroy(); }
});
// "Show in folder": only for files inside the CV folder
ipcMain.on('sb:showcv', (e, file) => {
  if (!fromApp(e)) return; const dir = cvDirNow(); if (!dir) return;
  const f = path.resolve(String(file || ''));
  if (f.startsWith(dir + path.sep) && fs.existsSync(f)) shell.showItemInFolder(f); else shell.openPath(dir);
});

// Google sign-in. Google blocks sign-in inside desktop apps, so:
// 1. open the Second Brain site in the normal browser with ?desk=PORT.NONCE
// 2. the person signs in there; the page posts the result to a one-time listener on 127.0.0.1:PORT
// 3. the listener checks the NONCE, passes the result to the app window and shuts down.
const http = require('http');
const crypto = require('crypto');
const DONE_HTML = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Signed in</title>
<body style="margin:0;min-height:100vh;display:grid;place-items:center;background:#0b0b0b;color:#eee;font:16px system-ui,sans-serif;text-align:center">
<div><h2 style="margin:0 0 8px">Google Calendar is connected</h2><p style="color:#999;margin:0">You can close this tab and go back to the Second Brain app.</p></div>`;
let pendingSignIn = null;
ipcMain.handle('sb:signin', (e, hint) => {
  if (!fromApp(e)) return null;
  if (pendingSignIn) pendingSignIn.cancel();
  return new Promise(resolve => {
    const nonce = crypto.randomBytes(24).toString('base64url');
    let done = false, timer = null;
    const srv = http.createServer((req, res) => {
      if (req.method !== 'POST' || req.url !== '/done') { res.writeHead(404); res.end(); return; }
      let body = '';
      req.on('data', c => { body += c; if (body.length > 65536) req.destroy(); });
      req.on('end', () => {
        const p = new URLSearchParams(body);
        if (p.get('nonce') !== nonce) { res.writeHead(403, { 'content-type': 'text/plain; charset=utf-8' }); res.end('This sign-in link has expired. Start again from the Second Brain app.'); return; }
        let d = null; try { d = JSON.parse(p.get('data') || ''); } catch (err) {}
        res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' }); res.end(DONE_HTML);
        showWin(); finish(d && typeof d === 'object' && d.token ? { token: d.token, exp: d.exp, scope: d.scope, rt: d.rt } : { error: 'nothing was received' });
      });
    });
    const finish = v => { if (done) return; done = true; clearTimeout(timer); try { srv.close(); } catch (err) {} pendingSignIn = null; resolve(v); };
    srv.on('error', () => finish({ error: 'couldn’t open the sign-in listener' }));
    srv.listen(0, '127.0.0.1', () => {
      const u = new URL(APP_URL);
      u.searchParams.set('desk', srv.address().port + '.' + nonce);
      if (hint) u.searchParams.set('hint', String(hint).slice(0, 200));
      if (process.env.SB_TEST_SIGNIN) console.log('SIGNIN_URL ' + u.href); else shell.openExternal(u.href);
    });
    timer = setTimeout(() => finish({ error: 'timeout' }), 10 * 60 * 1000);
    pendingSignIn = { cancel: () => finish({ error: 'cancelled' }) };
  });
});

// Notetaker from the command line / Stream Deck. The window is left alone (he may be in a call or a game):
// the page starts or stops the recording and answers, and a quiet notification says what happened.
// The page reports its state, kept in notetaker-state.json in the app's data folder for a Stream Deck key to read:
//   {"state":"idle"|"starting"|"recording"|"finishing","since":<recording start, ms>,"updated":<ms>}
let pageReady = false; // the Second Brain page has loaded and registered its handlers
const stateFile = () => path.join(app.getPath('userData'), 'notetaker-state.json');
let lastState = '';
function writeState(s) {
  const o = { state: ['starting', 'recording', 'finishing'].includes(s && s.state) ? s.state : 'idle', since: Math.max(0, Math.round(+(s && s.since) || 0)), updated: Date.now() };
  if (o.state === 'idle') o.since = 0;
  const key = o.state + ':' + o.since; if (key === lastState) return; lastState = key;
  try { const f = stateFile(), tmp = f + '.tmp'; fs.writeFileSync(tmp, JSON.stringify(o)); fs.renameSync(tmp, f); } catch (e) {} // whole file or nothing
}
ipcMain.on('sb:recstate', (e, o) => { if (fromApp(e)) writeState(o); });
let ntSeq = 0; const ntWaiting = new Map(); // command id -> what to do with the page's answer
ipcMain.on('sb:notetaker-done', (e, r) => {
  if (!fromApp(e) || !r || typeof r !== 'object') return;
  const id = String(r.id || ''); const done = ntWaiting.get(id); if (!done) return; ntWaiting.delete(id); done(r);
});
const quietToast = (title, body) => nativeToast({ title, body, url: 'notetaker', sound: false });
function notetakerCmd(cmd) {
  if (!win || win.isDestroyed() || !pageReady) { quietToast('Notetaker: the app isn’t ready', net.isOnline() ? 'Second Brain’s page hasn’t loaded yet. Try again in a moment.' : 'No internet connection, so Second Brain’s page couldn’t load.'); return; }
  const id = 'n' + (++ntSeq);
  const timer = setTimeout(() => { if (ntWaiting.delete(id)) quietToast('The notetaker didn’t answer', 'Open Second Brain and check the Notetaker page.'); }, 30e3);
  ntWaiting.set(id, r => {
    clearTimeout(timer);
    if (r.ok) quietToast(r.did === 'stop' ? 'Notetaker stopped, making notes…' : 'Notetaker started', r.did === 'stop' ? 'The notes appear in Second Brain in a moment.' : 'Recording your PC’s sound and your mic.');
    else { quietToast('The notetaker couldn’t ' + (cmd === 'stop' ? 'stop' : 'start'), String(r.reason || '').slice(0, 300)); if (r.open) goto(String(r.open)); }
  });
  // Chrome hands out the PC's sound only after a user gesture; an empty script run "as a user" counts as one.
  win.webContents.executeJavaScript('0', true).catch(() => {}).finally(() => { if (win && !win.isDestroyed()) win.webContents.send('sb:notetaker', { cmd, id }); });
}
// "Record this meeting?" pop-up (like Wispr Flow / Granola): when a call app starts using the mic OR webcam, or he joins
// a meeting from a banner / the tray / Calendar / Ctrl+Shift+J, a banner offers to start the notetaker with one click.
// How a call is spotted: Windows records, per app, when it last started and stopped using the mic and webcam
// (HKCU\...\CapabilityAccessManager\ConsentStore\microphone & \webcam).
// Watching both mic and webcam catches calls joined while muted. Using an explicit `offered` flag (instead of a one-shot
// poll counter) ensures a temporary reload/pageReady pause never permanently skips the prompt for the whole call.
const { execFile } = require('child_process');
const MIC_KEY = 'HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\CapabilityAccessManager\\ConsentStore\\microphone';
const CAM_KEY = 'HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\CapabilityAccessManager\\ConsentStore\\webcam';
const CALL_APPS = [ // [test on the registry key name, name to show]
  [/#(zoom|cpthost)\.exe$/i, 'Zoom'], [/ZoomVideoCommunications|ZoomWorkplace/i, 'Zoom'],
  [/#(ms-teams|teams)\.exe$/i, 'Teams'], [/^MSTeams_/i, 'Teams'], [/MicrosoftTeams/i, 'Teams'],
  [/#slack\.exe$/i, 'Slack'], [/^com\.tinyspeck\.slackdesktop_/i, 'Slack'],
  [/#(webex|CiscoCollabHost|atmgr)\.exe$/i, 'Webex'],
  [/#skype\.exe$/i, 'Skype'], [/#cliq\.exe$/i, 'Cliq'], [/#discord\.exe$/i, 'Discord'],
  [/WhatsApp/i, 'WhatsApp'], [/GoogleMeet/i, 'Google Meet'],
  [/#(chrome|chrome_proxy)\.exe$/i, 'Chrome'], [/#(msedge|msedge_proxy)\.exe$/i, 'Edge'],
  [/#(firefox|brave|opera|arc|vivaldi|zen|dia|comet)\.exe$/i, 'your browser'],
];
const callApp = key => { const n = key.split('\\').pop(); for (const [re, name] of CALL_APPS) if (re.test(n)) return name; return ''; };
const askRecord = () => readSettings().askRecord !== false; // on unless turned off in the tray menu
const recording = () => /^(starting|recording|finishing):/.test(lastState);
const ftMs = h => { try { const v = BigInt(h); return v ? Number(v / 10000n) - 11644473600000 : 0; } catch (e) { return 0; } }; // Windows FILETIME → ms
let micSeen = null; // sensor+registry key -> start time of the session last seen
const micLive = new Map(); // sensor+registry key -> {start, polls, offered, app, kind}
const askedFor = new Map(); // app name -> when the pop-up was last shown for it
let recMuteUntil = 0; // "Don't ask for 1h" mute timestamp
let lastOfferedMid = ''; // allow prompting immediately when a new calendar meeting starts
let recCard = '', recCardApp = '';
function parseDeviceReg(out, kind) {
  const m = new Map(); let k = '';
  for (const line of String(out).split(/\r?\n/)) {
    if (/^HKEY_/.test(line)) { k = kind + '|' + line.trim(); continue; }
    const v = /^\s+LastUsedTime(Start|Stop)\s+REG_QWORD\s+(0x[0-9a-f]+)/i.exec(line); if (!v || !k) continue;
    const o = m.get(k) || { start: 0, stop: 0, kind }; o[v[1].toLowerCase()] = ftMs(v[2]); m.set(k, o);
  }
  return m;
}
function queryReg(regKey, kind) {
  return new Promise(res => execFile('reg', ['query', regKey, '/s'], { windowsHide: true, maxBuffer: 8 << 20, timeout: 8000 }, (err, out) => res(err || !out ? new Map() : parseDeviceReg(out, kind))));
}
async function readMic() {
  if (process.env.SB_TEST_MICFILE) { try { return parseDeviceReg(fs.readFileSync(process.env.SB_TEST_MICFILE, 'utf8'), 'mic'); } catch (e) { return null; } } // test runs only
  const [mic, cam] = await Promise.all([queryReg(MIC_KEY, 'mic'), queryReg(CAM_KEY, 'cam')]);
  if (!mic.size && !cam.size) return null;
  const all = new Map(mic); cam.forEach((v, k) => all.set(k, v));
  return all;
}
// The meeting on now (or starting in the next 10 minutes) from the calendar, for the banner's title
const meetingNow = () => { const now = Date.now(); return agenda.filter(x => x.start - now < 10 * 60e3 && (x.end || x.start + 3600e3) > now).sort((a, b) => Math.abs(a.start - now) - Math.abs(b.start - now))[0] || null; };
function offerRecord(appName, force, sensor) {
  if (recCard && !cards.has(recCard)) recCard = ''; // recover if a card was evicted/closed
  if (!force) {
    if (!askRecord() || recording() || recCard || !pageReady) return false;
    if (Date.now() < recMuteUntil) return false;
  }
  const m = meetingNow();
  const newMeeting = !!(m && m.id && m.id !== lastOfferedMid);
  const cdKey = appName || 'join';
  const last = askedFor.get(cdKey) || 0;
  // 5-min cooldown per app (bypassed if a new calendar meeting started or previewing)
  if (!force && !newMeeting && Date.now() - last < 5 * 60e3) return false;
  if (!force) { askedFor.set(cdKey, Date.now()); if (m && m.id) lastOfferedMid = m.id; }
  const via = sensor === 'cam' ? 'camera' : 'mic';
  const sub = force ? 'Preview · Chrome is using your mic · Start recording?'
    : (appName ? `${appName} is using your ${via}` : 'You joined a meeting') + (m ? ' · Start recording?' : '');
  const c = { id: 'c' + (++cardSeq), kind: 'record', title: m && !force ? m.title.slice(0, 140) : 'Record this meeting?', body: sub,
    at: Date.now(), url: 'notetaker', sticky: true, sound: true };
  recCard = c.id; recCardApp = appName;
  try { addCard(c); } catch (e) { cards.delete(c.id); recCard = ''; return false; }
  if (process.env.SB_TEST_LOG) console.log('RECORD-ASK ' + c.title + ' | ' + c.body); // test runs only
  return true;
}
function dropRecCard() { if (!recCard) return; const id = recCard; recCard = ''; cards.delete(id); try { if (nwin && !nwin.isDestroyed() && nReady) nwin.webContents.send('sbn:remove', id); } catch (e) {} }
async function pollMic() {
  const m = await readMic(); if (!m) return;
  const first = !micSeen; if (first) micSeen = new Map();
  const now = Date.now();
  for (const [k, o] of m) {
    const rawKey = k.slice(k.indexOf('|') + 1);
    const name = callApp(rawKey); const was = micSeen.get(k); micSeen.set(k, o.start);
    if (!name) continue;
    const inUse = o.stop === 0 && o.start > 0 && now - o.start < 12 * 3600e3;
    if (!inUse) {
      if (micLive.delete(k) && recCard && recCardApp === name && ![...micLive.values()].some(x => x.app === name)) dropRecCard();
      continue;
    }
    const fresh = first ? now - o.start < 10 * 60e3 : was !== o.start;
    const live = micLive.get(k);
    if (!live) { if (fresh) micLive.set(k, { start: o.start, polls: 1, offered: false, app: name, kind: o.kind }); continue; }
    if (live.start !== o.start) { live.start = o.start; live.polls = 1; live.offered = false; continue; }
    live.polls++;
    if (live.polls >= 2 && !live.offered) {
      if (offerRecord(name, false, o.kind)) live.offered = true;
    }
  }
}
// Joined from a banner, the tray, Calendar/Home link or Ctrl+Shift+J: ask after 12 seconds unless mic/cam already did (or he's recording)
function joinedMeeting() { setTimeout(() => offerRecord('', false, ''), 12e3 * snoozeScale); }
let pendingCli = null; // commands given before the page was up
function runCli(c, cold) {
  if (!c || (!c.notetaker && !c.goto)) return;
  if (!pageReady) { if (cold) { pendingCli = c; return; } if (c.goto) { pendingCli = { goto: c.goto }; showWin(); } if (c.notetaker) notetakerCmd(c.notetaker); return; }
  if (c.goto) goto(c.goto);
  if (c.notetaker) notetakerCmd(c.notetaker);
}

// Opening the app again shows the window, except when Windows starts it from an old notification
// in the notification centre (it passes -Embedding or a ToastActivated flag): that stays in the background.
// With --notetaker or --goto it runs that command instead (see cliOf above).
app.on('second-instance', (e, argv) => {
  const c = cliOf(argv); if (c.notetaker || c.goto) { runCli(c, false); return; }
  if (!argv.some(x => /^-Embedding$|toastactivated|AppNotificationActivated/i.test(x))) showWin();
});
app.on('before-quit', () => { quitting = true; });
app.on('will-quit', () => { try { globalShortcut.unregisterAll(); } catch (e) {} writeState({ state: 'idle' }); });
app.on('window-all-closed', e => { /* stay in the tray */ });

app.whenReady().then(() => {
  // First run: start with Windows (hidden in the tray). The tray menu can turn this off.
  const flag = path.join(app.getPath('userData'), 'first-run-done');
  const fs = require('fs');
  if (!fs.existsSync(flag) && app.isPackaged) { app.setLoginItemSettings({ openAtLogin: true, args: ['--hidden'] }); try { fs.writeFileSync(flag, '1'); } catch (e) {} }

  const ses = session.defaultSession;
  // Microphone, notifications and clipboard for the app; nothing for other sites.
  const OK = new Set(['media', 'notifications', 'clipboard-read', 'clipboard-sanitized-write', 'display-capture', 'fullscreen']);
  ses.setPermissionRequestHandler((wc, perm, cb, d) => cb(OK.has(perm) && isApp(d.requestingUrl || wc.getURL())));
  // Electron passes the origin with a trailing slash ("https://x.io/"), so compare it as a URL.
  // Without this the page can't list the PC's microphones (it only ever sees the default one).
  const sameOrigin = o => { try { return new URL(o).origin === APP_ORIGIN; } catch (e) { return false; } };
  ses.setPermissionCheckHandler((wc, perm, origin) => OK.has(perm) && sameOrigin(origin));
  // The notetaker asks to "share the screen": answer it straight away with the PC's sound (no picker).
  ses.setDisplayMediaRequestHandler((req, cb) => {
    if (!isApp(req.frame ? req.frame.url : '')) { cb({}); return; }
    desktopCapturer.getSources({ types: ['screen'] }).then(s => cb(s[0] ? { video: s[0], audio: 'loopback' } : {})).catch(() => cb({}));
  });

  writeState({ state: 'idle' }); // nothing is recording when the app starts
  createWindow();
  createTray();
  runCli(cli, true); // --notetaker / --goto given at start: runs once the page is up
  try { if (!globalShortcut.register(SHORTCUT, toggleWin)) console.warn('Second Brain: the shortcut ' + SHORTCUT + ' is taken by another program.'); } catch (e) {}
  try { if (!globalShortcut.register(JOIN_SHORTCUT, joinNext)) console.warn('Second Brain: the shortcut ' + JOIN_SHORTCUT + ' is taken by another program.'); } catch (e) {}
  setupUpdates();
  if (process.platform === 'win32') { setTimeout(pollMic, 5000); setInterval(pollMic, 3000 * (process.env.SB_TEST_FAST ? 0.5 : 1)); } // spot calls starting (see offerRecord)
  if (process.env.SB_TEST_GOTO) setTimeout(() => goto(process.env.SB_TEST_GOTO), 4000); // test runs only
});
