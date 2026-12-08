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

/** 云实例详情：资产 + 云侧健康/节点快照 + 匹配到的本地连接。 */
public class CloudInstanceDetail {

    private CloudInstance instance;
    private String health;
    private Double cpuPct;
    private Double memPct;
    private Double heapPct;
    private Double diskPct;
    private List<CloudNode> nodes = new ArrayList<>();
    private Map<String, Boolean> capabilities;
    /** 云侧能力不可用时的诚实说明（例如该实例未开通智能诊断）。 */
    private String message;

    public CloudInstance getInstance() { return instance; }
    public void setInstance(CloudInstance instance) { this.instance = instance; }
    public String getHealth() { return health; }
    public void setHealth(String health) { this.health = health; }
    public Double getCpuPct() { return cpuPct; }
    public void setCpuPct(Double cpuPct) { this.cpuPct = cpuPct; }
    public Double getMemPct() { return memPct; }
    public void setMemPct(Double memPct) { this.memPct = memPct; }
    public Double getHeapPct() { return heapPct; }
    public void setHeapPct(Double heapPct) { this.heapPct = heapPct; }
    public Double getDiskPct() { return diskPct; }
    public void setDiskPct(Double diskPct) { this.diskPct = diskPct; }
    public List<CloudNode> getNodes() { return nodes; }
    public void setNodes(List<CloudNode> nodes) { this.nodes = nodes; }
    public Map<String, Boolean> getCapabilities() { return capabilities; }
    public void setCapabilities(Map<String, Boolean> capabilities) { this.capabilities = capabilities; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
