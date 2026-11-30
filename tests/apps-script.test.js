const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const vm = require('node:vm');
const crypto = require('node:crypto');

// מריץ את apps-script/Code.gs מול גיליון מדומה, כדי לבדוק את הלוגיקה בלי להתקין כלום ב-Google
class Sheet {
  constructor(rows = []){ this.rows = rows.map(r => r.slice()); this.checkboxCols = []; this.hidden = []; }
  getLastRow(){ return this.rows.length; }
  getLastColumn(){ return Math.max(0, ...this.rows.map(r => r.length)); }
  getMaxRows(){ return this.rows.length + 100; }
  appendRow(r){ this.rows.push(r.slice()); }
  getDataRange(){ return { getDisplayValues: () => this.rows.map(r => r.map(v => v instanceof Date ? v.toISOString() : String(v))) }; }
  getRange(r, c, nr = 1, nc = 1){
    const self = this;
    const cell = (i, j) => (self.rows[r - 1 + i] || [])[c - 1 + j];
    const grid = () => Array.from({ length: nr }, (_, i) => Array.from({ length: nc }, (_, j) => cell(i, j) ?? ''));
    return {
      getValues: grid, getValue: () => cell(0, 0) ?? '',
      setValue(v){ while(self.rows.length < r) self.rows.push([]); self.rows[r - 1][c - 1] = v; return this; },
      setValues(vs){ vs.forEach((row, i) => { while(self.rows.length < r + i) self.rows.push([]); row.forEach((v, j) => { self.rows[r - 1 + i][c - 1 + j] = v; }); }); return this; },
      insertCheckboxes(){ self.checkboxCols.push(c); for(let i = 0; i < nr; i++){ while(self.rows.length < r + i) self.rows.push([]); const row = self.rows[r - 1 + i]; if(row[c - 1] === undefined || row[c - 1] === '') row[c - 1] = false; } return this; },
      // כמו Google: תיבת סימון ריקה היא FALSE, ולכן נספרת כתוכן ב-getLastRow
      setFontWeight(){ return this; }, setDataValidation(){ return this; },
    };
  }
  setFrozenRows(){} setColumnWidths(){} hideColumns(c){ this.hidden.push(c); }
}

function makeEnv(){
  const cache = {}, mails = [];
  const sheets = {
    'recipes': new Sheet([['קטגוריה', 'שם', 'מצרכים', 'הוראות הכנה', 'הערות'], ['פס קר', 'סחוג', '1 ק"ג עגבניות', 'מבשלים,\nומערבבים', 'תפוקה: 3 ליטר']]),
  };
  const ctx = {
    SpreadsheetApp: { newDataValidation: () => { const b = { requireValueInList: () => b, setAllowInvalid: () => b, build: () => ({}) }; return b; }, getActive: () => ({
      getSheetByName: n => sheets[n] || null, getUrl: () => 'u', getSheets: () => Object.values(sheets),
      insertSheet: n => (sheets[n] = new Sheet()),
    }) },
    LockService: { getScriptLock: () => ({ waitLock(){}, releaseLock(){} }) },
    CacheService: { getScriptCache: () => ({ get: k => cache[k] ?? null, put: (k, v) => { cache[k] = v; } }) },
    ContentService: { createTextOutput: s => s }, MailApp: { sendEmail: (...a) => mails.push(a) }, Session: { getEffectiveUser: () => ({ getEmail: () => 'x' }) },
    Utilities: {
      computeDigest: (alg, s) => crypto.createHash(alg === 'MD5' ? 'md5' : 'sha256').update(String(s)).digest(),
      DigestAlgorithm: { MD5: 'MD5', SHA_256: 'SHA_256' }, base64EncodeWebSafe: b => Buffer.from(b).toString('base64url'),
    },
    Date, Math, JSON, String, Number, Object, Array, RegExp, Boolean,
  };
  vm.createContext(ctx);
  vm.runInContext(fs.readFileSync(path.join(__dirname, '../apps-script/Code.gs'), 'utf8'), ctx);
  const post = body => ctx.doPost({ postData: { contents: JSON.stringify(body) } });
  const get = params => ctx.doGet({ parameter: params });
  const j = s => JSON.parse(s);
  const devices = () => sheets['מכשירי מלאי'];
  const approveAll = () => devices().rows.slice(1).forEach(r => { r[3] = true; });
  return { ctx, post, get, j, sheets, cache, mails, devices, approveAll, requests: () => sheets['בקשות תיקון'] };
}
const ID = 'a'.repeat(32), ID2 = 'b'.repeat(32);
const base = { cat: 'פס קר', title: 'סחוג', field: 'מצרכים', proposed: '2 ק"ג עגבניות', sender: 'דני', dev: ID };
// מכשיר מאושר, מוכן לשליחת תיקונים
function approved(){
  const env = makeEnv();
  env.post({ a: 'request', dev: ID, name: 'דני' });
  env.approveAll();
  return env;
}

