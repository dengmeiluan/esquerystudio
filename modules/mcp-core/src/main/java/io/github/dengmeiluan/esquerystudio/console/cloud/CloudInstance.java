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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 云厂商无关的 ES 实例资产（列表行）。观测仍以连接档案为准，此处只描述“云上有什么”。 */
public class CloudInstance {

    private String provider;
    private String instanceId;
    private String name;
    private String status;
    private String statusText;
    private String version;
    private String region;
    /** 可连接的 ES 域名/端点（阿里云 domain、腾讯云 EsDomain 或内网 VIP）。 */
    private String endpoint;
    /** 腾讯云内网 VIP（连接档案可能直接存 IP）；匹配的第二端点。 */
    private String vip;
    /** Kibana 地址（有则展示，不作探测）。 */
    private String kibanaUrl;
    private Integer nodeCount;
    private String createdAt;
    private String paymentType;
    /** 腾讯云 AppID（维度 appid 的确定值；阿里云为空）。 */
    private String appId;
    /** 匹配到的本地连接：{connId, connName, matchedBy}；未匹配为 null。 */
    private Map<String, Object> link;
    /**
     * 厂商台账声明的事实（非推断），用于回答「哪些指标本来就不可能有点」：
     * 腾讯 EnableHotWarmMode / ColdNodeNum / FrozenNodeNum / DeployMode、
     * 阿里 Serverless 应用清单。空 map = 该厂商没有这类事实。
     */
    private Map<String, Object> capabilities;

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getInstanceId() { return instanceId; }
    public void setInstanceId(String instanceId) { this.instanceId = instanceId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getStatusText() { return statusText; }
    public void setStatusText(String statusText) { this.statusText = statusText; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    public String getVip() { return vip; }
    public void setVip(String vip) { this.vip = vip; }
    public String getKibanaUrl() { return kibanaUrl; }
    public void setKibanaUrl(String kibanaUrl) { this.kibanaUrl = kibanaUrl; }
    public Integer getNodeCount() { return nodeCount; }
    public void setNodeCount(Integer nodeCount) { this.nodeCount = nodeCount; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public String getPaymentType() { return paymentType; }
    public void setPaymentType(String paymentType) { this.paymentType = paymentType; }
    public String getAppId() { return appId; }
    public void setAppId(String appId) { this.appId = appId; }
    public Map<String, Object> getLink() { return link; }
    public Map<String, Object> getCapabilities() { return capabilities; }
    public void setCapabilities(Map<String, Object> capabilities) { this.capabilities = capabilities; }
    public void setLink(Map<String, Object> link) { this.link = link; }

    /** 厂商、地域、实例的稳定键，UI/MCP 用同一口径定位。 */
    public String key() { return provider + "/" + instanceId; }

    /** 复制资产行（不含匹配结果）：缓存只存云侧事实，链接按调用者权限逐次计算。 */
    public CloudInstance copy() {
        CloudInstance c = new CloudInstance();
        c.provider = provider; c.instanceId = instanceId; c.name = name;
        c.status = status; c.statusText = statusText; c.version = version;
        c.region = region; c.endpoint = endpoint; c.vip = vip; c.kibanaUrl = kibanaUrl;
        c.nodeCount = nodeCount; c.createdAt = createdAt; c.paymentType = paymentType;
        c.appId = appId;
        return c;
    }

    public static List<CloudInstance> emptyList() { return new ArrayList<>(); }
}
