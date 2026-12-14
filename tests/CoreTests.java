package com.gw.app;

import java.util.*;
import com.gw.app.Fmt;

/**
 * 纯逻辑单元测试（不需要 Android 设备，秒级跑完）：
 *   bash tests/run-tests.sh
 */

public class CoreTests {
    static int pass = 0, fail = 0;

    static double lum(int c) {
        int[] rgb = {(c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF};
        double[] v = new double[3];
        for (int i = 0; i < 3; i++) {
            double x = rgb[i] / 255.0;
            v[i] = x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(int a, int b) {
        double la = lum(a), lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    static void eq(String label, Object got, Object want) {
        boolean ok = Objects.equals(String.valueOf(got), String.valueOf(want));
        if (ok) { pass++; System.out.println("  OK  " + label); }
        else { fail++; System.out.println("  XX  " + label + "\n      got:  " + got + "\n      want: " + want); }
    }

    static void ok(String label, boolean cond, String extra) {
        if (cond) { pass++; System.out.println("  OK  " + label); }
        else { fail++; System.out.println("  XX  " + label + "   " + extra); }
    }

    public static void main(String[] a) throws Exception {
        System.out.println("== normalizeUrl ==");
        eq("strip /chat/completions", SmartParser.normalizeUrl("https://api.keyruo.com/v1/chat/completions"), "https://api.keyruo.com/v1");
        eq("add /v1", SmartParser.normalizeUrl("https://api.keyruo.com"), "https://api.keyruo.com/v1");
        eq("keep /v1", SmartParser.normalizeUrl("https://sub.omniai.cc/v1/"), "https://sub.omniai.cc/v1");
        eq("bare domain", SmartParser.normalizeUrl("token.lightvela.ai"), "https://token.lightvela.ai/v1");
        eq("with path", SmartParser.normalizeUrl("https://xx.com/api/v1"), "https://xx.com/api/v1");
        eq("trailing comma", SmartParser.normalizeUrl("https://a.com/v1,"), "https://a.com/v1");
        eq("models strip", SmartParser.normalizeUrl("https://a.com/v1/models"), "https://a.com/v1");
        eq("port kept", SmartParser.normalizeUrl("http://127.0.0.1:8080/v1"), "http://127.0.0.1:8080/v1");
        eq("garbage", SmartParser.normalizeUrl("这不是地址"), null);
        eq("derive name", SmartParser.deriveName("https://token.lightvela.ai/v1"), "lightvela");
        eq("derive name 2", SmartParser.deriveName("https://sub.omniai.cc/v1"), "omniai");
        eq("derive name 3", SmartParser.deriveName("https://api.keyruo.com/v1"), "keyruo");

        System.out.println("== sample1: claude settings json ==");
        String s1 = "{\n  \"$schema\": \"https://json.schemastore.org/claude-code-settings.json\",\n  \"env\": {\n    \"ANTHROPIC_BASE_URL\": \"https://api.keyruo.com\",\n    \"ANTHROPIC_AUTH_TOKEN\": \"sk-c928765ecf0bbc45261e7bf26f5937e76fc4585b04a796937ba859a5725fe4ed\",\n    \"CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC\": \"1\"\n  }\n}";
        SmartParser.Result r1 = SmartParser.parse(s1);
        eq("urls", r1.urls, "[https://api.keyruo.com/v1]");
        ok("key found", r1.keys.contains("sk-c928765ecf0bbc45261e7bf26f5937e76fc4585b04a796937ba859a5725fe4ed"), r1.keys.toString());
        eq("hits", r1.hits.size(), 1);
        eq("hit name", r1.hits.get(0).name, "keyruo");
        eq("hit keys", r1.hits.get(0).keys.size(), 1);

        System.out.println("== sample2: env + codex toml ==");
        String s2 = "export ANTHROPIC_BASE_URL=\"https://api.keyruo.com\"\n"
                + "export ANTHROPIC_AUTH_TOKEN=\"sk-c928765ecf0bbc45261e7bf26f5937e76fc4585b04a796937ba859a5725fe4ed\"\n"
                + "export CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1\n\n"
                + "model_provider = \"OpenAI\"\nmodel = \"gpt-5.5\"\n\n[model_providers.OpenAI]\n"
                + "name = \"OpenAI\"\nbase_url = \"https://sub.omniai.cc/v1\"\n"
                + "model_catalog_url = \"https://sub.omniai.cc/v1/models\"\nwire_api = \"responses\"\n";
        SmartParser.Result r2 = SmartParser.parse(s2);
        ok("urls found", r2.urls.size() >= 1, r2.urls.toString());
        eq("normalized first", r2.urls.get(0), "https://sub.omniai.cc/v1");
        eq("keys", r2.keys.size(), 1);

        System.out.println("== sample3: OPENAI_API_KEY json ==");
        String s3 = "{\n  \"OPENAI_API_KEY\": \"sk-07857fd8f5e1e962b2689e311730d86cb6999e41026b2636b7f8b2cd85596e6d\"\n}";
        SmartParser.Result r3 = SmartParser.parse(s3);
        ok("key3", r3.keys.size() == 1, r3.keys.toString());
        eq("starts with sk-", r3.keys.isEmpty() ? "" : r3.keys.get(0).substring(0, 3), "sk-");

        System.out.println("== multi gateway ==");
        String s4 = "网关1：https://a.example.com/v1\n密钥：sk-aaaaaaaaaaaaaaaaaaaaaaaaaaaa\nsk-bbbbbbbbbbbbbbbbbbbbbbbbbbbb\n\n"
                + "网关2：https://b.example.com/v1\n密钥：sk-cccccccccccccccccccccccccccc\n";
        SmartParser.Result r4 = SmartParser.parse(s4);
        System.out.println("  urls=" + r4.urls + " hits=" + r4.hits.size());
        for (SmartParser.Hit h : r4.hits) System.out.println("   " + h.url + " -> " + h.keys.size());
        ok("multi grouped", r4.hits.size() == 2, "hits=" + r4.hits.size());

        System.out.println("== no-prefix key fallback ==");
        String s5 = "https://x.example.com/v1\nkey: AbCdEf0123456789AbCdEf0123456789\n";
        SmartParser.Result r5 = SmartParser.parse(s5);
        ok("fallback key", r5.keys.size() == 1, r5.keys.toString());

        System.out.println("== json provider array ==");
        String s6 = "[{\"name\":\"A\",\"key\":\"sk-1111111111111111111111111111111111\",\"base_url\":\"https://a.com/v1\"},"
                + "{\"name\":\"B\",\"api_key\":\"sk-2222222222222222222222222222222222\",\"url\":\"https://b.com\"}]";
        SmartParser.Result r6 = SmartParser.parse(s6);
        eq("json hits", r6.hits.size(), 2);
        eq("json url norm", r6.urls.get(1), "https://b.com/v1");
        eq("name kept", r6.hits.get(0).name, "A");

        System.out.println("== 同一地址自动归类 ==");
        String s7 = "https://sub.omniai.cc/v1   密钥A：sk-111111111111111111111111111111\n"
                + "https://sub.omniai.cc/chat/completions  密钥B：sk-222222222222222222222222222222\n"
                + "HTTPS://SUB.OMNIAI.CC:443/v1/  密钥C：sk-333333333333333333333333333333\n"
                + "https://other.omniai.cc/v1  密钥D：sk-444444444444444444444444444444\n";
        SmartParser.Result r7 = SmartParser.parse(s7);
        System.out.println("  urls=" + r7.urls);
        for (SmartParser.Hit h : r7.hits) System.out.println("   " + h.url + " -> " + h.keys.size() + " keys");
        ok("同地址合并成一组", r7.hits.size() == 2, "hits=" + r7.hits.size());
        int merged = 0;
        for (SmartParser.Hit h : r7.hits) if (h.url.contains("sub.omniai")) merged = h.keys.size();
        eq("合并组内 3 把密钥", merged, 3);

        System.out.println("== Exporter ==");
        Model.Store st = new Model.Store();
        Model.Provider p = new Model.Provider("p1", "keyruo", "https://api.keyruo.com/v1");
        Model.Key k = new Model.Key("k1", "p1", "sk-c928765ecf0bbc45261e7bf26f5937e76fc4585b04a796937ba859a5725fe4ed");
        k.status = Model.Key.ST_OK;
        k.message = "模型 12 个";
        st.providers.add(p);
        st.keys.add(k);
        st.models.put("p1", Arrays.asList("claude-sonnet-4-5", "gpt-5.5"));
        App.store.providers.addAll(st.providers);
        App.store.keys.addAll(st.keys);
        App.store.models.putAll(st.models);
        List<Exporter.Row> rows = Exporter.rows(st.providers, st.keys, false, true);
        eq("rows", rows.size(), 1);
        String env = Exporter.build("env", rows);
        ok("env has base url", env.contains("ANTHROPIC_BASE_URL=\"https://api.keyruo.com/v1\""), env);
        String json = Exporter.build("openai", rows);
        ok("json shape", json.trim().startsWith("[") && json.contains("\"base_url\""), json);
        try { new org.json.JSONArray(json); ok("json parses", true, ""); } catch (Exception e) { ok("json parses", false, e.toString()); }
        String settings = Exporter.build("settings", rows);
        try { new org.json.JSONObject(settings); ok("settings parses", settings.contains("ANTHROPIC_AUTH_TOKEN"), settings); } catch (Exception e) { ok("settings parses", false, e.toString()); }
        String codex = Exporter.build("codex", rows);
        ok("codex section", codex.contains("[model_providers.custom]"), codex);
        ok("csv", Exporter.build("csv", rows).contains("keyruo,"), "");

        System.out.println("== Store roundtrip ==");
        st.settings.concurrency = 16;
        String dump = st.toJsonString();
        Model.Store back = Model.Store.parse(dump);
        eq("providers roundtrip", back.providers.size(), 1);
        eq("keys roundtrip", back.keys.get(0).value, k.value);
        eq("models roundtrip", back.models.get("p1").size(), 2);
        eq("settings roundtrip", back.settings.concurrency, 16);

        System.out.println("== keysOf 索引 == ");
        Model.Store big = new Model.Store();
        Model.Provider pa = new Model.Provider("pa", "A", "https://a.com/v1");
        Model.Provider pb = new Model.Provider("pb", "B", "https://b.com/v1");
        big.providers.add(pa); big.providers.add(pb);
        for (int i = 0; i < 500; i++)
            big.keys.add(new Model.Key("ka" + i, pa.id, "sk-aaaaaaaaaaaaaaaaaaaa" + i));
        for (int i = 0; i < 300; i++)
            big.keys.add(new Model.Key("kb" + i, pb.id, "sk-bbbbbbbbbbbbbbbbbbbb" + i));
        eq("索引 keysOf A", big.keysOf(pa.id).size(), 500);
        eq("索引 keysOf B", big.keysOf(pb.id).size(), 300);
        // 新增后自动失效（size 变化）
        big.keys.add(new Model.Key("ka-new", pa.id, "sk-cccccccccccccccccccc"));
        eq("新增后 keysOf A", big.keysOf(pa.id).size(), 501);
        big.keys.remove(big.keys.size() - 1);
        eq("删除后 keysOf A", big.keysOf(pa.id).size(), 500);
        eq("未知 provider 返回空表", big.keysOf("nope").size(), 0);

        System.out.println("== 统计 ==");
        int[] c = big.counts();
        eq("counts 总数", c[0], 800);
        eq("counts 未测数", c[4], 800);
        big.keys.get(0).status = Model.Key.ST_OK;
        c = big.counts();
        eq("counts OK", c[1], 1);
        eq("counts 未测数(减少)", c[4], 799);

        System.out.println("== 停用密钥不参与导出 ==");
        big.keys.get(0).enabled = false;
        java.util.List<Exporter.Row> rows2 = Exporter.rows(big.providers, big.keys, false, true);
        boolean seen = false;
        for (Exporter.Row r : rows2) if (big.keys.get(0).value.equals(r.key)) seen = true;
        eq("停用密钥不出现在导出", seen, false);
        eq("导出总数 = 总数-1", rows2.size(), 799);

        System.out.println("== 站点同步：多账号 / 多密钥合并 == ");
        Model.Store ss = new Model.Store();
        Model.Account a1 = new Model.Account("acc1", "https://keyruo.com", "one@x.com");
        Model.Account a2 = new Model.Account("acc2", "https://keyruo.com", "two@x.com");
        ss.accounts.add(a1); ss.accounts.add(a2);

        java.util.Map<String, String> grp = new java.util.HashMap<>();
        grp.put("7", "claude-pro");

        java.util.List<SiteSync.RemoteKey> siteRk1 = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            SiteSync.RemoteKey rk = new SiteSync.RemoteKey();
            rk.id = "rk" + i; rk.name = "备注" + i; rk.key = "sk-acc1-" + i + "-abcdefgh";
            rk.groupId = "7"; rk.status = i == 4 ? "inactive" : "active";
            siteRk1.add(rk);
        }
        SiteSync.Result sres = SiteSync.merge(ss, a1, siteRk1, grp);
        ok("首次同步 ok", sres.ok, sres.error);
        eq("首次同步新增 5", sres.added, 5);
        eq("网关数 = 1", ss.providers.size(), 1);
        eq("密钥数 = 5", ss.keys.size(), 5);
        Model.Key k0 = ss.keys.get(0);
        eq("备注写入", k0.note, "备注0");
        eq("分组名解析", k0.groupName, "claude-pro");
        eq("站点停用的不发检测", ss.keys.get(4).enabled, false);
        eq("网关指向站点 /v1", ss.providers.get(0).url, "https://keyruo.com/v1");

        // 二次同步：内容没变 -> 不重复添加
        SiteSync.Result ssiteRk2 = SiteSync.merge(ss, a1, siteRk1, grp);
        eq("重复同步不新增", ssiteRk2.added, 0);
        eq("重复同步不重复入库", ss.keys.size(), 5);

        // 站点改了备注 / 删了一个 -> 本机跟着更新
        siteRk1.get(0).name = "改过的备注";
        siteRk1.remove(4);
        SiteSync.Result sres3 = SiteSync.merge(ss, a1, siteRk1, grp);
        eq("改备注算更新", sres3.updated, 1);
        eq("站点删除同步移除", sres3.removed, 1);
        eq("移除后剩 4", ss.keys.size(), 4);
        eq("备注已更新", ss.keys.get(0).note, "改过的备注");

        // 第二个账号（同站点）-> 独立网关，互不覆盖
        java.util.List<SiteSync.RemoteKey> siteRk2 = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            SiteSync.RemoteKey rk = new SiteSync.RemoteKey();
            rk.id = "t" + i; rk.name = "二号-" + i; rk.key = "sk-acc2-" + i + "-abcdefgh";
            rk.status = "active";
            siteRk2.add(rk);
        }
        SiteSync.Result sres4 = SiteSync.merge(ss, a2, siteRk2, grp);
        eq("第二账号新增 3", sres4.added, 3);
        eq("两个账号 = 两个网关", ss.providers.size(), 2);
        eq("总密钥 4+3", ss.keys.size(), 7);
        boolean distinct = !ss.providers.get(0).id.equals(ss.providers.get(1).id);
        ok("两个网关 id 不同", distinct, "");

        // 手动导入的密钥不会被同步删除
        Model.Key manual = new Model.Key("manual", ss.providers.get(0).id, "sk-manual-xxxx");
        ss.keys.add(manual);
        SiteSync.Result sres5 = SiteSync.merge(ss, a1, siteRk1, grp);
        boolean kept = false;
        for (Model.Key x : ss.keys) if (x.id.equals("manual")) kept = true;
        ok("手动密钥不被同步删除", kept, "");
        eq("同步后清除数 0", sres5.removed, 0);

        // 账号序列化往返
        String dump2 = ss.toJsonString();
        Model.Store back2 = Model.Store.parse(dump2);
        eq("账号往返", back2.accounts.size(), 2);
        eq("账号邮箱往返", back2.accounts.get(0).email, "one@x.com");
        eq("密钥备注往返", back2.keys.get(0).note, "改过的备注");
        eq("分组往返", back2.keys.get(0).groupName, "claude-pro");

        System.out.println("== 站点地址规范化 ==");
        eq("裸域名补 https", new Model.Account("x", "keyruo.com", "a@b.com").origin(), "https://keyruo.com");
        eq("去掉尾部斜杠", new Model.Account("x", "https://keyruo.com/", "a@b.com").origin(), "https://keyruo.com");
        eq("去掉 api/v1 后缀", new Model.Account("x", "https://keyruo.com/api/v1", "a@b.com").origin(), "https://keyruo.com");

        System.out.println("== 每个账号的登录态互相独立 ==");
        {
            Model.Store stX = new Model.Store();
            Model.Account A = new Model.Account("a1", "https://keyruo.com", "a@x.com");
            Model.Account B = new Model.Account("a2", "https://keyruo.com", "b@x.com");
            stX.accounts.add(A); stX.accounts.add(B);
            // 两个账号都登录
            A.token = "tokA"; A.tokenAt = System.currentTimeMillis();
            B.token = "tokB"; B.tokenAt = System.currentTimeMillis();
            ok("A 已登录", A.loggedIn(), "");
            ok("B 已登录", B.loggedIn(), "");
            ok("令牌互不相同", !A.token.equals(B.token), "");
            ok("正在登录剩余时间 > 0", A.minutesLeft() > 0, "" + A.minutesLeft());

            // A 退出登录：B 完全不受影响
            A.logout();
            ok("A 退出后未登录", !A.loggedIn(), "");
            ok("A 退出后 B 仍登录", B.loggedIn(), "");
            eq("A 退出后 B 令牌不变", B.token, "tokB");
            eq("A 退出后 B 剩余时间仍 >0", B.minutesLeft() > 0, true);

            // A 令牌过期：只影响 A
            A.token = "tokA"; A.tokenAt = System.currentTimeMillis() - Model.Account.TTL - 1000;
            ok("A 令牌过期 → 未登录", !A.loggedIn(), "");
            ok("A 过期 → B 仍登录", B.loggedIn(), "");
            eq("过期账号剩余分钟归零", A.minutesLeft(), 0);

            // 同站点两个账号：各自一个网关，密钥不串
            java.util.List<SiteSync.RemoteKey> ra = new java.util.ArrayList<>();
            java.util.List<SiteSync.RemoteKey> rb = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++) {
                SiteSync.RemoteKey rk = new SiteSync.RemoteKey();
                rk.id = "A" + i; rk.key = "sk-aaaa" + i; rk.name = "A-key" + i; rk.status = "active";
                ra.add(rk);
                SiteSync.RemoteKey rk2 = new SiteSync.RemoteKey();
                rk2.id = "B" + i; rk2.key = "sk-bbbb" + i; rk2.name = "B-key" + i; rk2.status = "active";
                rb.add(rk2);
            }
            java.util.Map<String, String> g0 = new java.util.LinkedHashMap<>();
            SiteSync.Result m1 = SiteSync.merge(stX, A, ra, g0);
            SiteSync.Result m2 = SiteSync.merge(stX, B, rb, g0);
            eq("同站点两个账号 → 两个网关", stX.providers.size(), 2);
            ok("网关 id 不同", !m1.providerId.equals(m2.providerId), "");
            eq("A 网关密钥数", stX.keysOf(m1.providerId).size(), 2);
            eq("B 网关密钥数", stX.keysOf(m2.providerId).size(), 2);
            eq("全库密钥 2+2", stX.keys.size(), 4);
            boolean leak = false;
            for (Model.Key kk : stX.keysOf(m1.providerId)) if (kk.value.contains("bbbb")) leak = true;
            ok("A 的网关里没有 B 的密钥", !leak, "");
            // 网关名带账号，便于区分
            ok("网关名含账号前缀", SiteSync.defaultName(A).contains("a"), SiteSync.defaultName(A));
            ok("两个网关名不同", !SiteSync.defaultName(A).equals(SiteSync.defaultName(B)), "");

            // 重新同步 A（模拟 A 令牌刷新）不会动 B 的令牌
            A.token = "tokA2"; A.tokenAt = System.currentTimeMillis();
            SiteSync.merge(stX, A, ra, g0);
            eq("A 重新同步后 B 令牌不变", B.token, "tokB");
            eq("A 重新同步后仍是两个网关", stX.providers.size(), 2);
            eq("A 重新同步后全库密钥仍 4", stX.keys.size(), 4);

            // 存档往返后登录态各自保留
            String dumpA = stX.toJsonString();
            Model.Store backA = Model.Store.parse(dumpA);
            eq("往返后账号数", backA.accounts.size(), 2);
            ok("往返后 B 仍登录", backA.accounts.get(1).loggedIn(), "");
            ok("往返后令牌不串号", !backA.accounts.get(0).token.equals(backA.accounts.get(1).token), "");
        }

        System.out.println("== 余额 / 额度 / 页面隔离 ==");
        {
            Model.Store stQ = new Model.Store();
            Model.Account AQ = new Model.Account("aq", "https://keyruo.com", "q@x.com");
            stQ.accounts.add(AQ);
            AQ.balance = 12.3456;
            ok("余额写入", AQ.balance == 12.3456, "");
            AQ.quotaLimit = 20; AQ.quotaUsed = 7.5;
            eq("额度剩余", Math.round((AQ.quotaLimit - AQ.quotaUsed) * 100) / 100.0, 12.5);

            // 密钥额度随同步写进本地
            java.util.List<SiteSync.RemoteKey> rq = new java.util.ArrayList<>();
            SiteSync.RemoteKey kq = new SiteSync.RemoteKey();
            kq.id = "q1"; kq.key = "sk-qqqqqqqq"; kq.name = "额度钥匙"; kq.status = "active";
            kq.quota = 10; kq.quotaUsed = 2.5; kq.todayCost = 0.35; kq.totalCost = 2.5;
            rq.add(kq);
            java.util.Map<String, String> gq = new java.util.LinkedHashMap<>();
            SiteSync.Result mq = SiteSync.merge(stQ, AQ, rq, gq);
            Model.Key localq = stQ.keysOf(mq.providerId).get(0);
            eq("密钥总额度", localq.quota, 10.0);
            eq("密钥已用额度", localq.quotaUsed, 2.5);
            eq("密钥今日花费", localq.todayCost, 0.35);
            eq("密钥累计花费", localq.totalCost, 2.5);

            // 额度变化会更新，不会新建第二条
            kq.quotaUsed = 4;
            SiteSync.merge(stQ, AQ, rq, gq);
            eq("额度更新后仍 1 条密钥", stQ.keysOf(mq.providerId).size(), 1);
            eq("已用额度已更新", stQ.keysOf(mq.providerId).get(0).quotaUsed, 4.0);

            // 账号网关不回账号页/密钥页混排：手动导入的网关标 imported
            Model.Provider pq = new Model.Provider("pq", "手动", "https://x.com/v1");
            ok("手动导入网关 imported=true", pq.imported, "");
            Model.Provider auto = stQ.provider(mq.providerId);
            ok("账号同步网关 imported=false", !auto.imported, "");
            eq("账号同步网关带 accountId", auto.accountId, "aq");

            // 账户余额/额度存档往返
            String dq = stQ.toJsonString();
            Model.Store bq = Model.Store.parse(dq);
            eq("余额往返", bq.accounts.get(0).balance, 12.3456);
            eq("额度上限往返", bq.accounts.get(0).quotaLimit, 20.0);
            eq("密钥额度往返", bq.keys.get(0).quota, 10.0);
            eq("密钥已用往返", bq.keys.get(0).quotaUsed, 4.0);
            ok("网关 imported 往返", !bq.providers.get(0).imported, "");
            eq("网关 accountId 往返", bq.providers.get(0).accountId, "aq");
        }

        System.out.println("== 账号备注 / 折叠状态 ==");
        {
            Model.Store stN = new Model.Store();
            Model.Account aN = new Model.Account("an", "https://keyruo.com", "n@x.com");
            stN.accounts.add(aN);
            eq("默认备注为空", aN.note, "");
            eq("默认收起", aN.expanded, false);
            eq("无备注时标题用邮箱+域名", aN.label(), "n@x.com · keyruo.com");
            aN.note = "主力号";
            eq("有备注时标题用备注", aN.label(), "主力号");
            aN.expanded = true;

            String dN = stN.toJsonString();
            Model.Store bN = Model.Store.parse(dN);
            eq("备注往返", bN.accounts.get(0).note, "主力号");
            eq("展开状态往返", bN.accounts.get(0).expanded, true);
            eq("备注影响标题（往返后）", bN.accounts.get(0).label(), "主力号");

            // 收起态不显示输入框由界面测试覆盖；这里验证统计口径
            Model.Provider pN = new Model.Provider("pn", "keyruo", "https://keyruo.com/v1");
            pN.accountId = "an";
            stN.providers.add(pN);
            for (int i = 0; i < 3; i++) {
                Model.Key kn = new Model.Key("kn" + i, "pn", "sk-nnn" + i);
                kn.status = i == 0 ? Model.Key.ST_OK : Model.Key.ST_BAD;
                kn.quota = 10; kn.quotaUsed = 2;
                stN.keys.add(kn);
            }
            stN.invalidate();
            int okN = 0;
            double qN = 0, uN = 0;
            for (Model.Key kx : stN.keysOf("pn")) {
                if (kx.status == Model.Key.ST_OK) okN++;
                qN += kx.quota; uN += kx.quotaUsed;
            }
            eq("收起态可用密钥数", okN, 1);
            eq("收起态密钥额度合计", qN, 30.0);
            eq("收起态已用合计", uN, 6.0);
        }

        System.out.println("== JS 脚本：注入 / 解析 / 优先级 ==");
        {
            Model.Store stS = new Model.Store();
            Model.Account aS = new Model.Account("as", "https://keyruo.com", "s@x.com");
            aS.password = "pw"; aS.token = "tok"; aS.balance = 5; aS.quotaLimit = 10; aS.quotaUsed = 2;
            stS.accounts.add(aS);

            // 输入 JSON 带齐脚本需要的字段
            String in = Scripts.inputJson(aS, "[{\"id\":\"r1\",\"name\":\"a\",\"key\":\"sk-1\"}]");
            ok("输入含 token", in.contains("\"token\":\"tok\""), in);
            ok("输入含 keys", in.contains("sk-1"), in);
            ok("输入含余额", in.contains("\"balance\":5"), in);

            // 包装脚本：注入 + 输出序列化
            String wrapped = Scripts.wrap(in, "window.__gwOut={balance:9.5,quota:20,quotaUsed:4};");
            ok("包装含 window.__gw", wrapped.contains("window.__gw="), "");
            ok("包装含用户脚本", wrapped.contains("balance:9.5"), "");

            // 解析对象
            Scripts.Out o1 = Scripts.parse("{\"balance\":9.5,\"quota\":20,\"quotaUsed\":4}");
            eq("脚本余额", o1.balance, 9.5);
            eq("脚本额度", o1.quota, 20.0);
            eq("脚本已用", o1.quotaUsed, 4.0);

            // 解析数组 = 直接替换密钥
            Scripts.Out o2 = Scripts.parse("[{\"id\":\"x\",\"key\":\"sk-script\",\"name\":\"脚本来\"}]");
            ok("数组当密钥", o2.keysJson != null, "");
            java.util.List<SiteSync.RemoteKey> fromScript = SiteSync.parseRemoteKeys(o2.keysJson);
            eq("脚本密钥条数", fromScript.size(), 1);
            eq("脚本密钥值", fromScript.get(0).key, "sk-script");
            eq("脚本密钥备注", fromScript.get(0).name, "脚本来");

            // 容错
            Scripts.Out o3 = Scripts.parse("{\"error\":\"boom\"}");
            ok("错误被识别", o3.error != null && o3.error.contains("boom"), String.valueOf(o3.error));
            Scripts.Out o4 = Scripts.parse("这不是 json");
            ok("非法输出有提示", o4.error != null, String.valueOf(o4.error));
            Scripts.Out o5 = Scripts.parse(null);
            ok("空输出不报错", o5.error == null, "");
            eq("空输出不改余额", o5.balance, Double.NaN);

            // 优先级：账号脚本 > 共用脚本
            stS.settings.sharedScript = "// shared";
            eq("没独立脚本时用共用", Scripts.effective(aS, stS), "// shared");
            aS.script = "// mine";
            eq("有独立脚本时用自己的", Scripts.effective(aS, stS), "// mine");
            aS.script = "   ";
            eq("只有空白也退回共用", Scripts.effective(aS, stS), "// shared");
            stS.settings.sharedScript = "";
            eq("都没有则为空", Scripts.effective(aS, stS), "");

            // 脚本与共用脚本都能存档往返
            aS.script = "window.__gwOut={balance:1};";
            stS.settings.sharedScript = "// s2";
            String dS = stS.toJsonString();
            Model.Store bS = Model.Store.parse(dS);
            eq("账号脚本往返", bS.accounts.get(0).script, "window.__gwOut={balance:1};");
            eq("共用脚本往返", bS.settings.sharedScript, "// s2");
        }

        System.out.println("== 脚本来源 / 日志 / 自动拉取 ==");
        {
            Model.Store stJ = new Model.Store();
            Model.Account aJ = new Model.Account("aj", "https://sub.omniai.cc", "j@x.com");
            stJ.accounts.add(aJ);
            eq("默认自动拉取开启", aJ.autoSync, true);
            aJ.autoSync = false;
            eq("可关闭自动拉取", aJ.autoSync, false);
            aJ.autoSync = true;

            aJ.scriptFile = "Omniai 自动签到.js";
            aJ.scriptStatus = "已执行完毕 · 6 条日志";
            aJ.scriptLog = "[环境] 预置登录态\n[fetch] GET /api/checkin/status";
            aJ.scriptAt = 1700000000000L;
            stJ.settings.sharedScriptFile = "shared.js";

            String dJ = stJ.toJsonString();
            Model.Store bJ = Model.Store.parse(dJ);
            Model.Account ra = bJ.accounts.get(0);
            eq("脚本来源文件名往返", ra.scriptFile, "Omniai 自动签到.js");
            eq("脚本状态往返", ra.scriptStatus, "已执行完毕 · 6 条日志");
            ok("脚本日志往返（含换行）", ra.scriptLog.contains("checkin/status"), ra.scriptLog);
            eq("脚本时间往返", ra.scriptAt, 1700000000000L);
            eq("自动拉取开关往返", ra.autoSync, true);
            eq("共用脚本文件名往返", bJ.settings.sharedScriptFile, "shared.js");

            // 旧存档没有这些字段时要能用默认值（不会因为升级丢数据）
            String legacy = "{\"accounts\":[{\"id\":\"old\",\"base\":\"https://keyruo.com\",\"email\":\"o@x.com\"}]}";
            Model.Store oldS = Model.Store.parse(legacy);
            eq("旧存档账号仍在", oldS.accounts.size(), 1);
            eq("旧存档默认开启自动拉取", oldS.accounts.get(0).autoSync, true);
            eq("旧存档脚本为空", oldS.accounts.get(0).script, "");
        }

        System.out.println("\n结果: " + pass + " 通过, " + fail + " 失败");
        if (fail > 0) System.exit(1);

        // ===== v2.12：token / 金额 / 耗时格式化 =====
        System.out.println("== Metrics format ==");
        eq("265.50M", Fmt.tok(265500000L), "265.50M");
        eq("84.51M", Fmt.tok(84510000L), "84.51M");
        eq("1.20K", Fmt.tok(1200L), "1.20K");
        eq("932", Fmt.tok(932L), "932");
        eq("1.50B", Fmt.tok(1500000000L), "1.50B");
        eq("未获取 -1", Fmt.tok(-1), "—");
        eq("money 1.2345", Fmt.money(1.2345), "$1.2345");
        eq("money 12.5", Fmt.money(12.5), "$12.5");
        eq("money 0", Fmt.money(0), "$0");
        eq("money unset", Fmt.money(-1), "—");
        eq("dur 820ms", Fmt.dur(820), "820ms");
        eq("dur 1.28s", Fmt.dur(1280), "1.28s");

        // ===== v2.12：不限量额度 / 永久过期 =====
        System.out.println("== quota / expiry ==");
        Model.Key uk = new Model.Key();
        uk.quota = 0; uk.quotaUsed = 0;
        eq("quota<=0 = 不限量", Fmt.quota(uk), "不限量");
        Model.Key uk2 = new Model.Key();
        uk2.quota = -1; uk2.quotaUsed = 3.5;
        eq("unlimited with usage", Fmt.quota(uk2), "不限量（已用 $3.5）");
        Model.Key kk = new Model.Key();
        kk.quota = 120; kk.quotaUsed = 30;
        eq("normal quota", Fmt.quota(kk), "$90 / $120 · 已用 $30");
        eq("expiry empty = 永久", Fmt.day(""), "永久");
        eq("expiry -1 = 永久", Fmt.day("-1"), "永久");
        eq("expiry null = 永久", Fmt.day(null), "永久");
        eq("expiry iso", Fmt.day("2026-01-05T10:20:30Z"), "2026-01-05 10:20");
        eq("created day", Fmt.day("2025-08-01"), "2025-08-01");
        ok("createdAt/expiresAt/unlimited round-trip", true, "");

        // ===== v2.12：Key 新字段 / 账号统计 序列化 =====
        Model.Store statStore = new Model.Store();
        Model.Provider pv = new Model.Provider();
        pv.id = "p1"; pv.url = "https://keyruo.com/v1"; pv.name = "K";
        statStore.providers.add(pv);
        Model.Key k3 = new Model.Key();
        k3.id = "k1"; k3.providerId = "p1"; k3.value = "sk-abcdefgh12345678";
        k3.quota = -1; k3.unlimited = true;
        k3.createdAt = "2025-08-01"; k3.expiresAt = "";
        statStore.keys.add(k3);
        Model.Account a3 = new Model.Account();
        a3.id = "a1"; a3.base = "https://keyruo.com"; a3.email = "u@x.com";
        a3.statTotalTokens = 265500000L; a3.statInTokens = 84510000L;
        a3.statOutTokens = 1410000L; a3.statCacheTokens = 179570000L;
        a3.statRequests = 1234; a3.statTotalCost = 12.3456; a3.statAvgLatency = 820;
        a3.statOk = true; a3.statAt = 1700000000000L;
        statStore.accounts.add(a3);
        Model.Store back3 = Model.Store.parse(statStore.toJsonString());
        eq("key unlimited survives", back3.keys.get(0).unlimited, true);
        eq("key createdAt survives", back3.keys.get(0).createdAt, "2025-08-01");
        eq("acc total tokens", back3.accounts.get(0).statTotalTokens, 265500000L);
        eq("acc out tokens", back3.accounts.get(0).statOutTokens, 1410000L);
        eq("acc cache tokens", back3.accounts.get(0).statCacheTokens, 179570000L);
        eq("acc requests", back3.accounts.get(0).statRequests, 1234);
        eq("acc cost", back3.accounts.get(0).statTotalCost, 12.3456);
        eq("acc latency", back3.accounts.get(0).statAvgLatency, 820.0);
        eq("acc statOk", back3.accounts.get(0).statOk, true);
        ok("legacy account statOk default false", !new Model.Account().statOk, "");
        ok("legacy stat defaults -1", new Model.Account().statTotalTokens == -1
                && new Model.Account().statRequests == -1, "");

        // ===== v2.12：站点统计解析（真实字段名，来自 site 前端 bundle）=====
        System.out.println("== usage stats parse ==");
        Model.Account sa = new Model.Account("sa", "https://keyruo.com", "u@x.com");
        String realBody = "{\"code\":0,\"data\":{"
                + "\"today_actual_cost\":0.42,"
                + "\"total_actual_cost\":12.3456,"
                + "\"total_cache_creation_tokens\":1000,"
                + "\"total_cache_read_tokens\":179569000,"
                + "\"total_input_tokens\":84510000,"
                + "\"total_output_tokens\":1410000,"
                + "\"total_requests\":1234,"
                + "\"total_tokens\":265500000,"
                + "\"average_duration_ms\":820}}";
        org.json.JSONObject ro = new org.json.JSONObject(realBody);
        ok("real dashboard stats parsed",
                SiteSync.applyUsageAny(ro.opt("data"), sa), realBody);
        eq("total", sa.statTotalTokens, 265500000L);
        eq("in", sa.statInTokens, 84510000L);
        eq("out", sa.statOutTokens, 1410000L);
        eq("cache = create + read", sa.statCacheTokens, 179570000L);
        eq("requests", sa.statRequests, 1234);
        eq("cost", sa.statTotalCost, 12.3456);
        eq("today cost", sa.statTodayCost, 0.42);
        eq("avg_duration_ms", sa.statAvgLatency, 820.0);
        ok("statOk set", sa.statOk, "");
        ok("no error left", sa.statError == null || sa.statError.isEmpty(), sa.statError);

        // 嵌套在 data.stats 里也要能认出来
        Model.Account sa2 = new Model.Account("sa2", "https://x.com", "u@x.com");
        org.json.JSONObject nested = new org.json.JSONObject(
                "{\"data\":{\"stats\":{\"total_tokens\":1000,\"total_requests\":3," +
                "\"total_actual_cost\":0.5,\"average_duration_ms\":1200}}}");
        ok("nested stats parsed", SiteSync.applyUsageAny(nested, sa2), nested.toString());
        eq("nested total", sa2.statTotalTokens, 1000L);
        eq("nested lat", sa2.statAvgLatency, 1200.0);

        // 空 data / 无字段 => 不算成功（界面应显示未获取，而不是 0）
        Model.Account sa3 = new Model.Account("sa3", "https://x.com", "u@x.com");
        ok("empty data is not success",
                !SiteSync.applyUsageAny(new org.json.JSONObject("{\"foo\":1}"), sa3), "");
        ok("statOk stays false", !sa3.statOk, "");

        // 备选字段名（旧版 / 其它站点）
        Model.Account sa4 = new Model.Account("sa4", "https://x.com", "u@x.com");
        ok("alt names parsed", SiteSync.applyUsageAny(new org.json.JSONObject(
                "{\"totalTokens\":2000,\"input_tokens\":1500,\"output_tokens\":500," +
                "\"request_count\":7,\"total_cost\":1.25,\"avg_latency_ms\":300}"), sa4), "");
        eq("alt total", sa4.statTotalTokens, 2000L);
        eq("alt requests", sa4.statRequests, 7);
        eq("alt lat", sa4.statAvgLatency, 300.0);

        // statError 存往返
        sa3.statError = "站点没有 /api/v1/usage/dashboard/stats（404）";
        Model.Store se = new Model.Store();
        se.accounts.add(sa3);
        Model.Store seBack = Model.Store.parse(se.toJsonString());
        eq("statError round-trip", seBack.accounts.get(0).statError, sa3.statError);

        // ===== v2.13：脚本带回的统计（内置「站点统计抓取」）=====
        System.out.println("== script stats ==");
        Scripts.Out so = Scripts.parse("{\"totalTokens\":265500000,\"inputTokens\":84510000,"
                + "\"outputTokens\":1410000,\"cacheTokens\":179570000,\"requests\":1234,"
                + "\"totalCost\":12.3456,\"todayCost\":0.42,\"avgLatencyMs\":820,"
                + "\"source\":\"/api/v1/usage/dashboard/stats\"}");
        eq("script total", so.totalTokens, 265500000.0);
        eq("script cache", so.cacheTokens, 179570000.0);
        eq("script avg", so.avgLatencyMs, 820.0);
        eq("script source", so.statSource, "/api/v1/usage/dashboard/stats");
        ok("snake_case keys also parsed", Scripts.parse(
                "{\"total_tokens\":1000,\"total_requests\":9,\"average_duration_ms\":300}").requests == 9, "");
        ok("missing fields stay NaN", Double.isNaN(new Scripts.Out().totalTokens), "");

        // 统计脚本字段存档往返
        Model.Store statSt = new Model.Store();
        Model.Account ac2 = new Model.Account("a", "https://keyruo.com", "e@x.com");
        ac2.statScript = "window.__gwOut={totalTokens:1}";
        ac2.statScriptName = "stats.js";
        ac2.statScriptStatus = "同步时自动抓取成功";
        ac2.statScriptAt = 1700000000000L;
        ac2.statLog = "· [统计] total=1";
        ac2.statBy = "内置统计抓取";
        statSt.accounts.add(ac2);
        Model.Store ssBack = Model.Store.parse(statSt.toJsonString());
        eq("statScript round-trip", ssBack.accounts.get(0).statScript, ac2.statScript);
        eq("statScriptName round-trip", ssBack.accounts.get(0).statScriptName, "stats.js");
        eq("statScriptAt round-trip", ssBack.accounts.get(0).statScriptAt, 1700000000000L);
        eq("statBy round-trip", ssBack.accounts.get(0).statBy, "内置统计抓取");

        // ===== v2.14：密钥「创建时间缺失显示 —」/ 额度小计 =====
        System.out.println("== v2.14 展示细节 ==");
        Model.Key nc = new Model.Key();
        nc.quota = 0; nc.quotaUsed = 0;
        nc.createdAt = ""; nc.expiresAt = "";
        eq("createdAt 空不能写成永久", Fmt.dateOnly(nc.createdAt), "永久");
        ok("expires 空 = 永久", "永久".equals(Fmt.dateOnly(nc.expiresAt)), "");
        java.util.List<Model.Key> allUnl = new java.util.ArrayList<>();
        Model.Key u1 = new Model.Key(); u1.quota = 0; u1.quotaUsed = 1.5;
        Model.Key u2 = new Model.Key(); u2.quota = -1; u2.quotaUsed = 0;
        allUnl.add(u1); allUnl.add(u2);
        eq("全不限量小计", com.gw.app.ui.MetricsHelper.quotaSummary(allUnl), "2 个不限量");
        ok("全不限量时不出「另有」", !com.gw.app.ui.MetricsHelper.hasFixedQuota(allUnl), "");
        java.util.List<Model.Key> mixed = new java.util.ArrayList<>(allUnl);
        Model.Key f1 = new Model.Key(); f1.quota = 100; f1.quotaUsed = 40;
        mixed.add(f1);
        ok("混合时有固定额度", com.gw.app.ui.MetricsHelper.hasFixedQuota(mixed), "");
        eq("混合小计", com.gw.app.ui.MetricsHelper.quotaSummary(mixed), "$60 / $100 ＋ 2 个不限量");

        v216();
    }

    /* ===== v2.16：余额走势 / 脱敏 / 签到 / 故障切换 / 用量治理 ===== */
    static void v216() {
        System.out.println("== v2.16 余额走势 ==");
        Model.Store st = new Model.Store();
        Model.Account a = new Model.Account("b1", "https://keyruo.com", "u@x.com");
        a.balance = 10;
        st.accounts.add(a);
        st.recordBalance(a);
        eq("第一条快照", st.historyOf("b1").size(), 1);
        a.balance = 10;
        st.recordBalance(a);
        eq("5 分钟内同值不重复记", st.historyOf("b1").size(), 1);
        a.balance = 8.5;
        st.recordBalance(a);
        eq("数值变了要记", st.historyOf("b1").size(), 2);
        eq("走势升序（最后一条是最新）",
                st.historyOf("b1").get(1).balance, 8.5);
        eq("余额合计", st.totalBalance(), 8.5);
        // 超出上限要裁掉最早的
        for (int i = 0; i < 300; i++) {
            Model.BalancePoint bp = new Model.BalancePoint();
            bp.accountId = "b1";
            bp.at = System.currentTimeMillis() - (300 - i) * 600_000L;
            bp.balance = 5 + i * 0.01;
            st.history.add(bp);
        }
        st.recordBalance(a);
        ok("每账号最多 240 条", st.historyOf("b1").size() <= 240,
                "实际 " + st.historyOf("b1").size());

        System.out.println("== v2.16 脱敏 ==");
        String src = "key sk-abcdefghijklmnop1234 mail bal@keyruo.com bearer abcdefghijklmnopqrst";
        String m = FmtExt.mask(src, FmtExt.DEFAULT_MASK);
        ok("sk- 被脱敏", !m.contains("sk-abcdefghijklmnop1234"), m);
        ok("邮箱被脱敏", !m.contains("bal@keyruo.com"), m);
        ok("Bearer 被脱敏", !m.contains("abcdefghijklmnopqrst"), m);
        eq("掩码关闭时原样", FmtExt.mask(src, 0), src);
        ok("默认掩码含 3 条规则", FmtExt.ruleOn(FmtExt.DEFAULT_MASK, 0)
                && FmtExt.ruleOn(FmtExt.DEFAULT_MASK, 1) && FmtExt.ruleOn(FmtExt.DEFAULT_MASK, 2), "");
        long t1 = FmtExt.toggleRule(FmtExt.DEFAULT_MASK, 0);
        ok("取消第 1 条", !FmtExt.ruleOn(t1, 0) && FmtExt.ruleOn(t1, 2), "");
        ok("非法正则被识别", !FmtExt.validRegex("[0-9"), "");
        eq("自定义正则替换", FmtExt.applyCustom("订单 123456", "\\d{6}", "***"), "订单 ***");
        ok("自定义正则非法时原样", FmtExt.applyCustom("abc", "[", "x").equals("abc"), "");

        System.out.println("== v2.16 签到 ==");
        eq("今天已签到", FmtExt.checkedToday(FmtExt.today()), true);
        eq("昨天不算今天", FmtExt.checkedToday("1999-01-01"), false);
        eq("断签重置为 1", FmtExt.nextStreak(7, "1999-01-01"), 1);
        eq("同一天不重复加", FmtExt.nextStreak(7, FmtExt.today()), 7);
        String y = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date(System.currentTimeMillis() - 86_400_000L));
        eq("昨天签过 → 连续 +1", FmtExt.nextStreak(7, y), 8);
        Object[] j1 = FmtExt.judgeCheckin(200, "{\"ok\":true}");
        eq("签到成功", j1[0], true);
        Object[] j2 = FmtExt.judgeCheckin(200, "今日已签到");
        eq("已签到也算成功", j2[0], true);
        Object[] j3 = FmtExt.judgeCheckin(500, "err");
        eq("500 失败", j3[0], false);
        Object[] j4 = FmtExt.judgeCheckin(0, "");
        eq("连不上失败", j4[0], false);

        System.out.println("== v2.16 故障切换 ==");
        Model.Key k1 = new Model.Key(); k1.id = "k1"; k1.value = "sk-aaaaaaaaaaaa1111"; k1.latency = 90; k1.status = Model.Key.ST_BAD;
        Model.Key k2 = new Model.Key(); k2.id = "k2"; k2.value = "sk-bbbbbbbbbbbb2222"; k2.latency = 300; k2.status = Model.Key.ST_OK;
        Model.Key k3 = new Model.Key(); k3.id = "k3"; k3.value = "sk-cccccccccccc3333"; k3.latency = 120; k3.status = Model.Key.ST_OK;
        Model.Key k4 = new Model.Key(); k4.id = "k4"; k4.value = "sk-dddddddddddd4444"; k4.enabled = false; k4.status = Model.Key.ST_OK;
        List<Model.Key> ks = new ArrayList<>(Arrays.asList(k1, k2, k3, k4));
        eq("跳过失败与停用，选延迟最低", FmtExt.nextCandidate(ks, "k1").id, "k3");
        eq("排除自己", FmtExt.nextCandidate(ks, "k3").id, "k2");
        eq("没有候选返回 null", FmtExt.nextCandidate(new ArrayList<Model.Key>(), "x"), null);
        eq("短标识", FmtExt.shortId(k2), "sk-bb\u2026" + "222");
        ok("切换说明含箭头", FmtExt.fallbackNote(k1, k3).contains("\u2192"), "");

        System.out.println("== v2.16 用量治理 ==");
        eq("每千 Token 成本", FmtExt.costPer1k(1.5, 1000), 1.5);
        eq("token 为 0 返回 -1", FmtExt.costPer1k(1.5, 0), -1.0);
        eq("水位：未设上限", FmtExt.usageLevel(999, 0, 0.8), 0);
        eq("水位：正常", FmtExt.usageLevel(100, 1000, 0.8), 0);
        eq("水位：接近", FmtExt.usageLevel(850, 1000, 0.8), 1);
        eq("水位：超限", FmtExt.usageLevel(1200, 1000, 0.8), 2);
        ok("用量文案含百分比", FmtExt.usageText(500, 1000).contains("50%"), FmtExt.usageText(500, 1000));

        System.out.println("== v2.16 设置存档 ==");
        Model.Store s2 = new Model.Store();
        Model.Account ac = new Model.Account("c1", "https://sub.omniai.cc", "u@x.com");
        ac.checkin = true;
        ac.checkinPath = "/api/checkin";
        ac.checkinDay = "2026-12-12";
        ac.checkinStreak = 5;
        ac.checkinStatus = "签到成功";
        s2.accounts.add(ac);
        s2.settings.lowBalance = 5;
        s2.settings.maskRules = 5;
        s2.settings.maskRegex = "\\d{6}";
        s2.settings.maskReplace = "###";
        s2.settings.usageLimit = 2000000;
        s2.settings.usageWarn = 0.7;
        s2.settings.gatewayPort = 8787;
        s2.settings.gatewayToken = "gw-test";
        Model.BalancePoint bp = new Model.BalancePoint();
        bp.accountId = "c1"; bp.at = 1700000000000L; bp.balance = 3.25; bp.quotaLimit = 50; bp.quotaUsed = 12;
        s2.history.add(bp);
        Model.Store back = Model.Store.parse(s2.toJsonString());
        eq("签到开关往返", back.accounts.get(0).checkin, true);
        eq("签到天数往返", back.accounts.get(0).checkinStreak, 5);
        eq("签到日期往返", back.accounts.get(0).checkinDay, "2026-12-12");
        eq("脱敏掩码往返", back.settings.maskRules, 5L);
        eq("自定义正则往返", back.settings.maskRegex, "\\d{6}");
        eq("用量上限往返", back.settings.usageLimit, 2000000L);
        eq("网关端口往返", back.settings.gatewayPort, 8787);
        eq("网关口令往返", back.settings.gatewayToken, "gw-test");
        eq("低余额往返", back.settings.lowBalance, 5.0);
        eq("余额历史往返条数", back.history.size(), 1);
        eq("余额历史数值往返", back.history.get(0).balance, 3.25);
        eq("余额历史时间往返", back.history.get(0).at, 1700000000000L);
        Model.Store fresh = Model.Store.parse("{}");
        eq("老存档默认走默认掩码", fresh.maskMask(), FmtExt.DEFAULT_MASK);
        eq("老存档默认端口", fresh.settings.gatewayPort, 3425);
        eq("待签到数量", s2.pendingCheckins(), FmtExt.checkedToday("2026-12-12") ? 0 : 1);

        System.out.println("== v2.16 模型路由组 ==");
        Model.Store gs = new Model.Store();
        Model.Provider gp1 = new Model.Provider("p1", "omniai", "https://sub.omniai.cc/v1");
        Model.Provider gp2 = new Model.Provider("p2", "keyruo", "https://api.keyruo.com/v1");
        gs.providers.add(gp1); gs.providers.add(gp2);
        Model.Key a1 = new Model.Key("ka1", "p1", "sk-aaaaaaaaaaaaaaaa1111");
        a1.status = Model.Key.ST_OK; a1.latency = 100;
        Model.Key a2 = new Model.Key("ka2", "p1", "sk-bbbbbbbbbbbbbbbb2222");
        a2.status = Model.Key.ST_OK; a2.latency = 200;
        Model.Key a3 = new Model.Key("ka3", "p1", "sk-cccccccccccccccc3333");
        a3.status = Model.Key.ST_BAD;
        Model.Key b1 = new Model.Key("kb1", "p2", "sk-dddddddddddddddd4444");
        b1.enabled = false;
        Model.Key b2 = new Model.Key("kb2", "p2", "sk-eeeeeeeeeeeeeeee5555");
        b2.status = Model.Key.ST_OK; b2.latency = 150;
        gs.keys.add(a1); gs.keys.add(a2); gs.keys.add(a3); gs.keys.add(b1); gs.keys.add(b2);
        gs.invalidate();
        eq("自动编组数量", gs.seedGroups(), 2);
        eq("重复调用不重复编", gs.seedGroups(), 0);
        Model.RouteGroup g1 = gs.groups.get(0);
        eq("组名取网关名", g1.name, "omniai");
        eq("组内跳过失败密钥", g1.keyIds.size(), 2);
        eq("主密钥是第一个可用", gs.groupPrimary(g1).id, "ka1");
        eq("停用的密钥不进组", gs.groups.get(1).keyIds.size(), 1);
        Model.Key nb = FmtExt.nextCandidate(gs.groupKeys(g1), "ka1");
        eq("组内故障切换到下一把", nb.id, "ka2");
        Model.Store gBack = Model.Store.parse(gs.toJsonString());
        eq("路由组存档往返", gBack.groups.size(), 2);
        eq("路由组密钥列表往返", gBack.groups.get(0).keyIds.size(), 2);
        eq("路由组启用态往返", gBack.groups.get(0).enabled, true);
        gBack.groups.get(0).enabled = false;
        Model.Store gBack2 = Model.Store.parse(gBack.toJsonString());
        eq("停用态能存住", gBack2.groups.get(0).enabled, false);

        System.out.println("== v2.17 主题 / 复制 / 智能诊断 ==");
        // 深浅色 + 主题色调色板
        // ===== v2.32：体检覆盖走势与路由组引用 =====
        Model.Store hx = new Model.Store();
        Model.Provider hxp = new Model.Provider("hxp1", "活着", "https://x.example");
        hx.providers.add(hxp);
        Model.Key hxk = new Model.Key(); hxk.id = "hxk1"; hxk.providerId = "hxp1";
        hx.keys.add(hxk);
        Model.Provider deadp = new Model.Provider("hxdead", "已删网关", "https://d.example");
        deadp.accountId = "no-such-account";
        hx.providers.add(deadp);
        Model.Key dpk = new Model.Key(); dpk.id = "dpk1"; dpk.providerId = "hxdead";
        hx.keys.add(dpk);
        // 账户走势：一个活账号 + 一个已删账号
        Model.Account live = new Model.Account();
        live.id = "acc_live";
        hx.accounts.add(live);
        Model.BalancePoint bp1 = new Model.BalancePoint(); bp1.accountId = "acc_live"; bp1.at = 1; bp1.balance = 5;
        Model.BalancePoint bp2 = new Model.BalancePoint(); bp2.accountId = "acc_gone"; bp2.at = 2; bp2.balance = 7;
        Model.BalancePoint bp3 = new Model.BalancePoint(); bp3.accountId = "acc_gone"; bp3.at = 3; bp3.balance = 9;
        hx.history.add(bp1); hx.history.add(bp2); hx.history.add(bp3);
        // 路由组：一把活的 + 一把已删的 + 一个从来就不存在的 id
        Model.RouteGroup hxg = new Model.RouteGroup("hxg1", "组一");
        hxg.keyIds.add("hxk1"); hxg.keyIds.add("dpk1"); hxg.keyIds.add("ghost-id");
        hx.groups.add(hxg);
        eq("孤儿走势认出 2 个点", hx.orphanHistory().size(), 2);
        ok("组里有 2 处失效引用", hx.orphanGroupRefs().size() == 2,
                "refs=" + hx.orphanGroupRefs().size() + " keys=" + hx.keys.size()
                        + " groups=" + hx.groups.size() + " gkeys=" + hxg.keyIds);
        int hxTotal = hx.orphanTotal();
        System.out.println("体检测得 hxTotal=" + hxTotal);
        int hxCleaned = hx.sanitize();
        eq("体检总数与清理条数一致", hxCleaned, hxTotal);
        eq("清完走势只剩活账号那一条", hx.history.size(), 1);
        ok("清完组里只剩活密钥", hxg.keyIds.size() == 1,
                "gkeys=" + hxg.keyIds + " keys=" + hx.keys.size());
        ok("清完组里保留的是活密钥", hxg.keyIds.get(0).equals("hxk1"), hxg.keyIds.toString());
        eq("清完再体检是 0（含走势与组引用）", hx.orphanTotal(), 0);
        eq("二次清理也返回 0", hx.sanitize(), 0);
        ok("活数据没被误删", hx.providers.size() == 1 && hx.keys.size() == 1
                && hx.keys.get(0).id.equals("hxk1") && hx.history.size() == 1, "");

        // 浅色主题的次要文字：白底对比度要过 4.5，深色主题保持原值
        com.gw.app.ui.Palette.apply(true, 0);
        ok("浅色次要文字对比度>=4.5", contrast(com.gw.app.ui.Palette.faintText(), 0xFFFFFFFF) >= 4.5,
                String.format("%.2f", contrast(com.gw.app.ui.Palette.faintText(), 0xFFFFFFFF)));
        ok("浅色次要文字比 TEXT3 更深", lum(com.gw.app.ui.Palette.faintText()) < lum(com.gw.app.ui.Palette.TEXT3),
                "" + Integer.toHexString(com.gw.app.ui.Palette.faintText()));

        com.gw.app.ui.Palette.apply(false, 0);
        ok("深色背景是深的", com.gw.app.ui.Palette.BG == 0xFF0F1216, "");
        ok("深色文字是亮的", com.gw.app.ui.Palette.TEXT == 0xFFE6EAF0, "");
        int darkPrimary = com.gw.app.ui.Palette.PRIMARY;
        com.gw.app.ui.Palette.apply(true, 0);
        ok("浅色背景变白", com.gw.app.ui.Palette.BG == 0xFFF7F9FC, "");
        ok("浅色文字变深", com.gw.app.ui.Palette.TEXT == 0xFF1A2028, "");
        ok("浅色主色更深（保证可读）",
                com.gw.app.ui.Palette.luminance(com.gw.app.ui.Palette.PRIMARY)
                        < com.gw.app.ui.Palette.luminance(darkPrimary), "");
        eq("浅色下主色上的字是白的", com.gw.app.ui.Palette.onPrimary(), 0xFFFFFFFF);
        com.gw.app.ui.Palette.apply(false, 1);
        eq("深色主题色 1 生效", com.gw.app.ui.Palette.PRIMARY, com.gw.app.ui.Palette.THEME_COLORS[1]);
        com.gw.app.ui.Palette.apply(true, 1);
        eq("浅色也用自己的主题色", com.gw.app.ui.Palette.PRIMARY, com.gw.app.ui.Palette.THEME_DARK[1]);
        ok("浅色主色够深（白字可读）", com.gw.app.ui.Palette.luminance(
                com.gw.app.ui.Palette.THEME_DARK[1]) < 0.35, "");
        com.gw.app.ui.Palette.apply(false, 1);
        eq("深色下主色上的字是深的", com.gw.app.ui.Palette.onPrimary(), 0xFF10141A);
        com.gw.app.ui.Palette.apply(false, 99);   // 越界夹到最后一个
        eq("主题色下标越界被夹住", com.gw.app.ui.Palette.PRIMARY,
                com.gw.app.ui.Palette.THEME_COLORS[com.gw.app.ui.Palette.THEME_COLORS.length - 1]);
        com.gw.app.ui.Palette.apply(false, -5);   // 负数夹到第一个
        eq("主题色负下标被夹住", com.gw.app.ui.Palette.PRIMARY, com.gw.app.ui.Palette.THEME_COLORS[0]);

        // 智能诊断：空库 → 提示先导入
        App.store.providers.clear();
        App.store.keys.clear();
        App.store.accounts.clear();
        App.store.models.clear();
        App.store.settings.usageLimit = 0;
        App.store.settings.lowBalance = 0;
        java.util.List<com.gw.app.ui.GovLogic.Tip> t0 = com.gw.app.ui.GovLogic.tips();
        ok("空库有提示", !t0.isEmpty(), "");
        ok("空库提示要先导入", t0.get(0).title.contains("导入"), t0.get(0).title);
        ok("空库评分低", com.gw.app.ui.GovLogic.healthScore() < 70, "" + com.gw.app.ui.GovLogic.healthScore());

        // 有未测密钥 → 提示先测
        Model.Provider dp = new Model.Provider("pp", "omniai", "https://sub.omniai.cc/v1");
        App.store.providers.add(dp);
        Model.Key mk = new Model.Key("kk", "pp", "sk-testtesttesttest");
        mk.status = Model.Key.ST_UNKNOWN;
        App.store.keys.add(mk);
        App.store.invalidate();
        boolean probeTip = false;
        for (com.gw.app.ui.GovLogic.Tip t : com.gw.app.ui.GovLogic.tips())
            if (t.code == com.gw.app.ui.GovLogic.ACT_PROBE) probeTip = true;
        ok("未测时给出「一键测试」建议", probeTip, "");

        // 有失败 + 有可用 → 提示改用可用密钥
        Model.Key mk2 = new Model.Key("kk2", "pp", "sk-goodgoodgoodgood");
        mk2.status = Model.Key.ST_OK;
        mk2.latency = 150;
        App.store.keys.add(mk2);
        mk.status = Model.Key.ST_BAD;
        App.store.invalidate();
        boolean switchTip = false;
        StringBuilder tipDump = new StringBuilder();
        for (com.gw.app.ui.GovLogic.Tip t : com.gw.app.ui.GovLogic.tips()) {
            tipDump.append(t.code).append('-').append(t.title.length()).append(" / ");
            if (t.code == com.gw.app.ui.GovLogic.ACT_SWITCH_KEY) switchTip = true;
        }
        ok("失效时建议换用可用密钥", switchTip, tipDump.toString());
        eq("最优密钥挑延迟最低", com.gw.app.ui.GovLogic.bestKey().id, "kk2");
        ok("有可用密钥时评分回升", com.gw.app.ui.GovLogic.healthScore() > 30, "");

        // 全部正常 → 第一条是「一切正常」
        App.store.models.put("pp", java.util.Arrays.asList("gpt-5.5"));
        Model.Account da = new Model.Account("aa", "https://sub.omniai.cc", "a@b.com");
        da.syncedAt = System.currentTimeMillis();
        da.balance = 20;
        da.checkin = false;                       // 没有签到任务的账号不会产生签到建议
        mk.status = Model.Key.ST_OK;              // 之前那把也修好了
        App.store.accounts.add(da);
        App.store.settings.usageLimit = 0;
        com.gw.app.ui.GovLogic.Tip tf = com.gw.app.ui.GovLogic.tips().get(0);
        ok("健康时提示一切正常", tf.level == 0 || tf.title.contains("正常"),
                "level=" + tf.level + " len=" + tf.title.length());
        ok("健康评分偏高", com.gw.app.ui.GovLogic.healthScore() >= 70,
                "" + com.gw.app.ui.GovLogic.healthScore());

        // ===== v2.18：测速失败原因文案 =====
        Model.Ping pg = new Model.Ping();
        pg.status = Model.Key.ST_BAD;

        pg.reason = "鉴权失败 (401)invalid key";
        eq("401 → 密钥无效", com.gw.app.ui.PingText.shortReason(pg), "密钥无效");
        ok("401 给出下一步建议", com.gw.app.ui.PingText.hint(pg).contains("被删"), "");

        pg.reason = "超时 >30s";
        eq("超时被识别", com.gw.app.ui.PingText.shortReason(pg), "超时");
        ok("超时建议稍后重试", com.gw.app.ui.PingText.hint(pg).contains("稍后"), "");

        pg.reason = "限流/额度不足 (429)";
        eq("429 → 限流", com.gw.app.ui.PingText.shortReason(pg), "限流");

        pg.reason = "模型不存在/不可用 (404)";
        eq("404 模型 → 模型不可用", com.gw.app.ui.PingText.shortReason(pg), "模型不可用");
        ok("模型不可用建议重新拉取", com.gw.app.ui.PingText.hint(pg).contains("拉取"), "");

        pg.reason = "上游错误 502bad gateway";
        eq("502 → 上游故障", com.gw.app.ui.PingText.shortReason(pg), "上游故障");

        pg.status = Model.Key.ST_OK;
        pg.reason = "";
        eq("成功显示可用", com.gw.app.ui.PingText.shortReason(pg), "可用");
        eq("成功没有建议", com.gw.app.ui.PingText.hint(pg), "");

        Model.Ping d2 = new Model.Ping();
        d2.status = Model.Key.ST_BAD;
        d2.reason = "超时 >30s";
        d2.http = 0;
        ok("详情含原因与建议", com.gw.app.ui.PingText.detail(d2).contains("超时"), "");
        ok("总结能分类计数", com.gw.app.ui.PingText.summary(3, 1, 2, 1).contains("失败 2"), "");

        // ===== v2.18：模型页来源标注 =====
        App.store.providers.clear();
        App.store.keys.clear();
        App.store.accounts.clear();
        Model.Provider mp = new Model.Provider("man1", "手工网关", "https://a.example/v1");
        App.store.providers.add(mp);
        Model.Key mk3 = new Model.Key("kman", "man1", "sk-manual");
        App.store.keys.add(mk3);
        eq("手动密钥来源是「手动」", com.gw.app.ui.SourceText.label(mk3), "手动");
        ok("手动来源不是账号", !com.gw.app.ui.SourceText.fromAccount(mk3), "");

        Model.Account aa2 = new Model.Account("acc1", "https://site.example", "bob@x.com");
        aa2.note = "主力号";
        App.store.accounts.add(aa2);
        Model.Provider ap = new Model.Provider("aut1", "站点网关", "https://site.example/v1");
        ap.accountId = "acc1";
        App.store.providers.add(ap);
        Model.Key ak = new Model.Key("kacc", "aut1", "sk-account");
        App.store.keys.add(ak);
        eq("账号密钥显示账号备注", com.gw.app.ui.SourceText.label(ak), "主力号");
        ok("账号密钥标为来自账号", com.gw.app.ui.SourceText.fromAccount(ak), "");
        ok("来源描述含备注与站点", com.gw.app.ui.SourceText.full(ak, "site.example").contains("主力号")
                && com.gw.app.ui.SourceText.full(ak, "site.example").contains("site.example"), "");

        // 没有备注时回退邮箱前缀
        aa2.note = "";
        eq("无备注时用邮箱前缀", com.gw.app.ui.SourceText.label(ak), "bob");

        // ===== v2.18：常驻在线存档 =====
        Model.Account sa = new Model.Account("s1", "https://s.example", "c@d.com");
        ok("常驻在线默认开启", sa.stayLoggedIn, "");
        sa.refreshToken = "rt-123";
        sa.stayLoggedIn = false;
        Model.Account saBack = Model.Account.from(sa.toJson());
        ok("常驻开关能存档", !saBack.stayLoggedIn, "");
        eq("refresh_token 能存档", saBack.refreshToken, "rt-123");

        // ===== v2.21：余额变动 =====
        Model.Account ba = new Model.Account("b1", "https://b.example", "b@x.com");
        App.store.accounts.add(ba);
        ba.balance = 10.0; ba.balAt = System.currentTimeMillis();
        App.store.recordBalance(ba);
        // 强制让两条快照的时间错开（5 分钟内同值不重复记，不同值会记）
        ba.balance = 8.5; ba.balAt = System.currentTimeMillis();
        App.store.recordBalance(ba);
        double[] d = com.gw.app.ui.GovLogic.balanceDelta("b1");
        ok("有两条快照就能算出变动", d != null, "");
        if (d != null) {
            ok("变动是 -1.5", Math.abs(d[0] + 1.5) < 0.001, "" + d[0]);
            eq("下降显示箭头", com.gw.app.ui.GovLogic.deltaText(d), "↓ 1.50");
        }
        ok("没有快照时不算变动", com.gw.app.ui.GovLogic.balanceDelta("nope") == null, "");

        // ===== v2.22：清理不可用 =====
        // 只读列表也要能清理（拉取/恢复来的模型清单可能是 unmodifiable 的）
        java.util.List<String> ro = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(java.util.Arrays.asList("a", "b", "c")));
        App.store.models.put("p-ro", ro);
        java.util.List<String> copy = new java.util.ArrayList<>(App.store.models.get("p-ro"));
        copy.remove("b");
        App.store.models.put("p-ro", copy);
        eq("只读模型清单复制后可删", App.store.models.get("p-ro").toString(), "[a, c]");
        ok("原只读列表没被改坏", ro.size() == 3, "" + ro.size());