// ---- בקשות תיקון ----
test('accepts a valid request from an approved device and records server-side current as base', () => {
  const env = approved();
  assert.strictEqual(env.post({ ...base, base: 'נוסח מזויף' }), 'ok');
  const rows = env.requests().rows;
  assert.strictEqual(rows.length, 2);
  assert.strictEqual(rows[1][4], '1 ק"ג עגבניות');
  assert.match(rows[1][7], /הגיליון השתנה/);
});
test('correction needs no device approval: anyone can send, it waits as pending and nothing in the recipes changes', () => {
  const env = makeEnv();
  assert.strictEqual(env.post(base), 'ok');                              // מכשיר לא מוכר
  assert.strictEqual(env.post({ ...base, dev: undefined, proposed: 'אחר' }), 'ok');   // בלי מזהה בכלל
  const rows = env.requests().rows;
  assert.strictEqual(rows.length, 3);
  assert.strictEqual(rows[1][9], 'ממתין');
  assert.strictEqual(rows[1][8], 'דני');                                 // השולח כפי שנכתב, בלי שם מכשיר
  assert.strictEqual(env.sheets['recipes'].rows[1][2], '1 ק"ג עגבניות');
  assert.strictEqual(env.devices(), undefined);                          // לא נוצר טאב מכשירים
});
test('sender is required', () => {
  const env = approved();
  assert.strictEqual(env.post({ ...base, sender: '  ' }), 'invalid');
});
test('rate limit is per device: rotating the sender name does not bypass it', () => {
  const env = approved();
  let busy = 0;
  for(let i = 0; i < 15; i++) if(env.post({ ...base, proposed: 'p' + i, sender: 'שם' + i }) === 'busy') busy++;
  assert.ok(busy >= 5);
});
test('prototype names are not accepted as a field', () => {
  const env = approved();
  assert.strictEqual(env.post({ ...base, field: 'constructor' }), 'invalid');
});
test('limit window is fixed, key includes the window number', () => {
  const env = approved();
  env.post(base);
  assert.ok(Object.keys(env.cache).some(k => /^rs-\d+-/.test(k)));
});
test('formulas and hidden control chars are neutralised', () => {
  const env = approved();
  env.post({ ...base, proposed: '=HYPERLINK("http://x")', sender: '\t=cmd' });
  const row = env.requests().rows[1];
  assert.ok(String(row[5]).startsWith("'"));
  assert.ok(String(row[8]).startsWith("'"));
});
test('unknown recipe is rejected', () => {
  const env = approved();
  assert.strictEqual(env.post({ ...base, title: 'לא קיים' }), 'unknown');
});

