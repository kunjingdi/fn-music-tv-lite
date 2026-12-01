/* 轻装版接口自测：完全照 FnApi.java 的算法签一遍，验证登录 / 取列表 / 搜索 / 音频流
 *
 * 用法（换成你自己的值）：
 *   FN_BASE=http://NAS的IP:5666 FN_USER=账号 FN_PASS=密码 AUTHX_PREFIX=xxx CLIENT_KEY=xxx node _verify_api.cjs
 *
 * 也可以把这些写进同目录的 .env.local（一行一个 KEY=VALUE，已 gitignore）。
 */
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

function loadEnvFile() {
  try {
    const t = fs.readFileSync(path.join(__dirname, '.env.local'), 'utf8');
    t.split(String.fromCharCode(10)).forEach(function (line) {
      line = line.split(String.fromCharCode(13)).join('');
      const i = line.indexOf('=');
      if (i <= 0) return;
      const k = line.slice(0, i).trim();
      const v = line.slice(i + 1).trim();
      if (/^[A-Z_]+$/.test(k) && !process.env[k]) process.env[k] = v;
    });
  } catch (e) { /* 没有就没有 */ }
}
loadEnvFile();

const AUTHX_PREFIX = process.env.AUTHX_PREFIX || '';
const CLIENT_KEY = process.env.CLIENT_KEY || '';
const BASE = (process.env.FN_BASE || '').replace(/\/+$/, '');
const USER = process.env.FN_USER || '';
const PASS = process.env.FN_PASS || '';

if (!BASE || !USER || !PASS || !AUTHX_PREFIX || !CLIENT_KEY) {
  console.error('缺少参数：FN_BASE / FN_USER / FN_PASS / AUTHX_PREFIX / CLIENT_KEY');
  console.error('可以写在 .env.local 里，格式一行一个 KEY=VALUE');
  process.exit(2);
}

const md5 = s => crypto.createHash('md5').update(s, 'utf8').digest('hex');
const sha256 = s => crypto.createHash('sha256').update(s, 'utf8').digest('hex');

// 与 FnApi.enc 一致
const enc = s => encodeURIComponent(s).replace(/\+/g, '%20').replace(/\*/g, '%2A').replace(/%7E/g, '~');

function canonicalQuery(obj) {
  return Object.keys(obj).sort().map(k => enc(k) + '=' + enc(obj[k])).join('&');
}
// 与 FnApi.hashPayload 一致
function hashPayload(str) {
  const t = String(str).replace(/%(?![0-9A-Fa-f]{2})/g, '%25');
  return md5(decodeURIComponent(t));
}
function authx(method, pathname, q, body) {
  const isGet = method === 'GET';
  const nonce = String(100000 + Math.floor(Math.random() * 900000));
  const ts = String(Date.now());
  const payloadHash = isGet ? hashPayload(canonicalQuery(q || {})) : md5(body || '');
  const src = AUTHX_PREFIX + '_' + pathname + '_' + nonce + '_' + ts + '_' + payloadHash + '_' + CLIENT_KEY;
  return 'nonce=' + nonce + '&timestamp=' + ts + '&sign=' + md5(src);
}

const API = '/music/api/v1';

(async () => {
  const deviceId = crypto.randomBytes(16).toString('hex');

  // 1) 登录
  const body = JSON.stringify({ username: USER, password: sha256(PASS), deviceId });
  let r = await fetch(BASE + API + '/user/password-login', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Accept': 'application/json',
      'User-Agent': 'fnmusic-tv-lite/0.1',
      'authx': authx('POST', API + '/user/password-login', null, body),
    },
    body,
  });
  const login = await r.json();
  const token = login && login.data ? login.data.userToken : '';
  console.log('登录:', r.status, 'code=' + login.code, 'token=' + (token ? token.slice(0, 8) + '…' : '空'));
  if (!token) process.exit(1);

  const cookie = 'music-token=' + enc(token);

  // 2) 曲库列表
  const q1 = { page: '1', size: '1000' };
  r = await fetch(BASE + API + '/track/list?' + canonicalQuery(q1), {
    headers: {
      'Accept': 'application/json',
      'User-Agent': 'fnmusic-tv-lite/0.1',
      'authx': authx('GET', API + '/track/list', q1, null),
      'Cookie': cookie,
    },
  });
  const list = await r.json();
  const arr = list.data && list.data.list ? list.data.list : [];
  console.log('列表:', r.status, 'code=' + list.code, '拿回 ' + arr.length + ' 首 / total=' + (list.data ? list.data.total : '?'));

  const first = arr[0];
  if (first) {
    console.log('  首条:', first.title, '|',
      first.artists && first.artists.length ? first.artists.map(a => a.name).join('/') : '(无 artists)', '|',
      first.audioSpec ? first.audioSpec.format : '', Math.floor(first.duration / 1000) + 's');
  }

  // 3) 搜索
  const q2 = { q: '测试', page: '1', size: '200' };
  r = await fetch(BASE + API + '/search/track?' + canonicalQuery(q2), {
    headers: {
      'Accept': 'application/json',
      'User-Agent': 'fnmusic-tv-lite/0.1',
      'authx': authx('GET', API + '/search/track', q2, null),
      'Cookie': cookie,
    },
  });
  const sr = await r.json();
  console.log('搜索:', r.status, 'code=' + sr.code, (sr.data && sr.data.list ? sr.data.list.length : 0) + ' 首');

  // 4) 音频流：只取前 4KB，验证 Range + Cookie 是否够
  if (first && first.guid) {
    const q3 = { guid: first.guid };
    r = await fetch(BASE + API + '/track/stream?' + canonicalQuery(q3), {
      headers: {
        'Accept': '*/*',
        'User-Agent': 'fnmusic-tv-lite/0.1',
        'authx': authx('GET', API + '/track/stream', q3, null),
        'Cookie': cookie,
        'Range': 'bytes=0-4095',
      },
    });
    const buf = Buffer.from(await r.arrayBuffer());
    console.log('音频流:', r.status, r.headers.get('content-type'), '拿到 ' + buf.length + ' 字节',
      'content-range=' + (r.headers.get('content-range') || '无'));
  }
})().catch(e => { console.error('失败:', e.message); process.exit(1); });
