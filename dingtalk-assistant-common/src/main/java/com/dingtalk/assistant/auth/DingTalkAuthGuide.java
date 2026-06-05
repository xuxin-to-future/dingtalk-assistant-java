package com.dingtalk.assistant.auth;

import com.dingtalk.assistant.config.DingTalkProperties;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds user-facing auth / permission guidance for DingTalk bot replies.
 */
public final class DingTalkAuthGuide {

    private static final Pattern URL_IN_ERRMSG = Pattern.compile(
        "(https://open-dev\\.dingtalk\\.com/[^\\s,]+)");
    private static final String SCOPE_MEMBER = "qyapi_get_member";

    private DingTalkAuthGuide() {
    }

    /**
     * App scope missing (errcode 60011) — link is for admin to approve on open-dev, not end-user OAuth.
     */
    public static String appScopeDeniedMessage(DingTalkProperties props, String apiErrmsg) {
        String applyUrl = extractApplyUrl(apiErrmsg);
        if (applyUrl == null) {
            applyUrl = buildScopeApplyUrl(props.getClientId(), SCOPE_MEMBER);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("当前机器人应用还缺少 **通讯录读成员** 权限（`qyapi_get_member`），");
        sb.append("无法把您的账号转换为 unionId，因此 OpenAPI 创建待办会失败。\n\n");
        sb.append("**请企业管理员**在开放平台开通（普通员工点链接无效，需管理员）：\n");
        sb.append(applyUrl).append("\n\n");
        sb.append("开通后无需用户个人扫码；重启本服务即可。\n\n");
        sb.append("**临时方案**：在服务器安装 dws 并执行 `dws auth login`，");
        sb.append("保持 `dingtalk.dws-cli-enabled: true`，可走 CLI 创建待办。");
        return sb.toString();
    }

    /**
     * Optional H5 landing for 个人委托授权（统一授权套件 openAuth），需自行部署页面。
     */
    public static String userDelegateAuthHint(DingTalkProperties props, String staffId) {
        String landing = props.getUserAuthLandingUrl();
        if (landing == null || landing.trim().isEmpty()) {
            return "";
        }
        String base = landing.trim();
        if (base.contains("?")) {
            base = base + "&staffId=" + urlEncode(staffId);
        } else {
            base = base + "?staffId=" + urlEncode(staffId);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("\n\n如需 **您本人** 委托授权（个人 token，用于待办/通讯录等），可打开：\n");
        sb.append(base).append("\n");
        sb.append("（需在 H5 内接入钉钉统一授权套件 `openAuth`，type=0）");
        return sb.toString();
    }

    public static String extractApplyUrl(String apiErrmsg) {
        if (apiErrmsg == null) {
            return null;
        }
        Matcher m = URL_IN_ERRMSG.matcher(apiErrmsg);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    public static String buildScopeApplyUrl(String clientId, String scope) {
        String content = urlEncode(clientId + "#" + scope);
        return "https://open-dev.dingtalk.com/appscope/apply?content=" + content;
    }

    private static String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }
}
