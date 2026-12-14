package com.gw.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 导出适配器：把配置 + 密钥变成各家客户端能直接粘贴的格式。
 * 同时支持「一键导入到其他 app」：复制成对应格式，粘贴即可。
 */
public class Exporter {

    public static class Fmt {
        public String id, title, desc, lang;
        public Fmt(String id, String title, String desc, String lang) {
            this.id = id; this.title = title; this.desc = desc; this.lang = lang;
        }
    }

    /** 分组标题：客户端配置 / 脚本与表格 / 文档与清单 */
    public static final String GROUP_CLIENT = "客户端配置 · 直接粘进去就能用";
    public static final String GROUP_SCRIPT = "脚本与表格";
    public static final String GROUP_DOC = "文档与清单";

    /** 每个格式属于哪个分组（和 formats() 顺序一一对应） */
    public static String groupOf(Fmt f) {
        switch (f.id) {
            case "openai": case "settings": case "codex": case "claude": return GROUP_CLIENT;
            case "env": case "csv": return GROUP_SCRIPT;
            default: return GROUP_DOC;
        }
    }

    public static List<Fmt> formats() {
        List<Fmt> l = new ArrayList<>();
        l.add(new Fmt("openai", "JSON 数组 (key + base_url)", "本 app / 通用中转站 / 各种脚本", "json"));
        l.add(new Fmt("env", "环境变量 (.env / export)", "Claude Code、Python、Node、shell", "bash"));
        l.add(new Fmt("settings", "Claude Code settings.json", "Claude Code 全局配置", "json"));
        l.add(new Fmt("codex", "Codex config.toml", "Codex CLI（model_providers 段）", "toml"));
        l.add(new Fmt("claude", "CC-Switch / 网关批量导入", "providers 数组格式", "json"));
        l.add(new Fmt("csv", "CSV 表格", "Excel / 表格整理", "csv"));
        l.add(new Fmt("urlkey", "纯文本 url----key", "一行一个，方便再导入回来", "text"));
        l.add(new Fmt("md", "Markdown 清单", "文档 / 分享", "markdown"));
        l.add(new Fmt("text-grouped", "纯文本 · 按网关分组", "多网关时按站点头分组", "text"));
        l.add(new Fmt("md-grouped", "Markdown · 按网关分组", "每个站点一个小节 + 延迟", "markdown"));
        l.add(new Fmt("models", "可用模型清单", "只导出可用模型名", "text"));
        return l;
    }

    /** 选择要导出的条目：一个密钥 = 一条 */
    public static class Row {
        public String name, url, key, model;
        public int status;
    }

    public static List<Row> rows(List<Model.Provider> providers, List<Model.Key> keys,
                                 boolean onlyOk, boolean includeUrl) {
        List<Row> out = new ArrayList<>();
        for (Model.Provider p : providers) {
            for (Model.Key k : keys) {
                if (!k.providerId.equals(p.id)) continue;
                if (onlyOk && k.status != Model.Key.ST_OK) continue;
                if (!k.enabled) continue;
                Row r = new Row();
                r.name = p.name;
                r.url = includeUrl ? p.url : "";
                r.key = k.value;
                r.status = k.status;
                r.model = firstModel(p.id);
                out.add(r);
            }
        }
        return out;
    }

    private static String firstModel(String providerId) {
        List<String> m = App.store.models.get(providerId);
        return (m == null || m.isEmpty()) ? "" : m.get(0);
    }

    /**
     * 按测速结果排序：可用在前、受限其次、未测其后、失效最后；同档按延迟从快到慢。
     * 导出后粘进客户端，列表顺序本身就是「先用哪个」的顺序。
     */
    public static void sortBySpeed(List<Row> rows) {
        rows.sort((a, b) -> {
            int ra = rank(a.status), rb = rank(b.status);
            if (ra != rb) return ra - rb;
            return Long.compare(latency(a), latency(b));
        });
    }

    private static int rank(int status) {
        if (status == Model.Key.ST_OK) return 0;
        if (status == Model.Key.ST_WARN) return 1;
        if (status == Model.Key.ST_UNKNOWN) return 2;
        return 3;
    }

    private static long latency(Row r) {
        if (r.key == null) return Long.MAX_VALUE;
        for (Model.Key k : App.store.keys) {
            if (k.value != null && k.value.equals(r.key)) {
                return k.latency <= 0 ? Long.MAX_VALUE - 1 : k.latency;
            }
        }
        return Long.MAX_VALUE - 1;
    }

