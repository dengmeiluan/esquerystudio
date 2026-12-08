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

package io.github.dengmeiluan.esquerystudio.console.cloud;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 云 ES 资产发现配置（{@code esquerystudio.cloud}）。
 *
 * <p>AK/SK 只允许通过服务端属性或标准环境变量注入，<b>不落仓库、不下发浏览器</b>。
 * 阿里云标准变量 {@code ALIBABA_CLOUD_ACCESS_KEY_ID}/{@code ALIBABA_CLOUD_ACCESS_KEY_SECRET}，
 * 腾讯云标准变量 {@code TENCENTCLOUD_SECRET_ID}/{@code TENCENTCLOUD_SECRET_KEY}；
 * 地域用 {@code ALIYUN_ES_REGIONS}/{@code TENCENT_ES_REGIONS}（逗号分隔）。
 * 与连接档案无关：这里只做资产发现，观测永远走已保存的集群连接。</p>
 */
@ConfigurationProperties(prefix = "esquerystudio.cloud")
public class ESQueryStudioCloudProperties {

    /** 总开关；关闭后端点返回明确的未启用状态，不发起任何云调用。 */
    private boolean enabled = true;
    /** 资产清单缓存（毫秒）；手动刷新可绕过。 */
    private long cacheTtlMs = 30_000L;
    /** 指标时序缓存(毫秒):同实例/指标/周期/统计/维度在一个采样桶内复用,切台与轮询不重复打云 API;0 关闭。 */
    private long metricCacheMs = 20_000L;

    private Aliyun aliyun = new Aliyun();
    private Tencent tencent = new Tencent();
    /**
     * 阿里云国际站（另一套 AK/SK 与地域）。同一控制台要同时看国内与国际集群时使用：
     * 实例清单两边都扫，观测按实例所在地域路由到对应账号的 CMS。
     * 国际站的 ES 控制面 API 未开放公网入口，实例发现改由 CMS
     * {@code DescribeMetricLast} 的 clusterId 维度自动枚举，指标/告警仍走国际 CMS。
     */
    private AliyunIntl aliyunIntl = new AliyunIntl();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getCacheTtlMs() { return cacheTtlMs; }
    public void setCacheTtlMs(long cacheTtlMs) { this.cacheTtlMs = cacheTtlMs; }
    public long getMetricCacheMs() { return metricCacheMs; }
    public void setMetricCacheMs(long metricCacheMs) { this.metricCacheMs = metricCacheMs; }
    public Aliyun getAliyun() { return aliyun; }
    public void setAliyun(Aliyun aliyun) { this.aliyun = aliyun; }
    public Tencent getTencent() { return tencent; }
    public void setTencent(Tencent tencent) { this.tencent = tencent; }
    public AliyunIntl getAliyunIntl() { return aliyunIntl; }
    public void setAliyunIntl(AliyunIntl aliyunIntl) { this.aliyunIntl = aliyunIntl; }

    public static class AliyunIntl {
        private boolean enabled = true;
        private String accessKeyId;
        private String accessKeySecret;
        /** 国际站 CMS 地域；账号可见的集群以此为准（缺省覆盖常见的东南亚与香港）。 */
        private List<String> regions = new ArrayList<>(Arrays.asList("ap-southeast-1", "cn-hongkong"));

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getAccessKeyId() { return accessKeyId; }
        public void setAccessKeyId(String accessKeyId) { this.accessKeyId = accessKeyId; }
        public String getAccessKeySecret() { return accessKeySecret; }
        public void setAccessKeySecret(String accessKeySecret) { this.accessKeySecret = accessKeySecret; }
        public List<String> getRegions() { return regions; }
        public void setRegions(List<String> regions) { this.regions = regions; }
    }

    public static class Aliyun {
        private boolean enabled = true;
        private String accessKeyId;
        private String accessKeySecret;
        /** 缺省扫描主要地域；生产建议按账号实际地域收窄。 */
        private List<String> regions = new ArrayList<>(Arrays.asList("cn-hangzhou", "cn-shanghai", "cn-beijing", "cn-shenzhen"));

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getAccessKeyId() { return accessKeyId; }
        public void setAccessKeyId(String accessKeyId) { this.accessKeyId = accessKeyId; }
        public String getAccessKeySecret() { return accessKeySecret; }
        public void setAccessKeySecret(String accessKeySecret) { this.accessKeySecret = accessKeySecret; }
        public List<String> getRegions() { return regions; }
        public void setRegions(List<String> regions) { this.regions = regions; }
    }

    public static class Tencent {
        private boolean enabled = true;
        private String secretId;
        private String secretKey;
        private List<String> regions = new ArrayList<>(Arrays.asList("ap-guangzhou", "ap-shanghai", "ap-beijing"));

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getSecretId() { return secretId; }
        public void setSecretId(String secretId) { this.secretId = secretId; }
        public String getSecretKey() { return secretKey; }
        public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
        public List<String> getRegions() { return regions; }
        public void setRegions(List<String> regions) { this.regions = regions; }
    }

    /** 属性优先，标准环境变量兜底——部署方无需把密钥写进 yml。 */
    public String resolvedAliyunAccessKeyId() {
        return firstNonBlank(aliyun.getAccessKeyId(), System.getenv("ALIBABA_CLOUD_ACCESS_KEY_ID"),
                System.getenv("ALIYUN_ACCESS_KEY_ID"), System.getenv("ALIYUN_AK"));
    }

    public String resolvedAliyunAccessKeySecret() {
        return firstNonBlank(aliyun.getAccessKeySecret(), System.getenv("ALIBABA_CLOUD_ACCESS_KEY_SECRET"),
                System.getenv("ALIYUN_ACCESS_KEY_SECRET"), System.getenv("ALIYUN_SK"));
    }

    public String resolvedTencentSecretId() {
        return firstNonBlank(tencent.getSecretId(), System.getenv("TENCENTCLOUD_SECRET_ID"),
                System.getenv("TENCENT_SECRET_ID"));
    }

    public String resolvedTencentSecretKey() {
        return firstNonBlank(tencent.getSecretKey(), System.getenv("TENCENTCLOUD_SECRET_KEY"),
                System.getenv("TENCENT_SECRET_KEY"));
    }

    public List<String> resolvedAliyunRegions() {
        List<String> env = splitRegions(System.getenv("ALIYUN_ES_REGIONS"));
        return env.isEmpty() ? aliyun.getRegions() : env;
    }

    public String resolvedAliyunIntlAccessKeyId() {
        return firstNonBlank(aliyunIntl.getAccessKeyId(),
                System.getenv("ALIYUN_INTL_ACCESS_KEY_ID"), System.getenv("ALIYUN_INTL_AK"));
    }

    public String resolvedAliyunIntlAccessKeySecret() {
        return firstNonBlank(aliyunIntl.getAccessKeySecret(),
                System.getenv("ALIYUN_INTL_ACCESS_KEY_SECRET"), System.getenv("ALIYUN_INTL_SK"));
    }

    public List<String> resolvedAliyunIntlRegions() {
        List<String> env = splitRegions(System.getenv("ALIYUN_INTL_REGIONS"));
        return env.isEmpty() ? aliyunIntl.getRegions() : env;
    }

    public List<String> resolvedTencentRegions() {
        List<String> env = splitRegions(System.getenv("TENCENT_ES_REGIONS"));
        return env.isEmpty() ? tencent.getRegions() : env;
    }

    private static List<String> splitRegions(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String s : raw.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return null;
    }
}
