/*
 * Copyright 2026 Meiluan Deng
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.dengmeiluan.esquerystudio.server.host;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * ES 控制台连接菜单的写死规则（默认规则；可按宿主实际命名覆盖）。
 *
 * <p><b>黑名单语义</b>：只有名单内的连接会被移除/改名，名单外一律原样保留。
 * 名称按「连接显示名 / 连接中心 dataId（含 .properties 后缀）/ 裸地址」识别，
 * 环境精确匹配（大小写不敏感）；环境留空 = 任意环境。</p>
 *
 * <p><b>为什么不直接用白名单</b>：连接中心会持续新增环境，白名单会把未来合法连接
 * 一并挡在门外；黑名单只清用户明确圈出的历史噪音。</p>
 *
 * @author aicoding
 */
@Component
public class HostConnectionRules {

    /** 菜单目录标题前缀（与 HostLinkMenuProvisioner 的 dirTitle 同源）。 */
    public static final String MENU_TITLE_PREFIX = "ES连接:";

    private static final List<RemoveRule> REMOVED = Collections.unmodifiableList(Arrays.asList(
            new RemoveRule("阿里云UAT", "STAGING"),
            new RemoveRule("es_innodealing_conn", "PROD"),
            new RemoveRule("es_onshore_conn", "PROD"),
            new RemoveRule("es_intl_conn", "PROD"),
            new RemoveRule("es_innodealing_conn", "QA"),
            new RemoveRule("enc-verify", null),
            new RemoveRule("es7_intl_conn", "PROD"),
            new RemoveRule("es_price_conn", "QA")
    ));

    private static final List<RenameRule> RENAMED = Collections.unmodifiableList(Arrays.asList(
            RenameRule.byName("es_price_conn", "PROD", "国内生产价格集群"),
            RenameRule.byName("es_excel_conn", "PROD", "国内生产excel集群"),
            /* QA/UAT 两台腾讯集群在连接中心只有 dataId 名；先回菜单里一直是「腾讯云QA / 腾讯云UAT」，
               沿用旧名让顶部切换器与角色菜单认得出来（STAGING 即 UAT 环境标签）。 */
            RenameRule.byName("es_excel_conn", "QA", "腾讯云QA"),
            RenameRule.byName("es_innodealing_conn", "STAGING", "腾讯云UAT"),
            /* 用户实报：国内生产集群被连接中心回灌成裸地址，角色菜单里认不出来。
               裸地址映射只认 PROD，避免把同名地址的测试环境误改。 */
            RenameRule.byEndpoint("es-cn-cfn402duf0003fmmv.elasticsearch.aliyuncs.com:9200",
                    "PROD", "国内生产集群")
    ));

    /** 是否属于用户指定的移除名单。 */
    public boolean isRemoved(String name, String dataId, String env, String endpoint) {
        for (RemoveRule rule : REMOVED) {
            if (rule.matches(name, dataId, env, endpoint)) {
                return true;
            }
        }
        return false;
    }

    /** 菜单/连接显示名；未命中改名规则时原样返回（null 保持 null）。 */
    public String displayName(String name, String dataId, String env, String endpoint) {
        for (RenameRule rule : RENAMED) {
            if (rule.matches(name, dataId, env, endpoint)) {
                return rule.title;
            }
        }
        return name;
    }