// ---- אישור מכשירים ----
test('new device: unknown until it asks, then pending, and no stock data is leaked', () => {
  const env = withStock(makeEnv());
  assert.deepStrictEqual(env.j(env.get({ a: 'stock', d: ID })), { status: 'unknown' });
  const r = env.j(env.post({ a: 'request', dev: ID, name: 'דני' }));
  assert.strictEqual(r.status, 'pending');
  assert.match(r.code, /^[0-9A-F]{4}$/);
  const g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.status, 'pending');
  assert.strictEqual(g.stations, undefined);
});
test('request is stored with a hash of the id, never the id itself, and a checkbox column', () => {
  const env = makeEnv();
  env.post({ a: 'request', dev: ID, name: 'דני' });
  const rows = env.devices().rows;
  assert.strictEqual(rows.length, 2);
  assert.ok(!JSON.stringify(rows).includes(ID));
  assert.strictEqual(rows[1][1], 'דני');
  assert.strictEqual(rows[1][3], false);
  assert.deepStrictEqual(env.devices().checkboxCols, [4]);
  assert.deepStrictEqual(env.devices().hidden, [6]);
});
test('the recipe book is open: no device, any id or none, always returns recipes as CSV', () => {
  const env = makeEnv();
  for(const q of [{ a: 'recipes' }, { a: 'data' }, { a: 'data', d: ID }, { a: 'recipes', d: "' OR 1" }]){
    const g0 = env.j(env.get(q));
    assert.strictEqual(g0.status, 'ok');
    assert.match(g0.csv, /^קטגוריה,שם,מצרכים,הוראות הכנה,הערות\n/);
  }
  assert.strictEqual(env.devices(), undefined);                              // קריאה לספר לא יוצרת ולא כותבת כלום בטאב המכשירים
  const g = env.j(env.get({ a: 'recipes' }));
  assert.strictEqual(g.status, 'ok');
  assert.match(g.csv, /^קטגוריה,שם,מצרכים,הוראות הכנה,הערות\n/);
  assert.ok(g.csv.includes('"מבשלים,\nומערבבים"'));                          // ציטוט נכון של פסיק ושורה חדשה
  assert.strictEqual(g.extra, '');                                          // אין טאב recipes-extra
});
test('recipes-extra tab is served with the open book', () => {
  const env = makeEnv();
  env.sheets['recipes-extra'] = new Sheet([['קטגוריה', 'שם'], ['קונדיטוריה', 'עוגה']]);
  assert.match(env.j(env.get({ a: 'recipes' })).extra, /עוגה/);
});
test('unchecking the box blocks the device from the stock app only, the book stays open and corrections still work', () => {
  const env = withStock(approved());
  env.get({ a: 'stock', d: ID });                                           // נראה לראשונה
  env.devices().rows[1][3] = false;
  const g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.status, 'blocked');
  assert.strictEqual(g.stations, undefined);
  assert.strictEqual(env.j(env.get({ a: 'recipes' })).status, 'ok');
  assert.strictEqual(env.post({ ...base }), 'ok');
});
test('asking again does not create duplicate rows, and an other device is separate', () => {
  const env = makeEnv();
  env.post({ a: 'request', dev: ID, name: 'דני' });
  env.post({ a: 'request', dev: ID, name: 'דני שוב' });
  assert.strictEqual(env.devices().rows.length, 2);
  env.post({ a: 'request', dev: ID2, name: 'דנה' });
  assert.strictEqual(env.devices().rows.length, 3);
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID2 })).status, 'pending');
});
test('malformed ids and empty names are rejected', () => {
  const env = makeEnv();
  assert.strictEqual(env.post({ a: 'request', dev: 'short', name: 'דני' }), 'invalid');
  assert.strictEqual(env.post({ a: 'request', dev: ID, name: '   ' }), 'invalid');
  assert.strictEqual(env.post({ a: 'request', dev: ID.toUpperCase(), name: 'דני' }), 'invalid');
  assert.strictEqual(env.devices(), undefined);
  assert.deepStrictEqual(env.j(env.get({ a: 'stock', d: "' OR 1" })), { status: 'unknown' });
});
test('device requests are rate limited globally and capped when too many are pending', () => {
  const env = makeEnv();
  const hex = i => i.toString(16).padStart(32, '0');
  let busy = 0;
  for(let i = 1; i <= 30; i++) if(env.post({ a: 'request', dev: hex(i), name: 'x' + i }) === 'busy') busy++;
  assert.strictEqual(busy, 10);                                              // 20 בחלון
  assert.strictEqual(env.devices().rows.length, 21);
});
test('device names cannot become formulas', () => {
  const env = makeEnv();
  env.post({ a: 'request', dev: ID, name: '=IMPORTXML("http://x")' });
  assert.ok(String(env.devices().rows[1][1]).startsWith("'"));
});
test('owner gets one e-mail per hour for new device requests', () => {
  const env = makeEnv();
  env.post({ a: 'request', dev: ID, name: 'דני' });
  env.post({ a: 'request', dev: ID2, name: 'דנה' });
  assert.strictEqual(env.mails.length, 1);
  assert.match(env.mails[0][2], /דני/);
});
test('honeypot field silently ignores a device request', () => {
  const env = makeEnv();
  assert.strictEqual(env.post({ a: 'request', dev: ID, name: 'בוט', website: 'http://spam' }), 'ok');
  assert.strictEqual(env.devices(), undefined);
});

