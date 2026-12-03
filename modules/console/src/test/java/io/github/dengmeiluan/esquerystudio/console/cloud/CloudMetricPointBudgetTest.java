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

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 源码守卫：CMS `Length` 是「行」预算而非「时间点」预算。
 *
 * 产线实测（2026-11-29，9 节点实例）：`Length=1440` + 24h/60s 只回 2 个节点
 * （perNode 608/832 点），其余 7 个被静默截掉；1h 窗口给 `Length=200` 只回 4 个节点。
 * 这个缺陷不会抛错、不会报空，只是「节点数少了一大半」，单测与页面空态都测不出来，
 * 只能靠对着真 API 量「返回节点数」发现——所以这里守住两个形态：
 *   1) 请求里的 Length 必须随预估序列数放大；
 *   2) 窗口必须按「1440 ÷ 序列数」收窄（否则放大 Length 也没用，CMS 只回 1440 行）。
 */
public class CloudMetricPointBudgetTest {

    private static String source(String rel) throws IOException {
        return new String(Files.readAllBytes(Paths.get(rel)), StandardCharsets.UTF_8);
    }

    @Test
    public void aliyunLengthScalesWithSeriesCount() throws IOException {
        String src = source("src/main/java/io/github/dengmeiluan/esquerystudio/console/cloud/AliyunEsCloudProvider.java");
        assertThat(src)
                .as("Length 必须按预估序列数放大（固定 MAX_POINTS 会按行截掉大部分节点）")
                .contains("lengthBudget")
                .contains("MAX_POINTS * Math.max(1, expectedSeries)");
        assertThat(src)
                .as("窗口必须按 1440 ÷ 序列数 收窄，否则放大 Length 也拿不到更多行")
                .contains("MAX_POINTS / expectedSeries");
    }

    /**
     * 腾讯实例事实（appid/vip/vport）必须能在地域已缓存时仍被加载。
     *
     * 产线实测（2026-11-29）：详情页先调 detail() 把 region 写进 regionCache，
     * 之后 factsOf() 再调 resolveRegion() 直接命中缓存返回、永远不查 InstanceInfo，
     * instanceFacts 恒空 ——「VIP 入/出流量」两张图在生产上永远显示「需要维度 vport」。
     * 单测里首次调用就能拿到事实，所以测不出来；只有生产部署后才暴露。
     */
    @Test
    public void tencentFactsLoadEvenWhenRegionAlreadyCached() throws IOException {
        String src = source("src/main/java/io/github/dengmeiluan/esquerystudio/console/cloud/TencentEsCloudProvider.java");
        assertThat(src)
                .as("factsOf 必须自己发起 DescribeInstances，不能只靠 resolveRegion 的副作用")
                .contains("private Map<String, String> factsOf(")
                .contains("DescribeInstancesResponse resp = client(region).DescribeInstances(req)");
        assertThat(src)
                .as("detail 与 listInstances 两条路径都应顺手落事实")
                .contains("rememberFacts(resp.getInstanceList()[0])")
                .contains("rememberFacts(info)");
        assertThat(src)
                .as("空事实也要缓存，避免每次查询重复打云 API")
                .contains("if (!instanceFacts.containsKey(instanceId)) instanceFacts.put(instanceId, Collections.emptyMap());");
    }

    /**
     * 「厂商为什么没有这些数据」必须来自 SDK 台账事实，不能靠试。
     *
     * 2026-11-29 用官方 SDK 逐项核实：
     * · 腾讯 InstanceInfo 有 EnableHotWarmMode / ColdNodeNum / FrozenNodeNum；
     *   实测两台实例全是 false/0，DescribeViews 也证 NodeNum=TotalNodeNum=3 无冷节点。
     * · 阿里 appId 族属 Serverless 应用，appId 只能来自 es-serverless:ListApps
     *   （ROA GET /openapi/es-serverless/instances）；实测四地域 totalCount=0。
     * 这里守住这两条取证路径不被改回「猜」。
     */
    @Test
    public void vendorCapabilityFactsComeFromOfficialSdk() throws IOException {
        String tx = source("src/main/java/io/github/dengmeiluan/esquerystudio/console/cloud/TencentEsCloudProvider.java");
        assertThat(tx)
                .as("冷热分离事实必须读 InstanceInfo 的官方字段")
                .contains("getEnableHotWarmMode()")
                .contains("getColdNodeNum()")
                .contains("capabilityFacts(");
        String ali = source("src/main/java/io/github/dengmeiluan/esquerystudio/console/cloud/AliyunEsCloudProvider.java");
        assertThat(ali)
                .as("appId 必须来自 es-serverless ListApps（ROA），而不是猜实例 ID")
                .contains("/openapi/es-serverless/instances")
                .contains("SERVERLESS_VERSION")
                .contains("capabilityFacts(");
        assertThat(ali)
                .as("ROA 签名第 5 段必须是 ISO8601 x-acs-date（服务端回显过这个要求）")
                .contains("x-acs-date")
                .contains("application/json");
        assertThat(ali)
                .as("宿主是 Boot 2.7 / Java 8：这个类里绝不能出现 java.net.http（产线 NoClassDefFoundError）")
                .doesNotContain("java.net.http.HttpRequest")
                .doesNotContain("java.net.http.HttpClient")
                .contains("HttpURLConnection");
        assertThat(tx)
                .as("索引级缺样本的结论也要透出（不是让用户反复试维度）")
                .contains("indexLevelSeries");
    }

    @Test
    public void nodeSeriesBudgetUsesRealNodeCount() throws IOException {
        String src = source("src/main/java/io/github/dengmeiluan/esquerystudio/console/cloud/AliyunEsCloudProvider.java");
        /* 节点数取不到时兜底 8：宁可多分几段，也不能按 1 条序列估（那会把 9 节点压成 1 段）。 */
        assertThat(src).contains("return nodes > 0 ? Math.min(nodes, 64) : 8;");
        assertThat(src).contains("private int expectedSeriesCount(");
    }
}
