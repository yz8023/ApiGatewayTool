package com.gw.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 智能识别：从任意文本（论坛帖子 / 文档 / JSON / shell 脚本 / env / 配置片段）
 * 中抽取网关地址 + API 密钥，并自动配对。
 */
public class SmartParser {

    public static class Hit {
        public String url;
        public String name;
        public final List<String> keys = new ArrayList<>();
        public String platform; // 推测的协议平台
    }

    public static class Result {
        public final List<String> urls = new ArrayList<>();
        public final List<String> keys = new ArrayList<>();
        public List<Hit> hits = new ArrayList<>();     // url -> keys 配对
        public final List<String> orphanKeys = new ArrayList<>(); // 无归属的 key
        public String suggestedName = "api";
        public String note = "";
    }

    /* ---------------- URL ---------------- */

    private static final Pattern URL_RE = Pattern.compile(
            "https?://[^\\s'\"`<>()\\[\\]{},，。；、！？】【《》（）\\\\|]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_RE = Pattern.compile(
            "(?<![\\w./-])((?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,12})(/[^\\s'\"`<>()\\[\\]{},，。；、！？\\\\]*)?");

    private static final Set<String> DROP_HOST_WORDS = new LinkedHashSet<>(java.util.Arrays.asList(
            "www", "api", "token", "open", "gateway", "gw", "proxy", "relay", "one", "pro", "my",
            "app", "dash", "cloud", "key", "keys", "llm", "gpt", "chat", "ai", "sub", "console",
            "admin", "panel", "new", "api2", "api3", "v1", "dev", "test", "beta", "s"));