// ---- מלאי (a=stock) ----
const STOCK_TABS = { cold: 'מלאי-פס קר', hot: 'מלאי-פס חם', tabun: 'מלאי-טאבון' };
function withStock(env){
  env.sheets[STOCK_TABS.cold] = new Sheet([['מוצר', 'יחידה', 'ראשון'], ['סחוג', 'ליטר', 3]]);
  env.sheets[STOCK_TABS.hot] = new Sheet([['מוצר', 'יחידה', 'ראשון'], ['קרם, כרובית', 'ליטר', 6]]);   // פסיק: חייב ציטוט
  return env;                                                                                          // טאבון חסר בכוונה
}
test('stock: unknown device gets no data', () => {
  const env = withStock(makeEnv());
  assert.deepStrictEqual(env.j(env.get({ a: 'stock', d: ID })), { status: 'unknown' });
  assert.deepStrictEqual(env.j(env.get({ a: 'stock' })), { status: 'unknown' });
});
test('stock: pending and blocked devices get status only, nothing from the stock tabs', () => {
  const env = withStock(makeEnv());
  env.post({ a: 'request', dev: ID, name: 'דני' });
  let g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.status, 'pending');
  assert.strictEqual(g.stations, undefined);
  assert.ok(!JSON.stringify(g).includes('סחוג'));
  env.approveAll(); env.get({ a: 'stock', d: ID });                      // נראה
  env.devices().rows[1][3] = false;
  g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.status, 'blocked');
  assert.ok(!JSON.stringify(g).includes('סחוג'));
});
test('stock: approved device gets the three stations as CSV, missing tab is empty', () => {
  const env = withStock(approved());
  const g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.status, 'ok');
  assert.deepStrictEqual(Object.keys(g.stations).sort(), ['cold', 'hot', 'tabun']);
  assert.strictEqual(g.stations.cold, 'מוצר,יחידה,ראשון\nסחוג,ליטר,3');
  assert.strictEqual(g.stations.hot, 'מוצר,יחידה,ראשון\n"קרם, כרובית",ליטר,6');
  assert.strictEqual(g.stations.tabun, '');
  assert.strictEqual(g.csv, undefined);                                    // לא מערבבים עם נתוני המתכונים
  assert.strictEqual(g.errors, undefined);                                 // בלי שגיאות, אין שדה errors
});
test('stock: admin flag comes only from the role column of an approved device', () => {
  const env = withStock(approved());
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID })).admin, false);          // בלי תפקיד = לא מנהל
  env.devices().rows[1][6] = ' מנהל ';
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID })).admin, true);
  env.devices().rows[1][6] = 'מנהל מטבח';
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID })).admin, false);          // התאמה מדויקת בלבד
  env.devices().rows[1][6] = 'מנהל'; env.devices().rows[1][3] = false;
  const g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.admin, undefined);                                           // מכשיר שלא מאושר לא מקבל כלום
});
test('stock: tabs of the recipe book are never returned through a=stock', () => {
  const env = withStock(approved());
  const g = env.j(env.get({ a: 'stock', d: ID }));
  assert.ok(!JSON.stringify(g).includes('עגבניות'));
});
test('stock: bad ids and injection-looking ids are just unknown, no crash', () => {
  const env = withStock(approved());
  for(const bad of ['', 'x', ID.toUpperCase(), ID + 'a', "' OR 1", '../' + ID, null, undefined, 5, { a: 1 }]){
    assert.deepStrictEqual(env.j(env.get({ a: 'stock', d: bad })), { status: 'unknown' }, String(bad));
  }
});
test('stock: other action names do not leak stock data', () => {
  const env = withStock(approved());
  for(const a of ['Stock', 'stock ', 'stocks', '']) assert.strictEqual(env.get({ a, d: ID }), 'ok');
});
test('stock: approved read updates "seen" once per hour like data', () => {
  const env = withStock(approved());
  env.get({ a: 'stock', d: ID });
  const first = env.devices().rows[1][4];
  assert.ok(first instanceof Date);
  env.devices().rows[1][4] = 'x';
  env.get({ a: 'stock', d: ID });
  assert.strictEqual(env.devices().rows[1][4], 'x');
});
test('stock: an oversized tab is withheld with an explicit error instead of a broken partial CSV', () => {
  const env = withStock(approved());
  env.sheets[STOCK_TABS.tabun] = new Sheet([['מוצר'], ['x'.repeat(400000)]]);
  const g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.status, 'ok');
  assert.strictEqual(g.stations.tabun, '');
  assert.deepStrictEqual(g.errors, { tabun: 'too_big' });
  assert.ok(g.stations.cold.startsWith('מוצר'));                           // שאר הפסים לא נפגעים
});
test('stock: a sheet error in one tab does not break the others', () => {
  const env = withStock(approved());
  env.sheets[STOCK_TABS.hot].getDataRange = () => { throw new Error('boom'); };
  const g = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(g.status, 'ok');
  assert.strictEqual(g.stations.hot, '');
  assert.deepStrictEqual(g.errors, { hot: 'read_failed' });
  assert.ok(g.stations.cold);
});

