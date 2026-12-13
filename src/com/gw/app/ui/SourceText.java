package com.gw.app.ui;

import com.gw.app.App;
import com.gw.app.Model;

/**
 * 「这条密钥来自哪个号」的纯逻辑文案（不依赖 Android，方便纯 JVM 单测）。
 *
 * 用户要模型页标注来源：手动导入的写「手动」，账号同步来的写清是哪个账号
 * （优先账号备注，其次邮箱，再次站点地址）。
 */
public final class SourceText {

    private SourceText() {}

    /** 来源的短标签：手动 / 备注名 / 邮箱前缀 / 站点 */
    public static String label(Model.Key k) {
        if (k == null) return "未知";
        Model.Provider p = k.providerId == null ? null : App.store.provider(k.providerId);
        if (p == null) return "手动";
        if (p.accountId == null || p.accountId.isEmpty()) return "手动";
        Model.Account a = App.store.account(p.accountId);
        if (a == null) return "账号";
        String n = accountName(a);
        return n.isEmpty() ? "账号" : n;
    }

    /** 完整来源描述：「手动导入」/「账号 主力号 · a@b.com 」 */
    public static String full(Model.Key k, String host) {
        if (k == null) return "";
        Model.Provider p = k.providerId == null ? null : App.store.provider(k.providerId);
        boolean manual = p == null || p.accountId == null || p.accountId.isEmpty();
        StringBuilder sb = new StringBuilder();
        if (manual) {
            sb.append("手动导入");
        } else {
            Model.Account a = App.store.account(p.accountId);
            sb.append("账号 ").append(a == null ? "?" : accountName(a));
            if (a != null && a.email != null && !a.email.isEmpty()
                    && !a.email.equals(accountName(a))) {
                sb.append(" · ").append(a.email);
            }
        }
        if (host != null && !host.isEmpty()) sb.append(" · ").append(host);
        if (Lite.isAccount(k)) sb.append(" · 账号同步");
        return sb.toString();
    }

    /** 账号的显示名：备注 → 邮箱 → 站点 */
    public static String accountName(Model.Account a) {
        if (a == null) return "?";
        if (a.note != null && !a.note.trim().isEmpty()) return a.note.trim();
        if (a.email != null && !a.email.trim().isEmpty()) {
            String e = a.email.trim();
            int at = e.indexOf('@');
            return at > 0 ? e.substring(0, at) : e;
        }
        return a.origin().replaceFirst("^https?://", "");
    }

    /** 是否来自账号（给 UI 上色用） */
    public static boolean fromAccount(Model.Key k) {
        if (k == null || k.providerId == null) return false;
        Model.Provider p = App.store.provider(k.providerId);
        return p != null && p.accountId != null && !p.accountId.isEmpty();
    }

    /** 小工具，避免在这里 import 太多东西 */
    private static final class Lite {
        static boolean isAccount(Model.Key k) {
            return fromAccount(k);
        }
    }
}