    /** 规范化网关地址：去掉 endpoint 后缀、补 /v1 */
    public static String normalizeUrl(String raw) {
        if (raw == null) return null;
        String u = raw.trim().replaceAll("[.,;:!?，。；！？）】》'\"…]+$", "");
        if (u.isEmpty()) return null;
        if (!u.matches("(?i)^https?://.*")) {
            // api.xxx.com/v1 这类裸域名
            if (!u.matches("(?i)^[\\w.-]+\\.[a-z]{2,}.*")) return null;
            u = "https://" + u;
        }
        try {
            java.net.URL url = new java.net.URL(u);
            String host = url.getHost();
            if (host == null || host.isEmpty()) return null;
            String path = url.getPath() == null ? "" : url.getPath();
            path = path.replaceAll("/+$", "");
            // 反复剥离已知 endpoint
            String before;
            do {
                before = path;
                path = path.replaceAll("(?i)/(chat/completions|completions|embeddings|images/(generations|edits|variations)|"
                        + "audio/(transcriptions|translations|speech)|moderations|responses|messages|models|anthropic|v1/messages)$", "");
            } while (!path.equals(before));
            path = path.replaceAll("/+$", "");
            if (path.isEmpty()) path = "/v1";
            String port = url.getPort() > 0 && url.getPort() != url.getDefaultPort() ? ":" + url.getPort() : "";
            return url.getProtocol().toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT) + port + path;
        } catch (Exception e) {
            return null;
        }
    }

    /** 明显不是网关的链接：schema、静态资源、文档、仓库等 */
    public static boolean isNoiseUrl(String raw) {
        String l = raw.toLowerCase(Locale.ROOT);
        if (l.matches(".*\\.(json|jsonc|png|jpe?g|gif|webp|svg|css|js|mjs|woff2?|ttf|map|zip|gz|exe|apk|dmg|md|txt|ya?ml|xml|ico)$")) return true;
        for (String h : NOISE_HOSTS) if (l.contains(h)) return true;
        return false;
    }

    private static final String[] NOISE_HOSTS = {
            "schemastore.org", "json-schema.org", "w3.org", "schema.org", "github.com", "githubusercontent.com",
            "npmjs.com", "pypi.org", "google.com/url", "youtube.com", "youtu.be", "twitter.com", "x.com/",
            "discord.gg", "t.me", "juejin.cn", "csdn.net", "zhihu.com", "bilibili.com", "docs.qq.com",
            "stackoverflow.com", "wikipedia.org", "shields.io", "badge", "fonts.googleapis.com"
    };

    public static String hostOf(String url) {
        try {
            return new java.net.URL(url).getHost();
        } catch (Exception e) {
            return url;
        }
    }

    /** 从域名推导一个友好的配置名前缀：token.lightvela.ai -> lightvela */
    public static String deriveName(String url) {
        String host = hostOf(url);
        if (host == null) return "api";
        String[] parts = host.split("\\.");
        List<String> keep = new ArrayList<>();
        for (int i = 0; i < parts.length; i++) {
            if (i == parts.length - 1 && parts.length > 1) continue; // 去 TLD
            String p = parts[i].toLowerCase(Locale.ROOT);
            if (DROP_HOST_WORDS.contains(p)) continue;
            if (p.length() < 2) continue;
            keep.add(p);
        }
        String name;
        if (keep.isEmpty()) {
            name = parts.length > 0 ? parts[0] : "api";
        } else if (keep.size() >= 2) {
            name = keep.get(keep.size() - 1) + "-" + keep.get(keep.size() - 2);
        } else {
            name = keep.get(0);
        }
        name = name.replaceAll("[^a-zA-Z0-9\\-]", "");
        return name.isEmpty() ? "api" : name;
    }

    /* ---------------- KEY ---------------- */

    private static final Pattern KEY_RE = Pattern.compile(
            "\\b(?:" +
            "sk-[A-Za-z0-9_\\-]{16,}" +
            "|sk-proj-[A-Za-z0-9_\\-]{16,}" +
            "|nvapi-[A-Za-z0-9_\\-]{16,}" +
            "|gsk_[A-Za-z0-9]{20,}" +
            "|hf_[A-Za-z0-9]{20,}" +
            "|fk-[A-Za-z0-9_\\-]{16,}" +
            "|r8_[A-Za-z0-9]{20,}" +
            "|AIza[A-Za-z0-9_\\-]{30,}" +
            "|xai-[A-Za-z0-9]{20,}" +
            "|(?:sk|pk|ak|tk|key)_[A-Za-z0-9_\\-]{16,}" +
            ")\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BEARER_RE = Pattern.compile("Bearer\\s+([A-Za-z0-9_\\-.=+/]{20,})", Pattern.CASE_INSENSITIVE);
    private static final Pattern KV_RE = Pattern.compile(
            "(?:密钥|秘钥|令牌|token|api[_\\- ]?key|apikey|key|password|密码)?\\s*[\"'`]?\\s*[:=：]\\s*[\"'`]?([A-Za-z0-9_\\-.]{24,})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern QUOTED_RE = Pattern.compile("[\"']([A-Za-z0-9_\\-.]{28,})[\"']");

    private static final String[] KNOWN_PREFIX = {"sk-", "sk-proj-", "nvapi-", "gsk_", "hf_", "fk-", "r8_", "AIza", "xai-", "sk_", "pk_", "ak_", "tk_", "key_"};

    private static boolean knownPrefix(String k) {
        String l = k.toLowerCase(Locale.ROOT);
        for (String p : KNOWN_PREFIX) if (l.startsWith(p.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    private static boolean plausibleKey(String k) {
        return plausibleKey(k, false);
    }

    /** fromContext=true 表示出现在 "key:" / JSON 字段等明确上下文中，放宽校验 */
    private static boolean plausibleKey(String k, boolean fromContext) {
        if (k == null) return false;
        k = k.trim();
        if (k.length() < 20 || k.length() > 300) return false;
        if (knownPrefix(k)) return true;
        if (fromContext) {
            if (k.matches("(?i)^https?.*")) return false;
            int letters = 0;
            for (char c : k.toCharArray()) if (Character.isLetter(c)) letters++;
            return letters >= 4;
        }
        if (k.matches("(?i)^https?.*")) return false;
        if (k.matches(".*\\d{4}-\\d{2}-\\d{2}.*")) return false;
        if (k.matches("^[0-9a-fA-F]{32,}$") && !k.contains("-") && !k.contains("_") && !k.startsWith("sk")) {
            // 纯 hex（md5/sha）大概率是哈希，不是 key
            return false;
        }
        int letters = 0, digits = 0;
        for (char c : k.toCharArray()) {
            if (Character.isLetter(c)) letters++;
            else if (Character.isDigit(c)) digits++;
        }
        return letters >= 6 && digits >= 3;
    }

    public static List<String> extractKeys(String text) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        Matcher m = KEY_RE.matcher(text);
        while (m.find()) {
            String k = m.group().trim();
            if (plausibleKey(k)) out.add(k);
        }
        if (out.isEmpty()) {
            m = BEARER_RE.matcher(text);
            while (m.find()) if (plausibleKey(m.group(1))) out.add(m.group(1).trim());
        }
        if (out.isEmpty()) {
            m = KV_RE.matcher(text);
            while (m.find()) if (plausibleKey(m.group(1), true)) out.add(m.group(1).trim());
        }
        if (out.isEmpty()) {
            m = QUOTED_RE.matcher(text);
            while (m.find()) if (plausibleKey(m.group(1), true)) out.add(m.group(1).trim());
        }
        // 兜底：纯 32/48/64 位混合字符（很多中转站私有 key 没有前缀）
        if (out.isEmpty()) {
            Matcher m2 = Pattern.compile("\\b([A-Za-z0-9]{32,80})\\b").matcher(text);
            while (m2.find()) if (plausibleKey(m2.group(1))) out.add(m2.group(1));
        }
        return new ArrayList<>(out);
    }

    public static List<String> extractUrls(String text, Map<String, Integer> weights) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        Matcher m = URL_RE.matcher(text);
        while (m.find()) {
            String raw = m.group().replaceAll("[.,;:!?，。；！？）】》'\"…]+$", "");
            if (isNoiseUrl(raw)) continue;
            String n = normalizeUrl(raw);
            if (n != null) {
                urls.add(n);
                if (weights != null) {
                    // 权重：显式 base_url / ANTHROPIC_BASE_URL 赋值 +3，带 /v1 +2，出现次数 +1
                    int w = 1;
                    String lower = text.toLowerCase(Locale.ROOT);
                    if (lower.contains("base_url") && lower.indexOf(n.toLowerCase(Locale.ROOT).replace("https://", "")) >= 0) w += 3;
                    if (n.endsWith("/v1")) w += 2;
                    Integer old = weights.get(n);
                    weights.put(n, (old == null ? 0 : old) + w);
                }
            }
        }
        if (urls.isEmpty()) {
            m = BARE_RE.matcher(text);
            while (m.find()) {
                String cand = m.group(1) + (m.group(2) == null ? "" : m.group(2));
                if (cand.matches("(?i).*\\.(png|jpg|jpeg|gif|css|js|svg|ico|woff2?|ttf|zip|exe|apk|md|html?)$")) continue;
                if (cand.matches("(?i).*\\.(com|cn|net|org|io|ai|cc|me|top|xyz|dev|app|so|vip|link|site|club|shop|pro|info|biz|us|co|uk|de|jp|hk|tw|sg)(/.*)?$")) {
                    String n = normalizeUrl(cand);
                    if (n != null) urls.add(n);
                }
            }
        }
        return new ArrayList<>(urls);
    }

    /** 归一 key：没有 schema、去端口、去尾斜杠、小写 —— 用于判断「同一地址」 */
    public static String sameHostKey(String url) {
        if (url == null || url.isEmpty()) return "";
        String u = url.trim().toLowerCase(Locale.ROOT).replaceFirst("^https?://", "");
        int slash = u.indexOf('/');
        String host = slash < 0 ? u : u.substring(0, slash);
        int colon = host.indexOf(':');
        if (colon > 0) host = host.substring(0, colon);
        String path = slash < 0 ? "" : u.substring(slash).replaceAll("/+$", "");
        path = path.replaceAll("(?i)/(v1|api|openai|compatible)(/.*)?$", "/$2");
        if (path.equals("/") || path.equals("/{}")) path = "";
        return host + path;
    }

    /** 把识别结果里指向同一网关的条目合并成一个（同一地址自动归类） */
    public static List<Hit> mergeSameHost(List<Hit> hits) {
        LinkedHashMap<String, Hit> byKey = new LinkedHashMap<>();
        for (Hit h : hits) {
            String key = sameHostKey(h.url);
            Hit exist = key.isEmpty() ? null : byKey.get(key);
            if (exist == null) {
                byKey.put(key.isEmpty() ? h.url : key, h);
            } else {
                for (String k : h.keys) if (!exist.keys.contains(k)) exist.keys.add(k);
                if ((exist.name == null || exist.name.isEmpty()) && h.name != null) exist.name = h.name;
            }
        }
        return new ArrayList<>(byKey.values());
    }

    /* ---------------- 主入口 ---------------- */

    public static Result parse(String raw) {
        Result r = new Result();
        if (raw == null) return r;
        String text = raw.replace("\uFEFF", "").replace("\r\n", "\n");

        // 0) 先试 JSON
        if (parseJson(text, r)) {
            finish(r);
            return r;
        }

        Map<String, Integer> weights = new LinkedHashMap<>();
        r.urls.addAll(extractUrls(text, weights));
        r.keys.addAll(extractKeys(text));
        r.urls.sort((a, b) -> Integer.compare(
                weights.containsKey(b) ? weights.get(b) : 0, weights.containsKey(a) ? weights.get(a) : 0));

        if (!r.urls.isEmpty()) {
            r.suggestedName = deriveName(r.urls.get(0));
        } else if (!r.keys.isEmpty()) {
            r.suggestedName = "api";
            r.note = "未识别到网关地址，请手动填写 base_url";
        }
        // 单 URL 时全部 key 归它
        if (r.urls.size() == 1) {
            Hit h = new Hit();
            h.url = r.urls.get(0);
            h.name = deriveName(h.url);
            h.keys.addAll(r.keys);
            h.platform = guessPlatform(text);
            r.hits.add(h);
        } else if (r.urls.size() > 1) {
            pairByProximity(text, r);
        } else {
            r.orphanKeys.addAll(r.keys);
        }
        r.hits = mergeSameHost(r.hits);
        finish(r);
        return r;
    }

    private static void finish(Result r) {
        // 统一产生配对结果
        if (r.hits.isEmpty() && !r.keys.isEmpty()) {
            Hit h = new Hit();
            h.url = r.urls.isEmpty() ? "" : r.urls.get(0);
            h.name = r.suggestedName;
            h.keys.addAll(r.keys);
            r.hits.add(h);
        }
        // 去重 key（跨 hit）
        Set<String> seen = new LinkedHashSet<>();
        for (Hit h : r.hits) {
            List<String> keep = new ArrayList<>();
            for (String k : h.keys) if (seen.add(k)) keep.add(k);
            h.keys.clear();
            h.keys.addAll(keep);
        }
    }

    /** 多 URL 场景：按 key 在文本中的位置就近归属（单次扫描，避免 O(n·m) 的 indexOf 风暴） */
    private static void pairByProximity(String text, Result r) {
        List<Hit> hits = new ArrayList<>();
        for (String u : r.urls) {
            Hit h = new Hit();
            h.url = u;
            h.name = deriveName(u);
            hits.add(h);
        }
        // 一次扫描，记录每个网关 host 出现的所有位置
        Map<String, List<Integer>> pos = new LinkedHashMap<>();
        for (String u : r.urls) { pos.put(u, new ArrayList<>()); pos.put("$full$" + u, new ArrayList<>()); }
        if (!r.urls.isEmpty()) {
            boolean[] first = new boolean[text.length()];
            for (String u : r.urls) {
                String host = hostOf(u);
                if (host == null) continue;
                int i = 0;
                while (true) {
                    int p = text.indexOf(host, i);
                    if (p < 0) break;
                    pos.get(u).add(p);
                    i = p + host.length();
                }
            }
        }
        for (String u : r.urls) {
            List<Integer> ps = pos.get(u);
            Collections.sort(ps);
        }
        for (String k : r.keys) {
            int kp = text.indexOf(k);
            if (kp < 0) kp = text.length();
            String best = null;
            int bestD = Integer.MAX_VALUE;
            for (String u : r.urls) {
                List<Integer> ps = pos.get(u);
                int up = -1;
                for (int i : ps) { if (i <= kp) up = i; else break; }
                int d = up < 0 ? Integer.MAX_VALUE / 2 : Math.abs(kp - up);
                if (d < bestD) { bestD = d; best = u; }
            }
            if (best == null) best = r.urls.get(0);
            for (Hit h : hits) if (h.url.equals(best)) { h.keys.add(k); break; }
        }
        for (Hit h : hits) r.hits.add(h);
        r.suggestedName = hits.get(0).name;
        if (r.hits.size() > 1) r.note = "识别到 " + r.hits.size() + " 个网关，已按上下文自动分组";
    }

    private static List<Integer> allIndex(String text, String sub) {
        List<Integer> out = new ArrayList<>();
        if (sub == null || sub.isEmpty()) return out;
        int i = 0;
        while (true) {
            int p = text.indexOf(sub, i);
            if (p < 0) break;
            out.add(p);
            i = p + Math.max(1, sub.length());
            if (out.size() > 40) break;
        }
        return out;
    }

    /* ---------------- JSON ---------------- */

    private static boolean parseJson(String text, Result r) {
        String t = text.trim();
        if (!(t.startsWith("[") || t.startsWith("{"))) return false;
        Object root;
        try {
            root = t.startsWith("[") ? new org.json.JSONArray(t) : new org.json.JSONObject(t);
        } catch (Exception e) {
            return false;
        }
        List<org.json.JSONObject> items = new ArrayList<>();
        collectJson(root, items, 0);
        if (items.isEmpty()) return false;
        // JSON 里提取：key + base_url / url + name
        for (org.json.JSONObject o : items) {
            String k = firstStr(o, "key", "api_key", "apikey", "apiKey", "auth_token", "AUTH_TOKEN", "token",
                    "OPENAI_API_KEY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "secret", "access_token");
            String u = firstStr(o, "base_url", "baseURL", "baseUrl", "url", "endpoint", "api_base",
                    "ANTHROPIC_BASE_URL", "OPENAI_BASE_URL", "OPENAI_BASE_API", "host");
            String n = firstStr(o, "name", "provider", "provider_id", "label", "title", "备注");
            if (k == null && u == null) continue;
            if (u != null) {
                String nu = normalizeUrl(u);
                if (nu != null && !r.urls.contains(nu)) r.urls.add(nu);
                u = nu;
            }
            if (k != null) {
                List<String> found = extractKeys(k);
                if (found.isEmpty()) {
                    for (String part : k.split("[\\s,;]+")) {
                        String cand = part.trim().replaceAll("^[\"']|[\"']$", "");
                        if (plausibleKey(cand, true) && !r.keys.contains(cand)) r.keys.add(cand);
                    }
                } else {
                    for (String kk : found) if (!r.keys.contains(kk)) r.keys.add(kk);
                }
            }
            if (u == null && k == null) continue;
            Hit h = null;
            for (Hit x : r.hits) if (x.url != null && x.url.equals(u)) h = x;
            if (h == null) {
                h = new Hit();
                h.url = u != null ? u : (r.urls.isEmpty() ? "" : r.urls.get(0));
                h.name = (n != null && !n.isEmpty()) ? n : deriveName(h.url);
                r.hits.add(h);
            }
            if (k != null && k.length() >= 12 && !h.keys.contains(k)) h.keys.add(k);
        }
        if (!r.urls.isEmpty()) r.suggestedName = r.hits.isEmpty() ? deriveName(r.urls.get(0)) : r.hits.get(0).name;
        return !r.hits.isEmpty() || !r.keys.isEmpty();
    }

    private static void collectJson(Object node, List<org.json.JSONObject> out, int depth) {
        if (depth > 6 || node == null) return;
        if (node instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) node;
            for (int i = 0; i < a.length(); i++) collectJson(a.opt(i), out, depth + 1);
        } else if (node instanceof org.json.JSONObject) {
            org.json.JSONObject o = (org.json.JSONObject) node;
            if (hasAny(o, "key", "api_key", "apikey", "apiKey", "auth_token", "AUTH_TOKEN", "token",
                    "OPENAI_API_KEY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "secret", "access_token")) out.add(o);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                Object v = o.opt(it.next());
                if (v instanceof org.json.JSONObject || v instanceof org.json.JSONArray) collectJson(v, out, depth + 1);
            }
        }
    }

    private static boolean hasAny(org.json.JSONObject o, String... ks) {
        for (String k : ks) if (o.has(k)) return true;
        return false;
    }

    private static String firstStr(org.json.JSONObject o, String... ks) {
        for (String k : ks) {
            String v = o.optString(k, null);
            if (v != null && !v.trim().isEmpty() && !"null".equals(v)) return v.trim();
        }
        return null;
    }

    /** 猜测平台，用于生成合适的导入片段 */
    public static String guessPlatform(String text) {
        String l = text.toLowerCase(Locale.ROOT);
        if (l.contains("anthropic") && l.contains("base_url")) return "claude-code";
        if (l.contains("sub.omniai") || l.contains("omniai")) return "openai-compatible";
        if (l.contains("nvidia")) return "nvidia";
        if (l.contains("[model_providers")) return "codex";
        return "openai-compatible";
    }
}