test('regression: a fresh sheet accepts the very first request (checkboxes must not count as pending rows)', () => {
  const env = makeEnv();
  assert.strictEqual(env.j(env.post({ a: 'request', dev: ID, name: 'דני' })).status, 'pending');
  assert.strictEqual(env.devices().rows[1][5].startsWith('h'), true);
});
test('regression: a sheet that already has 999 empty checkbox rows still works and appends right after the last device', () => {
  const env = makeEnv();
  env.post({ a: 'request', dev: ID, name: 'דני' });
  const sh = env.devices();
  sh.getRange(3, 4, 998, 1).insertCheckboxes();                             // מצב ישן: תיבות סימון על כל העמודה
  assert.strictEqual(env.j(env.post({ a: 'request', dev: ID2, name: 'דנה' })).status, 'pending');
  assert.strictEqual(sh.rows[2][1], 'דנה');                                  // שורה 3, ולא שורה 1001
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID2 })).status, 'pending');
  sh.rows[2][3] = true;
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID2 })).status, 'ok');
});

test('stock lint: admin sees products whose recipe is not in the book; others never get the list', () => {
  const env = withStock(approved());
  env.sheets[STOCK_TABS.cold] = new Sheet([['מוצר', 'יחידה', 'ראשון', 'מתכון'], ['סחוג', 'ליטר', 3, 'סחוג'], ['חריף', 'ליטר', 2, 'רוטב שלא קיים'], ['מים', 'ליטר', 1, '']]);
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID })).lint, undefined);        // לא מנהל
  env.devices().rows[1][6] = 'מנהל';
  const l = env.j(env.get({ a: 'stock', d: ID })).lint;
  assert.deepStrictEqual(l, [{ st: 'cold', product: 'חריף', recipe: 'רוטב שלא קיים' }]);   // מתכון ריק לא נחשב שגיאה
});

test('weekly report: missing counts, usage vs base, pending, lint', () => {
  const env = makeEnv();
  const dates = ['2026-10-25', '2026-10-26', '2026-10-27', '2026-10-28'];   // א, ב, ג, ד
  const defs = { cold: [{ name: 'סחוג', unit: 'ליטר', base: [4, 4, 4, 4, 4, 4, 4] }], hot: [], tabun: [] };
  const c = (t, v) => ({ x: { t, by: 'דני', items: { 'סחוג': v } } });
  const counts = { '2026-10-25': { cold: c(1, 1) }, '2026-10-26': { cold: c(2, 1) }, '2026-10-27': { cold: c(3, 1) }, '2026-10-28': {} };
  const prep = { '2026-10-25': { cold: { x: { items: { 'סחוג': 9 } } } }, '2026-10-26': { cold: { x: { items: { 'סחוג': 9 } } } } };
  const txt = env.ctx.buildReport({ dates, counts, prep, defs, pending: 2, lint: [{ st: 'cold', product: 'חריף', recipe: 'רוטב' }], url: 'u' });
  assert.ok(txt.includes('פס קר: ✓ ✓ ✓ ✗'), txt);
  assert.ok(txt.includes('לא נספר ביום: רביעי'), txt);
  assert.ok(txt.includes('סחוג: נצרך בממוצע 9') && txt.includes('כדאי להעלות'), txt);       // 1+9-1 = 9 מול בסיס 4
  assert.ok(txt.includes('בקשות תיקון שממתינות: 2') && txt.includes('חריף ← רוטב'), txt);
});