    /** 解析连接菜单目录标题：{@code ES连接:{name}({env})}；不匹配返回 null。 */
    public static String[] parseMenuTitle(String title) {
        if (title == null || !title.startsWith(MENU_TITLE_PREFIX)) {
            return null;
        }
        String rest = title.substring(MENU_TITLE_PREFIX.length()).trim();
        if (rest.isEmpty()) {
            return null;
        }
        int open = rest.lastIndexOf('(');
        if (open > 0 && rest.endsWith(")")) {
            String name = rest.substring(0, open).trim();
            String env = rest.substring(open + 1, rest.length() - 1).trim();
            if (!name.isEmpty()) {
                return new String[]{name, env.isEmpty() ? null : env};
            }
        }
        return new String[]{rest, null};
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 环境归一：连接中心交付的是原始值（prod/qa/uat），规则表写的是控制台枚举
     * （PROD/QA/STAGING/DEV）。两边不归一曾致 STAGING 规则永不命中（UAT 的
     * es_innodealing_conn 既没被黑名单拦下、也没拿到凭据 → 401）。
     */
    static String normEnv(String env) {
        String v = norm(env);
        if (v.isEmpty()) {
            return "";
        }
        switch (v.toUpperCase(Locale.ROOT)) {
            case "UAT":
            case "STAGING":
                return "STAGING";
            case "PROD":
            case "PRD":
            case "PRODUCTION":
                return "PROD";
            case "QA":
                return "QA";
            case "DEV":
                return "DEV";
            default:
                return v.toUpperCase(Locale.ROOT);
        }
    }

    /** 裸地址归一：去 scheme / path / userinfo，仅留 host[:port]，小写。 */
    static String normEndpoint(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            s = s.substring(scheme + 3);
        }
        int at = s.lastIndexOf('@');
        if (at >= 0) {
            s = s.substring(at + 1);
        }
        int slash = s.indexOf('/');
        if (slash >= 0) {
            s = s.substring(0, slash);
        }
        int query = s.indexOf('?');
        if (query >= 0) {
            s = s.substring(0, query);
        }
        int comma = s.indexOf(',');
        if (comma >= 0) {
            s = s.substring(0, comma);
        }
        return s.trim().toLowerCase(Locale.ROOT);
    }

    /** host[:9200] 与裸 host 等价（连接中心展示名有时省略默认端口）。 */
    static boolean endpointEquals(String left, String right) {
        String a = normEndpoint(left);
        String b = normEndpoint(right);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        return a.equals(b) || stripDefaultPort(a).equals(stripDefaultPort(b));
    }

    private static String stripDefaultPort(String hostPort) {
        return hostPort.endsWith(":9200")
                ? hostPort.substring(0, hostPort.length() - ":9200".length()) : hostPort;
    }

    private static List<String> identityCandidates(String name, String dataId) {
        List<String> out = new ArrayList<>(3);
        addIdentity(out, name);
        addIdentity(out, dataId);
        if (dataId != null && dataId.trim().toLowerCase(Locale.ROOT).endsWith(".properties")) {
            addIdentity(out, dataId.trim().substring(0, dataId.trim().length() - ".properties".length()));
        }
        return out;
    }

    private static void addIdentity(List<String> out, String value) {
        String v = norm(value);
        if (!v.isEmpty() && !out.contains(v)) {
            out.add(v);
        }
    }

    private static final class RemoveRule {
        final String name;
        final String env;

        RemoveRule(String name, String env) {
            this.name = norm(name);
            this.env = env == null ? null : normEnv(env);
        }

        boolean matches(String name, String dataId, String env, String endpoint) {
            if (this.env != null && !this.env.equals(normEnv(env))) {
                return false;
            }
            if (identityCandidates(name, dataId).contains(this.name)) {
                return true;
            }
            // 黑名单同样允许按裸地址命中（当前名单无此形态，保持规则统一）
            return endpointEquals(this.name, endpoint) || endpointEquals(this.name, name);
        }
    }

    private static final class RenameRule {
        final String name;
        final String endpoint;
        final String env;
        final String title;

        private RenameRule(String name, String endpoint, String env, String title) {
            this.name = name == null ? null : norm(name);
            this.endpoint = endpoint == null ? null : normEndpoint(endpoint);
            this.env = env == null ? null : normEnv(env);
            this.title = title;
        }

        static RenameRule byName(String name, String env, String title) {
            return new RenameRule(name, null, env, title);
        }

        static RenameRule byEndpoint(String endpoint, String env, String title) {
            return new RenameRule(null, endpoint, env, title);
        }

        boolean matches(String name, String dataId, String env, String endpoint) {
            if (this.env != null && !this.env.equals(normEnv(env))) {
                return false;
            }
            if (this.name != null) {
                return identityCandidates(name, dataId).contains(this.name);
            }
            /* 展示名本身可能就是裸地址（连接中心回灌），不依赖调用方另传 endpoint。 */
            return this.endpoint != null
                    && (endpointEquals(this.endpoint, endpoint) || endpointEquals(this.endpoint, name));
        }
    }
}
