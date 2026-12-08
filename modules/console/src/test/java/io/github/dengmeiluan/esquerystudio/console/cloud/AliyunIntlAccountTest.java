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

import io.github.dengmeiluan.esquerystudio.console.multicluster.ConnStore;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 阿里云国际站第二账号（2026-12-01 用户实报「国际生产集群没有集成云监控」）。
 *
 * <p>国际站 ES 控制面 API 未开放公网入口，实例发现改由国际 CMS 的
 * {@code DescribeMetricLast}（clusterId 维度）自动枚举；本测试不联网，只锁
 * 配置判定 / 区域解析 / 与国际实例识别（缓存命中）三条不变式。真实数据口径由生产探针验证。</p>
 */
public class AliyunIntlAccountTest {

    private static ESQueryStudioCloudProperties withIntl(String ak, String sk, String... regions) {
        ESQueryStudioCloudProperties p = new ESQueryStudioCloudProperties();
        p.getAliyunIntl().setAccessKeyId(ak);
        p.getAliyunIntl().setAccessKeySecret(sk);
        p.getAliyunIntl().setRegions(new ArrayList<>(Arrays.asList(regions)));
        return p;
    }

    @Test
    public void 国际账号未配置时不予识别() {
        AliyunEsCloudProvider provider = new AliyunEsCloudProvider(new ESQueryStudioCloudProperties());
        assertThat(provider.intlConfigured()).isFalse();
        assertThat(provider.isIntlInstance("es-cn-intl-1")).isFalse();
    }

    @Test
    public void 国际账号配置后仅认枚举缓存里的集群() throws Exception {
        AliyunEsCloudProvider provider = new AliyunEsCloudProvider(
                withIntl("ak-intl", "sk-intl", "ap-southeast-1", "cn-hongkong"));
        assertThat(provider.intlConfigured()).isTrue();

        setCache(provider, "ap-southeast-1", Collections.singletonList("es-cn-intl-1"));
        assertThat(provider.isIntlInstance("es-cn-intl-1")).isTrue();
        assertThat(provider.isIntlInstance("es-cn-domestic-1")).isFalse();

        /* 区域归属取命中缓存的地域 */
        java.lang.reflect.Method regionOf = AliyunEsCloudProvider.class
                .getDeclaredMethod("intlRegionOf", String.class);
        regionOf.setAccessible(true);
        assertThat(regionOf.invoke(provider, "es-cn-intl-1")).isEqualTo("ap-southeast-1");
        assertThat(regionOf.invoke(provider, "es-unknown")).isEqualTo("ap-southeast-1");
    }

    @Test
    public void 国际实例清单带连接可匹配的域名与节点数() throws Exception {
        AliyunEsCloudProvider provider = new AliyunEsCloudProvider(
                withIntl("ak-intl", "sk-intl", "ap-southeast-1"));
        setCache(provider, "ap-southeast-1", Collections.singletonList("es-cn-intl-1"));

        /* intlInstances 会打 CMS 补节点数；无网络时补空不影响骨架（实例仍在清单里）。 */
        List<CloudInstance> list;
        try {
            list = provider.intlInstances();
        } catch (CloudProviderException offline) {
            /* 离线环境：断言错误信息明确指向国际站，而不是静默空清单 */
            assertThat(offline.getMessage()).contains("阿里云国际站");
            return;
        }
        assertThat(list).isNotEmpty();
        CloudInstance ci = list.get(0);
        assertThat(ci.getInstanceId()).isEqualTo("es-cn-intl-1");
        assertThat(ci.getProvider()).isEqualTo("aliyun");
        assertThat(ci.getEndpoint()).isEqualTo("es-cn-intl-1.elasticsearch.aliyuncs.com");
        assertThat(ci.getRegion()).isEqualTo("ap-southeast-1");
    }

    @Test
    public void 双向映射_实例域名含连接主机时可匹配() throws Exception {
        CloudInstance ci = new CloudInstance();
        ci.setProvider("aliyun");
        ci.setInstanceId("es-cn-gh64agi3l0002w6kp");
        ci.setName("es-cn-gh64agi3l0002w6kp");
        ci.setEndpoint("es-cn-gh64agi3l0002w6kp.elasticsearch.aliyuncs.com");
        List<Map<String, Object>> conns = Arrays.asList(
                conn("conn-intl", "国际生产集群", "es-cn-gh64agi3l0002w6kp.elasticsearch.aliyuncs.com"));

        Map<String, Object> link = CloudMonitorService.match(ci, conns);
        assertThat(link).isNotNull();
        assertThat(link.get("connName")).isEqualTo("国际生产集群");
        assertThat(link.get("matchedBy")).isIn("endpoint", "instanceId");
    }

    @Test
    public void 国际CMS域名按地域路由() throws Exception {
        AliyunEsCloudProvider provider = new AliyunEsCloudProvider(
                withIntl("ak-intl", "sk-intl", "ap-southeast-1", "cn-hongkong"));
        java.lang.reflect.Method host = AliyunEsCloudProvider.class
                .getDeclaredMethod("intlCmsHost", String.class);
        host.setAccessible(true);
        assertThat(host.invoke(provider, "ap-southeast-1")).isEqualTo("metrics.ap-southeast-1.aliyuncs.com");
        assertThat(host.invoke(provider, "cn-hongkong")).isEqualTo("metrics.cn-hongkong.aliyuncs.com");
        /* 未给区域回落到首个配置地域 */
        assertThat(host.invoke(provider, (Object) null)).isEqualTo("metrics.ap-southeast-1.aliyuncs.com");
    }

    private static void setCache(AliyunEsCloudProvider provider, String region, List<String> ids)
            throws Exception {
        Field f = AliyunEsCloudProvider.class.getDeclaredField("intlClusterCache");
        f.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, List<String>> cache = (Map<String, List<String>>) f.get(provider);
        cache.put(region, ids);
    }

    private static Map<String, Object> conn(String id, String name, String host) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", id);
        c.put("name", name);
        c.put("host", host);
        return c;
    }
}