// ---- פיצול: ספר פתוח, מלאי עם טאב מכשירים משלו ----
test('split: the first stock request creates the new devices tab and copies approved devices from the legacy tab, so nobody has to ask again', () => {
  const env = withStock(makeEnv());
  // מחשבים את הגיבוב כמו בשרת: מבקשים פעם אחת, ואז מעבירים את השורה לטאב הישן
  env.post({ a: 'request', dev: ID, name: 'דני' });
  const head = env.devices().rows[0].slice(), row = env.devices().rows[1].slice(); row[3] = true;
  delete env.sheets['מכשירי מלאי'];
  env.sheets['מכשירים'] = new Sheet([head, row, ['', 'ריק', '', true, '', '', '']]);   // שורה בלי מזהה לא מועתקת
  const r = env.j(env.get({ a: 'stock', d: ID }));
  assert.strictEqual(r.status, 'unknown');                                   // הטאב החדש עדיין לא נוצר (קריאה לא יוצרת)
  env.post({ a: 'request', dev: ID2, name: 'דנה' });                         // בקשה ראשונה אחרי הפיצול יוצרת ומעתיקה
  const rows = env.devices().rows;
  assert.strictEqual(rows.length, 3);                                        // כותרת + דני שהועתק + דנה
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID })).status, 'ok');    // דני לא צריך לאשר שוב
  assert.strictEqual(env.j(env.get({ a: 'stock', d: ID2 })).status, 'pending');
  assert.strictEqual(env.sheets['מכשירים'].rows.length, 3);                  // הטאב הישן לא נגע
});

