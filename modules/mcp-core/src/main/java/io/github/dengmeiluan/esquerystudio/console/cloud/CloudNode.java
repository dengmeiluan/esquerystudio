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

/** 云侧节点快照（用于与本地连接的节点视图交叉核对，不替代连接采集）。 */
public class CloudNode {

    private String name;
    private String role;
    private String ip;
    private String zone;
    private String health;
    private Double cpuPct;
    private Double heapPct;
    private Double memPct;
    private Double diskPct;
    private Double load;
    private Integer shards;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public String getZone() { return zone; }
    public void setZone(String zone) { this.zone = zone; }
    public String getHealth() { return health; }
    public void setHealth(String health) { this.health = health; }
    public Double getCpuPct() { return cpuPct; }
    public void setCpuPct(Double cpuPct) { this.cpuPct = cpuPct; }
    public Double getHeapPct() { return heapPct; }
    public void setHeapPct(Double heapPct) { this.heapPct = heapPct; }
    public Double getMemPct() { return memPct; }
    public void setMemPct(Double memPct) { this.memPct = memPct; }
    public Double getDiskPct() { return diskPct; }
    public void setDiskPct(Double diskPct) { this.diskPct = diskPct; }
    public Double getLoad() { return load; }
    public void setLoad(Double load) { this.load = load; }
    public Integer getShards() { return shards; }
    public void setShards(Integer shards) { this.shards = shards; }
}