    /** fmt 支持 "text-grouped" / "md-grouped" 两个按网关分组变体 */
    public static String build(String fmt, List<Row> rows) {
        if ("text-grouped".equals(fmt)) return groupedText(rows);
        if ("md-grouped".equals(fmt)) return groupedMarkdown(rows);
        switch (fmt) {
            case "env": return env(rows);
            case "settings": return settings(rows);
            case "codex": return codex(rows);
            case "claude": return claudeProviders(rows);
            case "csv": return csv(rows);
            case "urlkey": return urlKey(rows);
            case "md": return markdown(rows);
            case "models": return modelsOnly(rows);
            case "openai":
            default: return openaiJson(rows);
        }
    }

    /* ---------- 各格式 ---------- */

    public static String openaiJson(List<Row> rows) {
        JSONArray arr = new JSONArray();
        for (Row r : rows) {
            JSONObject o = new JSONObject();
            try {
                o.put("provider", "custom");
                o.put("provider_id", "");
                o.put("name", r.name);
                o.put("key", r.key);
                o.put("base_url", r.url);
                o.put("note", r.model.isEmpty() ? "" : "model: " + r.model);
                o.put("group", "default");
                o.put("priority", 0);
                o.put("weight", 0);
                o.put("max_requests_per_minute", 0);
                o.put("daily_quota", 0);
            } catch (Exception ignored) {}
            arr.put(o);
        }
        return pretty(arr.toString());
    }

    public static String settings(List<Row> rows) {
        JSONObject env = new JSONObject();
        try {
            if (!rows.isEmpty()) {
                env.put("ANTHROPIC_BASE_URL", rows.get(0).url);
                env.put("ANTHROPIC_AUTH_TOKEN", rows.get(0).key);
                env.put("ANTHROPIC_MODEL", rows.get(0).model.isEmpty() ? "claude-sonnet-4-5" : rows.get(0).model);
                env.put("CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC", "1");
            }
            JSONObject root = new JSONObject();
            root.put("env", env);
            return pretty(root.toString());
        } catch (Exception e) {
            return "{}";
        }
    }

    public static String env(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (Row r : rows) {
            sb.append("# ").append(r.name).append(" #").append(i++).append("  (").append(st(r.status)).append(")\n");
            sb.append("export ANTHROPIC_BASE_URL=\"").append(r.url).append("\"\n");
            sb.append("export ANTHROPIC_AUTH_TOKEN=\"").append(r.key).append("\"\n");
            sb.append("export OPENAI_BASE_URL=\"").append(r.url).append("\"\n");
            sb.append("export OPENAI_API_KEY=\"").append(r.key).append("\"\n");
            if (!r.model.isEmpty()) sb.append("export ANTHROPIC_MODEL=\"").append(r.model).append("\"\n");
            sb.append("export CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1\n\n");
        }
        return sb.toString().trim();
    }

    public static String codex(List<Row> rows) {
        if (rows.isEmpty()) return "";
        Row r = rows.get(0);
        return "model_provider = \"custom\"\n"
                + "model = \"" + (r.model.isEmpty() ? "gpt-5" : r.model) + "\"\n"
                + "review_model = \"" + (r.model.isEmpty() ? "gpt-5" : r.model) + "\"\n"
                + "disable_response_storage = true\n"
                + "network_access = \"enabled\"\n\n"
                + "[model_providers.custom]\n"
                + "name = \"" + r.name + "\"\n"
                + "base_url = \"" + r.url + "\"\n"
                + "wire_api = \"responses\"\n"
                + "requires_openai_auth = true\n"
                + "env_key = \"OPENAI_API_KEY\"\n";
    }

    public static String claudeProviders(List<Row> rows) {
        JSONArray arr = new JSONArray();
        for (Row r : rows) {
            JSONObject o = new JSONObject();
            try {
                o.put("name", r.name);
                o.put("url", r.url);
                o.put("key", r.key);
                o.put("models", r.model.isEmpty() ? new JSONArray() : new JSONArray().put(r.model));
            } catch (Exception ignored) {}
            arr.put(o);
        }
        JSONObject root = new JSONObject();
        try { root.put("providers", arr); } catch (Exception ignored) {}
        return pretty(root.toString());
    }

    public static String csv(List<Row> rows) {
        StringBuilder sb = new StringBuilder("name,base_url,key,status,model\n");
        for (Row r : rows) {
            sb.append(csvCell(r.name)).append(',')
              .append(csvCell(r.url)).append(',')
              .append(csvCell(r.key)).append(',')
              .append(st(r.status)).append(',')
              .append(csvCell(r.model)).append('\n');
        }
        return sb.toString();
    }

    public static String urlKey(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        for (Row r : rows) sb.append(r.url).append("----").append(r.key).append('\n');
        return sb.toString().trim();
    }