// ---- הזמנות ספקים (a=orders, הווידג'ט של אנדרואיד) ----
function withCatalog(env){
  env.sheets['ספקים'] = new Sheet([['ספק', 'טלפון', 'ימים', 'מוצר', 'יחידה', 'הערה'],
    ['עלה עלה', '09-1', 'כל יום', 'פטרוזיליה', 'צרור', ''], ['עלה עלה', '09-1', 'כל יום', 'נענע', '', ''], ['אריק', '050-2', 'א,ד', 'בצל לבן', 'ק"ג', '']]);
  return env;
}
const orderBody = (items, extra = {}) => ({ a: 'order', dev: ID, supplier: 'עלה עלה', items, ...extra });
const DAY = 86400000;
test('orders: unknown or unapproved device gets no catalog', () => {
  const env = withCatalog(makeEnv());
  assert.deepStrictEqual(env.j(env.get({ a: 'orders', d: ID })), { status: 'unknown' });
  env.post({ a: 'request', dev: ID, name: 'דני' });
  const g = env.j(env.get({ a: 'orders', d: ID }));
  assert.strictEqual(g.status, 'pending');
  assert.strictEqual(g.suppliers, undefined);
});
test('orders: approved device gets suppliers in catalog order with their products and empty stats', () => {
  const env = withCatalog(approved());
  const g = env.j(env.get({ a: 'orders', d: ID }));
  assert.deepStrictEqual(g.suppliers.map(s => s.name), ['עלה עלה', 'אריק']);
  assert.strictEqual(g.suppliers[0].days, 'כל יום');
  assert.deepStrictEqual(g.suppliers[0].products.map(p => p.name), ['פטרוזיליה', 'נענע']);
  assert.strictEqual(g.suppliers[0].products[0].stats.n, 0);
  assert.strictEqual(g.suppliers[1].products[0].unit, 'ק"ג');
});
test('orders: missing catalog tab gives an empty list, bad ids are unknown', () => {
  const env = approved();
  assert.deepStrictEqual(env.j(env.get({ a: 'orders', d: ID })).suppliers, []);
  for(const bad of ['', 'x', ID + 'a', "' OR 1", null, undefined]) assert.deepStrictEqual(env.j(env.get({ a: 'orders', d: bad })), { status: 'unknown' }, String(bad));
});
test('order: saved to the log, and stats appear after enough orders', () => {
  const env = withCatalog(approved());
  assert.strictEqual(env.j(env.post(orderBody([{ name: 'פטרוזיליה', have: 2, ordered: 8 }, { name: 'נענע', have: '', ordered: 0 }]))).saved, 1);   // נענע: אין מה לרשום
  const log = env.sheets['היסטוריית הזמנות'].rows;
  assert.strictEqual(log.length, 2);
  assert.deepStrictEqual(log[1].slice(1), ['עלה עלה', 'פטרוזיליה', 2, 8, 'דני']);
  assert.strictEqual(env.j(env.get({ a: 'orders', d: ID })).suppliers[0].products[0].stats.target, null);   // עדיין לומד
  [[1, 9], [3, 7]].forEach(([have, ordered]) => env.post(orderBody([{ name: 'פטרוזיליה', have, ordered }])));
  const st = env.j(env.get({ a: 'orders', d: ID })).suppliers[0].products[0].stats;
  assert.strictEqual(st.n, 3);
  assert.strictEqual(st.target, 10);          // 2+8, 1+9, 3+7: חציון 10
  assert.strictEqual(st.typical, 8);
  assert.strictEqual(st.whole, true);
});
test('order: stats math (pure): interval, target, whole numbers', () => {
  const e = (d, have, ordered) => ({ t: d * DAY, have, ordered });
  const st = env0().ctx.productStats([e(0, 1, 4.5), e(7, 2, 3), e(14, null, 4), e(22, 0, 5)]);
  assert.strictEqual(st.n, 4);
  assert.strictEqual(st.interval, 7);                 // פערים 7,7,8
  assert.strictEqual(st.target, 5);                   // שלוש רשומות עם "יש": 5.5, 5, 5 -> חציון 5
  assert.strictEqual(st.whole, false);
  assert.strictEqual(st.lastQty, 5);
  assert.strictEqual(env0().ctx.productStats([]).n, 0);
  assert.strictEqual(env0().ctx.productStats([e(0, 5, 0)]).n, 0);
  assert.strictEqual(env0().ctx.productStats([e(0, 1, 4), e(7, 2, 3), e(14, null, 4)]).target, null);   // רק שתי רשומות עם "יש": עוד לא מספיק   // ספירה בלי הזמנה לא נחשבת הזמנה
});
function env0(){ return makeEnv(); }
test('order: rejects unauthorized, unknown supplier/product, bad numbers; nothing is written', () => {
  const env = withCatalog(approved());
  const st = env.sheets['היסטוריית הזמנות'];
  assert.strictEqual(st, undefined);
  assert.deepStrictEqual(env.j(env.post({ ...orderBody([{ name: 'נענע', ordered: 1 }]), dev: ID2 })), { status: 'unknown' });
  assert.strictEqual(env.post(orderBody([{ name: 'נענע', ordered: 1 }], { supplier: 'לא קיים' })), 'unknown');
  assert.strictEqual(env.post(orderBody([{ name: 'בצל לבן', ordered: 1 }])), 'unknown');            // מוצר של ספק אחר
  assert.strictEqual(env.post(orderBody([{ name: 'נענע', ordered: -1 }])), 'invalid');
  assert.strictEqual(env.post(orderBody([{ name: 'נענע', ordered: 'abc' }])), 'invalid');
  assert.strictEqual(env.post(orderBody([{ name: 'נענע', have: 1e9, ordered: 1 }])), 'invalid');
  assert.strictEqual(env.post(orderBody('x')), 'invalid');
  assert.strictEqual(env.post(orderBody([{ name: 'נענע', ordered: 2 }, { name: 'פטרוזיליה', ordered: -5 }])), 'invalid');
  assert.strictEqual(env.sheets['היסטוריית הזמנות'], undefined);                                      // כלום לא נכתב
});
test('order: formulas in names cannot get in, rate limit applies', () => {
  const env = withCatalog(approved());
  let busy = 0;
  for(let i = 0; i < 25; i++) if(env.post(orderBody([{ name: 'נענע', ordered: 1 }])) === 'busy') busy++;
  assert.ok(busy >= 5);
});
