/*
 * 站点统计抓取脚本（网关密钥管家 v2.13 内置）
 * ------------------------------------------------------------------
 * 用法：账号卡片 →「站点统计脚本」→ 选「使用内置抓取脚本」，然后点「运行并解析」。
 * 目的：统计接口因站点而异，App 不写死。这段脚本在账号站点的页面环境里跑：
 *   - 可读页面 localStorage（auth_token / auth_user 等）
 *   - 可用 App 注入的 httpGet(url, token) 由本机带令牌代发，不受浏览器同源限制
 *   - 可写 window.__gwOut 返回结果
 *
 * 返回格式（任一字段可缺，缺了就不覆盖原值）：
 *   window.__gwOut = {
 *     totalTokens, inputTokens, outputTokens, cacheTokens,
 *     requests, totalCost, todayCost, avgLatencyMs
 *   };
 *
 * 脚本会依次尝试多种候选接口与取值路径，第一个能取到数字的就用；
 * 同时把每次尝试的结果写进日志，方便判断站点到底提供哪个接口。
 */
(function () {
  var log = function (m) {
    try { console.log('[统计] ' + m); } catch (e) {}
    try { if (typeof __log === 'function') __log('[统计] ' + m, false); } catch (e) {}
  };

  // ---------- 1. 拿令牌 ----------
  var token = '';
  var email = '';
  try { token = localStorage.getItem('auth_token') || localStorage.getItem('token') || ''; } catch (e) {}
  try {
    email = localStorage.getItem('auth_user') || '';
    if (email && email.charAt(0) === '{') {
      var u = JSON.parse(email);
      email = u.email || u.username || '';
    }
  } catch (e) {}
  if (!token && window.__gw && window.__gw.token) token = window.__gw.token;
  if (!email && window.__gw && window.__gw.email) email = window.__gw.email;
  log('令牌：' + (token ? '已获取(' + token.length + ' 字符)' : '空') + '，账号：' + (email || '未知'));

  var tz = 'Asia/Shanghai';
  try { tz = Intl.DateTimeFormat().resolvedOptions().timeZone || tz; } catch (e) {}

  // ---------- 2. 候选接口 ----------
  var candidates = [
    '/api/v1/usage/dashboard/stats',
    '/api/v1/usage/stats?period=all',
    '/api/v1/usage/stats?period=all&timezone=' + encodeURIComponent(tz),
    '/api/v1/usage/stats',
    '/api/v1/usage/dashboard/snapshot-v2',
    '/api/v1/usage/dashboard/snapshot',
    '/api/v1/usage/dashboard/overview',
    '/api/v1/usage/overview',
    '/api/v1/dashboard/stats',
    '/api/v1/user/dashboard/stats',
    '/api/v1/user/usage/stats',
    '/api/v1/user/profile',
    '/api/v1/user/self'
  ];

  function httpGet(url) {
    if (typeof window.httpGet === 'function') {
      try { return window.httpGet(url, token); } catch (e) { return ''; }
    }
    // 兜底：用注入的 fetch（同样由本机代发）
    try {
      var x = new XMLHttpRequest();
      x.open('GET', url);
      x.send(null);
      var o = JSON.parse(x.responseText);
      return typeof o.data === 'string' ? o.data : JSON.stringify(o.data);
    } catch (e) {
      return '';
    }
  }

  function num(o, keys) {
    if (!o) return null;
    for (var i = 0; i < keys.length; i++) {
      var v = o[keys[i]];
      if (typeof v === 'string' && v.trim() !== '' && !isNaN(Number(v))) return Number(v);
      if (typeof v === 'number' && isFinite(v)) return v;
    }
    return null;
  }

  // 在返回体里由深到浅找统计字段（data / data.stats / data.data / 数组首项）
  function findStats(o, depth) {
    if (!o || depth > 4) return null;
    if (Object.prototype.toString.call(o) === '[object Array]') {
      for (var i = 0; i < o.length && i < 5; i++) {
        var r = findStats(o[i], depth + 1);
        if (r) return r;
      }
      return null;
    }
    if (typeof o !== 'object') return null;
    var hit = num(o, ['total_tokens', 'totalTokens']);
    if (hit !== null) return o;
    var subs = ['data', 'stats', 'result', 'summary', 'usage', 'overview', 'total'];
    for (var j = 0; j < subs.length; j++) {
      if (o[subs[j]]) {
        var r2 = findStats(o[subs[j]], depth + 1);
        if (r2) return r2;
      }
    }
    return null;
  }

  var stat = null;
  var used = '';
  for (var i = 0; i < candidates.length; i++) {
    var body = httpGet(candidates[i]);
    if (!body) { log(candidates[i] + ' → 空响应'); continue; }
    var parsed = null;
    try { parsed = JSON.parse(body); } catch (e) { log(candidates[i] + ' → 非 JSON'); continue; }
    var code = parsed && parsed.code;
    var found = findStats(parsed, 0);
    if (found) {
      stat = found;
      used = candidates[i];
      log(candidates[i] + ' → 命中统计字段');
      break;
    }
    log(candidates[i] + ' → 无统计字段' + (code === undefined ? '' : '（code=' + code + '）'));
  }

  if (!stat) {
    log('所有候选接口都没取到统计字段；如需适配请修改本脚本的 candidates');
    window.__gwOut = { error: '未取到统计', tried: candidates.length };
    return;
  }

  var cacheCreate = num(stat, ['total_cache_creation_tokens', 'cache_creation_tokens']) || 0;
  var cacheRead = num(stat, ['total_cache_read_tokens', 'cache_read_tokens']) || 0;
  var out = {
    totalTokens: num(stat, ['total_tokens', 'totalTokens']),
    inputTokens: num(stat, ['total_input_tokens', 'input_tokens']),
    outputTokens: num(stat, ['total_output_tokens', 'output_tokens']),
    cacheTokens: (cacheCreate + cacheRead) || num(stat, ['total_cache_tokens', 'cache_tokens']),
    requests: num(stat, ['total_requests', 'request_count', 'requests']),
    totalCost: num(stat, ['total_actual_cost', 'total_cost']),
    todayCost: num(stat, ['today_actual_cost', 'today_cost']),
    avgLatencyMs: num(stat, ['average_duration_ms', 'avg_latency_ms', 'avg_duration_ms', 'avg_latency'])
  };
  out.source = used;
  log('取自 ' + used);
  log('total=' + out.totalTokens + ' in=' + out.inputTokens + ' out=' + out.outputTokens
      + ' cache=' + out.cacheTokens + ' req=' + out.requests
      + ' cost=' + out.totalCost + ' lat=' + out.avgLatencyMs);
  window.__gwOut = out;
})();