    /** 按网关分组的纯文本（组间空行 + `# 网关名` 头），方便人看 */
    public static String groupedText(List<Row> rows) {
        java.util.LinkedHashMap<String, List<Row>> g = new java.util.LinkedHashMap<>();
        for (Row r : rows) {
            String key = r.name + "\u0000" + (r.url == null ? "" : r.url);
            g.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, List<Row>> e : g.entrySet()) {
            String[] parts = e.getKey().split("\u0000", -1);
            if (sb.length() > 0) sb.append('\n');
            sb.append("# ").append(parts[0]).append(parts.length > 1 && !parts[1].isEmpty()
                    ? "  (" + parts[1] + ")" : "").append('\n');
            for (Row r : e.getValue()) sb.append(r.key).append('\n');
        }
        return sb.toString().trim();
    }

    /** 按网关分组的 Markdown 表格：每个网关一个小节 */
    public static String groupedMarkdown(List<Row> rows) {
        java.util.LinkedHashMap<String, List<Row>> g = new java.util.LinkedHashMap<>();
        for (Row r : rows) {
            String key = r.name + "\u0000" + (r.url == null ? "" : r.url);
            g.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, List<Row>> e : g.entrySet()) {
            String[] parts = e.getKey().split("\u0000", -1);
            if (sb.length() > 0) sb.append('\n');
            sb.append("### ").append(parts[0]);
            if (parts.length > 1 && !parts[1].isEmpty()) sb.append(" · ").append(parts[1]);
            sb.append('\n').append("| Key | 状态 | 延迟 |\n|---|---|---|\n");
            for (Row r : e.getValue()) {
                sb.append("| `").append(shortKey(r.key)).append("` | ").append(st(r.status))
                  .append(" | ").append(latencyText(r)).append(" |\n");
            }
        }
        return sb.toString();
    }

    private static String latencyText(Row r) {
        for (Model.Key k : App.store.keys) {
            if (k.value != null && k.value.equals(r.key) && k.latency > 0) return k.latency + "ms";
        }
        return "—";
    }

    public static String markdown(List<Row> rows) {
        StringBuilder sb = new StringBuilder("| 配置 | 网关 | Key | 状态 |\n|---|---|---|---|\n");
        for (Row r : rows) {
            sb.append("| ").append(r.name).append(" | ").append(r.url).append(" | `")
              .append(shortKey(r.key)).append("` | ").append(st(r.status)).append(" |\n");
        }
        return sb.toString();
    }

    public static String modelsOnly(List<Row> rows) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (Model.Provider p : App.store.providers) {
            List<String> ms = App.store.models.get(p.id);
            if (ms != null) set.addAll(ms);
        }
        StringBuilder sb = new StringBuilder();
        for (String s : set) sb.append(s).append('\n');
        return sb.toString().trim();
    }

    private static String st(int status) {
        switch (status) {
            case Model.Key.ST_OK: return "可用";
            case Model.Key.ST_WARN: return "受限";
            case Model.Key.ST_BAD: return "不可用";
            default: return "未检测";
        }
    }

    private static String shortKey(String k) {
        if (k == null) return "";
        return k.length() <= 18 ? k : k.substring(0, 10) + "…" + k.substring(k.length() - 4);
    }

    private static String csvCell(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n"))
            return "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    /** 极简 JSON 美化（避免依赖） */
    public static String pretty(String compact) {
        StringBuilder sb = new StringBuilder();
        int ind = 0;
        boolean inStr = false;
        for (int i = 0; i < compact.length(); i++) {
            char c = compact.charAt(i);
            if (inStr) {
                sb.append(c);
                if (c == '\\') { if (i + 1 < compact.length()) sb.append(compact.charAt(++i)); }
                else if (c == '"') inStr = false;
                continue;
            }
            switch (c) {
                case '"': inStr = true; sb.append(c); break;
                case '{': case '[':
                    sb.append(c);
                    if (i + 1 < compact.length() && (compact.charAt(i + 1) == '}' || compact.charAt(i + 1) == ']')) {
                        sb.append(compact.charAt(++i));
                    } else {
                        ind++; sb.append('\n'); pad(sb, ind);
                    }
                    break;
                case '}': case ']':
                    if (i > 0 && (compact.charAt(i - 1) == '}' || compact.charAt(i - 1) == ']' || compact.charAt(i - 1) == '{' || compact.charAt(i-1)=='[')) {
                        sb.append(c);
                    } else {
                        ind = Math.max(0, ind - 1); sb.append('\n'); pad(sb, ind); sb.append(c);
                    }
                    break;
                case ',':
                    sb.append(c).append('\n'); pad(sb, ind); break;
                case ':':
                    sb.append(": "); break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void pad(StringBuilder sb, int n) {
        for (int i = 0; i < n; i++) sb.append("  ");
    }
}