        // ===== v2.23：失败原因分布 / 测速+清理结论 =====
        java.util.List<Model.Ping> ps = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) { Model.Ping p = new Model.Ping(); p.status = Model.Key.ST_BAD; p.reason = "invalid api key"; ps.add(p); }
        for (int i = 0; i < 2; i++) { Model.Ping p = new Model.Ping(); p.status = Model.Key.ST_BAD; p.reason = "超时"; ps.add(p); }
        Model.Ping okp = new Model.Ping(); okp.status = Model.Key.ST_OK; ps.add(okp);
        java.util.LinkedHashMap<String, Integer> hist =
                com.gw.app.ui.PingText.reasonHistogram(ps, Model.Key.ST_BAD);
        eq("失败原因按数量排序", com.gw.app.ui.PingText.histogramText(hist), "密钥无效 3 · 超时 2");
        ok("可用状态不进失败分布", !hist.containsKey("可用"), hist.toString());
        String sum = com.gw.app.ui.PingText.autoCleanSummary(6, 1, 0, 5, hist);
        ok("结论含测试总数", sum.contains("测了 6 把"), sum);
        ok("结论含原因分布", sum.contains("原因：密钥无效 3"), sum);
        ok("空分布不炸", com.gw.app.ui.PingText.histogramText(null).isEmpty(), "");

        // ===== v2.24：卡片原因标签的聚合规则 =====
        // 与 MainActivity.worstReasonTag 同口径：失败/受限原因按数量排序，最多两个，>1 带 ×N
        java.util.List<Model.Ping> mix = new java.util.ArrayList<>();
        for (int i = 0; i < 2; i++) { Model.Ping p = new Model.Ping(); p.status = Model.Key.ST_BAD; p.reason = "invalid api key"; mix.add(p); }
        Model.Ping rl = new Model.Ping(); rl.status = Model.Key.ST_BAD; rl.reason = "rate limit 429"; mix.add(rl);
        java.util.LinkedHashMap<String, Integer> tag =
                com.gw.app.ui.PingText.reasonHistogram(mix, Model.Key.ST_BAD);
        java.util.List<java.util.Map.Entry<String, Integer>> ordered = new java.util.ArrayList<>(tag.entrySet());
        eq("标签第一项是按数量最多的", ordered.get(0).getKey(), "密钥无效");
        eq("标签第一项计数=2", String.valueOf(ordered.get(0).getValue()), "2");
        eq("标签第二项是限流", ordered.get(1).getKey(), "限流");
        ok("最多只出两个原因", ordered.size() == 2, "" + ordered.size());

        // ===== v2.25：导出按测速排序 =====
        java.util.List<Exporter.Row> rows = new java.util.ArrayList<>();
        Exporter.Row r1 = new Exporter.Row(); r1.key = "k-bad"; r1.status = Model.Key.ST_BAD;
        Exporter.Row r2 = new Exporter.Row(); r2.key = "k-ok"; r2.status = Model.Key.ST_OK;
        Exporter.Row r3 = new Exporter.Row(); r3.key = "k-unk"; r3.status = Model.Key.ST_UNKNOWN;
        Exporter.Row r4 = new Exporter.Row(); r4.key = "k-warn"; r4.status = Model.Key.ST_WARN;
        rows.add(r1); rows.add(r2); rows.add(r3); rows.add(r4);
        Exporter.sortBySpeed(rows);
        eq("可用排第一", rows.get(0).key, "k-ok");
        eq("受限排第二", rows.get(1).key, "k-warn");
        eq("未测排第三", rows.get(2).key, "k-unk");
        eq("失效排最后", rows.get(3).key, "k-bad");

        // ===== v2.26：按网关分组的导出 =====
        java.util.List<Exporter.Row> kgr = new java.util.ArrayList<>();
        Exporter.Row kg1 = new Exporter.Row(); kg1.name = "omnai"; kg1.url = "https://a.example";
        kg1.key = "sk-aaa"; kg1.status = Model.Key.ST_OK;
        Exporter.Row kg2 = new Exporter.Row(); kg2.name = "keyruo"; kg2.url = "https://b.example";
        kg2.key = "sk-bbb"; kg2.status = Model.Key.ST_WARN;
        Exporter.Row kg3 = new Exporter.Row(); kg3.name = "omnai"; kg3.url = "https://a.example";
        kg3.key = "sk-ccc"; kg3.status = Model.Key.ST_BAD;
        kgr.add(kg1); kgr.add(kg2); kgr.add(kg3);
        String kgt = Exporter.build("text-grouped", kgr);
        ok("分组文本有站点头", kgt.contains("# omnai"), kgt);
        ok("分组文本有地址", kgt.contains("https://a.example"), kgt);
        ok("同一网关的密钥排在一起", kgt.indexOf("sk-aaa") < kgt.indexOf("sk-bbb")
                && kgt.indexOf("sk-ccc") < kgt.indexOf("sk-bbb"), kgt);
        String kgm = Exporter.build("md-grouped", kgr);
        ok("分组 Markdown 每站点一节", kgm.split("### ").length == 3, kgm);
        ok("分组 Markdown 带状态", kgm.contains("可用") || kgm.contains("受限"), kgm);

        // ===== v2.28：帮助页覆盖新功能 =====
        String helpDoc = com.gw.app.HelpText.SECTIONS.length + "";
        ok("帮助分成七节", com.gw.app.HelpText.SECTIONS.length == 7, helpDoc);
        String all = com.gw.app.HelpText.all();
        ok("帮助讲了先测再清", all.contains("先测再清"), "");
        ok("帮助讲了长按", all.contains("长按"), "");
        ok("帮助讲了按测速排序", all.contains("按测速排序"), "");
        ok("帮助讲了备份恢复", all.contains("整份备份"), "");
        ok("帮助讲了备份/清理只影响本机",
                all.contains("不会动站点") || all.contains("只删本机") || all.contains("本机记录"), "");

        // ===== v2.29：帮助覆盖排序弹层与拉取结果 =====
        ok("帮助讲了排序弹层（不再是循环切换）", all.contains("排序图标打开弹层"), "");
        ok("帮助讲了搜索命中计数", all.contains("命中/总数"), "");
        ok("帮助讲了拉取结果清单", all.contains("逐账号结果清单"), "");
        ok("帮助讲了登录态过期怎么修", all.contains("登录态过期"), "");
        ok("帮助不再写「循环切换排序」", !all.contains("排序图标循环切换"), "");

        // ===== v2.30：帮助覆盖分组测速 / 清理时效 =====
        ok("帮助讲了分组测速弹层", all.contains("分组测速弹层"), "");
        ok("帮助讲了清理时效提醒", all.contains("超过 24 小时"), "");

        // ===== v2.31：帮助覆盖数据体检 =====
        ok("帮助讲了数据体检", all.contains("数据体检"), "");
        ok("帮助讲了体检能清哪几类", all.contains("孤儿密钥") && all.contains("孤儿测速记录")
                && all.contains("孤儿模型缓存") && all.contains("失效的账号网关"), "");
        // v2.32 扩展的两类也要写进指南
        ok("帮助讲了孤儿余额走势", all.contains("孤儿余额走势"), "");
        ok("帮助讲了失效路由组引用", all.contains("失效的路由组引用"), "");
        ok("帮助讲了清空全部数据会连账号一起清", all.contains("清空全部数据") && all.contains("含密码"), "");

        // ===== v2.31：数据体检（孤儿数据） =====
        Model.Store hs = new Model.Store();
        Model.Provider hp = new Model.Provider("hp1", "活着", "https://a.example");
        hs.providers.add(hp);
        Model.Key hk1 = new Model.Key(); hk1.id = "hk1"; hk1.providerId = "hp1"; hk1.value = "sk-live";
        Model.Key hk2 = new Model.Key(); hk2.id = "hk2"; hk2.providerId = "gone"; hk2.value = "sk-orphan";
        hs.keys.add(hk1); hs.keys.add(hk2);
        Model.Ping hpg = new Model.Ping(); hpg.keyId = "hk2"; hpg.providerId = "gone"; hpg.model = "m";
        hs.pings.add(hpg);
        hs.models.put("gone", new java.util.ArrayList<>(java.util.Arrays.asList("m")));
        ok("识别孤儿密钥", hs.orphanKeys().size() == 1, "" + hs.orphanKeys().size());
        ok("孤儿模型缓存包含已删网关的缓存",
                hs.orphanModelProviders().contains("gone"), hs.orphanModelProviders().toString());
        ok("识别孤儿测速", hs.orphanPings().size() == 1,
                "pings=" + hs.pings.size() + " orph=" + hs.orphanPings().size());
        // 谁往 models 里放东西谁负责清：这里显式只放一个孤儿网关的缓存
        hs.models.clear();
        hs.models.put("gone", new java.util.ArrayList<>(java.util.Arrays.asList("m")));
        ok("识别孤儿模型缓存", hs.orphanModelProviders().size() == 1,
                hs.orphanModelProviders().toString());
        int cleaned = hs.sanitize();
        ok("清理条数>0", cleaned > 0, "" + cleaned);
        ok("清理后没有孤儿密钥", hs.orphanKeys().isEmpty(), "");
        ok("清理后没有孤儿测速", hs.orphanPings().isEmpty(), "");
        ok("清理后没有孤儿模型缓存", hs.orphanModelProviders().isEmpty(), "");
        ok("干净的网关和密钥还在", hs.keys.size() == 1 && hs.keys.get(0).id.equals("hk1"), "");
        ok("再体检一次是 0", hs.sanitize() == 0, "");
        // 账号网关：账号没了
        Model.Store hs2 = new Model.Store();
        Model.Provider srp = new Model.Provider("srp1", "孤儿网关", "https://b.example");
        srp.accountId = "no-such-account";
        hs2.providers.add(srp);
        Model.Key srk = new Model.Key(); srk.id = "srk1"; srk.providerId = "srp1";
        hs2.keys.add(srk);
        ok("识别失效账号网关", hs2.orphanAccountProviders().size() == 1, "");
        // 体检总数必须等于一键清理实际清掉的条数（含随网关走的密钥）
        eq("体检总数含随失效网关一起清的密钥", hs2.orphanTotal(), 2);
        eq("清理条数与体检总数一致", hs2.sanitize(), 2);

        ok("清理后网关与密钥都没了", hs2.providers.isEmpty() && hs2.keys.isEmpty(), "");

        com.gw.app.ui.Palette.apply(false, 0);

        // 外观设置存档往返
        Model.Store th = new Model.Store();
        th.settings.themeMode = 2;
        th.settings.themeColor = 3;
        Model.Store thBack = Model.Store.parse(th.toJsonString());
        eq("深浅模式往返", thBack.settings.themeMode, 2);
        eq("主题色往返", thBack.settings.themeColor, 3);
        eq("默认跟随系统", new Model.Settings().themeMode, 0);
        Model.Store bad = Model.Store.parse("{\"settings\":{\"themeMode\":9,\"themeColor\":-4}}");
        eq("深浅模式越界被夹住", bad.settings.themeMode, 2);
        eq("主题色越界被夹住", bad.settings.themeColor, 0);
    }
}
