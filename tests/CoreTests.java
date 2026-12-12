package com.gw.app;

import java.util.*;

/**
 * 纯逻辑单元测试（不需要 Android 设备，秒级跑完）：
 *   bash tests/run-tests.sh
 */

public class CoreTests {
    static int pass = 0, fail = 0;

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
    }
}
