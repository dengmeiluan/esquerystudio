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

package io.github.dengmeiluan.esquerystudio.console.boot.adhoc;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.dengmeiluan.esquerystudio.console.core.EsIndexAdmin;
import io.github.dengmeiluan.esquerystudio.console.core.ReindexProgress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * boot-support 的托管重建基线（完整控制台 AdhocRebuildService 的宿主形态最小实现）。
 *
 * <p>能力：prepare 探测源索引/别名 → start 创建目标索引并提交异步 _reindex →
 * status 轮询进度 → abort 撤 ES task → 完成后按别名/直连模式切换 →
 * confirm-switch 人工放行 → retry/delete/cleanup/throttle/events 的最小闭环。
 * 作业记录为内存态（与完整控制台 v1 一致，重启即失联），不伪造成功。</p>
 */
public class BootAdhocRebuildService {

    private static final Logger log = LoggerFactory.getLogger(BootAdhocRebuildService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_JOBS = 64;

    private final EsIndexAdmin admin;
    private final Map<String, Map<String, Object>> jobs = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "es-boot-adhoc-rebuild");
        t.setDaemon(true);
        return t;
    });

    public BootAdhocRebuildService(EsIndexAdmin admin) {
        this.admin = admin;
    }

    public void shutdown() {
        workers.shutdownNow();
    }

    public Map<String, Object> prepare(String index) throws IOException {
        String logical = requireIndex(index);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("index", logical);
        boolean alias = admin.aliasExists(logical);
        out.put("isAlias", alias);
        String source;
        if (alias) {
            out.put("physicals", admin.getIndicesByAlias(logical));
            source = admin.getWriteIndex(logical);
            if (source == null) {
                throw new IllegalStateException("别名 " + logical + " 无法确定唯一 write 物理索引");
            }
        } else {
            if (!admin.indexExists(logical)) {
                throw new IllegalArgumentException("索引/别名不存在: " + logical);
            }
            source = logical;
        }
        out.put("sourcePhysical", source);
        String mapping = admin.getMapping(source);
        out.put("mappingJson", mapping);
        out.put("settingsJson", sourceSettings(source));
        out.put("docCount", docCount(source));
        out.put("suggestedDest", suggestDest(logical));
        out.put("timeFieldCandidates", timeFields(mapping));
        out.put("memberAliases", Collections.emptyList());
        return out;
    }

    public Map<String, Object> start(Map<String, Object> req) throws IOException {
        String logical = requireIndex(req.get("index") == null ? null : String.valueOf(req.get("index")));
        long active = jobs.values().stream().filter(j -> "RUNNING".equals(j.get("status"))
                || "AWAIT_CONFIRM".equals(j.get("status"))).count();
        if (active >= MAX_JOBS) {
            throw new IllegalStateException("在途重建作业已达上限 " + MAX_JOBS);
        }
        boolean aliasMode = admin.aliasExists(logical);
        String source;
        if (aliasMode) {
            source = admin.getWriteIndex(logical);
            if (source == null) throw new IllegalStateException("别名 " + logical + " 无法确定唯一 write 物理索引");
        } else {
            if (!admin.indexExists(logical)) throw new IllegalArgumentException("索引/别名不存在: " + logical);
            source = logical;
        }
        String dest = str(req.get("destIndex"));
        if (dest == null) dest = suggestDest(logical);
        String settings = str(req.get("settingsJson"));
        if (settings == null) settings = sourceSettings(source);
        String mapping = str(req.get("mappingJson"));
        if (mapping == null) mapping = admin.getMapping(source);
        if (!admin.indexExists(dest)) {
            admin.createIndex(dest, settings, mapping);
        }
        Double rps = req.get("requestsPerSecond") instanceof Number
                ? ((Number) req.get("requestsPerSecond")).doubleValue() : null;
        Integer slices = req.get("slices") instanceof Number
                ? ((Number) req.get("slices")).intValue() : null;
        String taskId = admin.submitReindex(source, dest, rps, slices);
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("jobId", "adhoc-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        job.put("logicalName", logical);
        job.put("index", logical);
        job.put("sourcePhysical", source);
        job.put("newIndex", dest);
        job.put("targetIndex", dest);
        job.put("isAlias", aliasMode);
        job.put("strategy", req.get("strategy") == null ? "WRITE_BLOCK" : String.valueOf(req.get("strategy")));
        job.put("status", "RUNNING");
        job.put("stage", "FULL_REINDEX");
        job.put("currentTaskId", taskId);
        job.put("pauseBeforeSwitch", Boolean.TRUE.equals(req.get("pauseBeforeSwitch")));
        job.put("deleteOldIndex", Boolean.TRUE.equals(req.get("deleteOldIndex")));
        job.put("confirmDirectSwap", Boolean.TRUE.equals(req.get("confirmDirectSwap")));
        job.put("startedAt", System.currentTimeMillis());
        job.put("updatedAt", System.currentTimeMillis());
        job.put("rounds", 1);
        job.put("events", new ArrayList<Map<String, Object>>());
        event(job, "STARTED", "FULL_REINDEX", "reindex task=" + taskId);
        jobs.put(String.valueOf(job.get("jobId")), job);
        workers.submit(() -> run(job, taskId));
        return snapshot(job);
    }

    private void run(Map<String, Object> job, String taskId) {
        try {
            String dest = String.valueOf(job.get("newIndex"));
            while (true) {
                if ("ABORTED".equals(job.get("status"))) return;
                ReindexProgress p = admin.getReindexProgress(taskId);
                job.put("currentProgress", progress(p));
                job.put("updatedAt", System.currentTimeMillis());
                if (p.isCompleted()) {
                    break;
                }
                Thread.sleep(1000L);
            }
            if (Boolean.TRUE.equals(job.get("pauseBeforeSwitch"))) {
                job.put("status", "AWAIT_CONFIRM");
                job.put("stage", "AWAIT_CONFIRM");
                event(job, "AWAIT_CONFIRM", "AWAIT_CONFIRM", "reindex completed; waiting for confirm-switch");
                return;
            }
            switchAndFinish(job);
            log.info("[BootAdhoc] job={} index={} -> {} completed", job.get("jobId"), job.get("logicalName"), dest);
        } catch (Exception e) {
            job.put("status", "FAILED");
            job.put("stage", "FAILED");
            job.put("error", e.getMessage());
            job.put("updatedAt", System.currentTimeMillis());
            event(job, "FAILED", "FAILED", e.getMessage());
            log.warn("[BootAdhoc] job={} failed: {}", job.get("jobId"), e.getMessage(), e);
        }
    }

    private void switchAndFinish(Map<String, Object> job) throws IOException {
        String logical = String.valueOf(job.get("logicalName"));
        String source = String.valueOf(job.get("sourcePhysical"));
        String dest = String.valueOf(job.get("newIndex"));
        boolean aliasMode = Boolean.TRUE.equals(job.get("isAlias"));
        if (aliasMode) {
            admin.switchWriteIndex(logical, dest, source);
            event(job, "SWITCHED", "ALIAS_SWITCH", "write alias " + logical + " -> " + dest);
        } else {
            if (!Boolean.TRUE.equals(job.get("confirmDirectSwap"))) {
                throw new IllegalStateException("直连模式需要 confirmDirectSwap=true 才可切换");
            }
            admin.deleteIndex(source);
            admin.createWriteAlias(logical, dest);
            event(job, "SWITCHED", "DIRECT_SWAP", "deleted " + source + ", alias " + logical + " -> " + dest);
        }
        if (Boolean.TRUE.equals(job.get("deleteOldIndex")) && aliasMode) {
            admin.deleteIndex(source);
        }
        job.put("status", "COMPLETED");
        job.put("stage", "DONE");
        job.put("updatedAt", System.currentTimeMillis());
        event(job, "COMPLETED", "DONE", "switch complete");
    }

    public Map<String, Object> status(String jobId) {
        return snapshot(requireJob(jobId));
    }

    public Map<String, Object> abort(String jobId) throws IOException {
        Map<String, Object> job = requireJob(jobId);
        if ("RUNNING".equals(job.get("status")) || "AWAIT_CONFIRM".equals(job.get("status"))) {
            Object task = job.get("currentTaskId");
            if ("RUNNING".equals(job.get("status")) && task != null) {
                try {
                    admin.cancelTask(String.valueOf(task));
                } catch (Exception e) {
                    log.warn("[BootAdhoc] cancel task failed job={}", jobId, e);
                }
            }
            job.put("status", "ABORTED");
            job.put("stage", "ABORTED");
            job.put("updatedAt", System.currentTimeMillis());
            event(job, "ABORTED", "ABORTED", "cancelled by operator");
        }
        return snapshot(job);
    }

    public Map<String, Object> confirmSwitch(String jobId) throws IOException {
        Map<String, Object> job = requireJob(jobId);
        if (!"AWAIT_CONFIRM".equals(job.get("status"))) {
            throw new IllegalStateException("job " + jobId + " is not waiting for confirmation");
        }
        switchAndFinish(job);
        return snapshot(job);
    }

    public List<Map<String, Object>> listJobs() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> job : jobs.values()) {
            out.add(snapshot(job));
        }
        out.sort(Comparator.comparingLong((Map<String, Object> j) ->
                ((Number) j.getOrDefault("startedAt", 0L)).longValue()).reversed());
        return out;
    }

    public Map<String, Object> delete(String jobId) {
        Map<String, Object> job = requireJob(jobId);
        if ("RUNNING".equals(job.get("status")) || "AWAIT_CONFIRM".equals(job.get("status"))) {
            throw new IllegalStateException("在途作业不可删除: " + jobId);
        }
        jobs.remove(jobId);
        return Collections.singletonMap("deleted", 1);
    }

    public Map<String, Object> deleteOlderThan(int days) {
        long cutoff = System.currentTimeMillis() - Math.max(1, days) * 86400_000L;
        int removed = 0;
        for (Map.Entry<String, Map<String, Object>> e : new ArrayList<>(jobs.entrySet())) {
            Object started = e.getValue().get("startedAt");
            if (!"RUNNING".equals(e.getValue().get("status"))
                    && started instanceof Number && ((Number) started).longValue() < cutoff) {
                jobs.remove(e.getKey());
                removed++;
            }
        }
        return Collections.singletonMap("deleted", removed);
    }

    public Map<String, Object> retry(String jobId, Map<String, Object> overrides) throws IOException {
        Map<String, Object> old = requireJob(jobId);
        if ("RUNNING".equals(old.get("status")) || "AWAIT_CONFIRM".equals(old.get("status"))) {
            throw new IllegalStateException("在途作业不可重跑: " + jobId);
        }
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("index", old.get("logicalName"));
        req.put("destIndex", old.get("newIndex"));
        req.put("strategy", old.get("strategy"));
        req.put("pauseBeforeSwitch", old.get("pauseBeforeSwitch"));
        req.put("deleteOldIndex", old.get("deleteOldIndex"));
        req.put("confirmDirectSwap", old.get("confirmDirectSwap"));
        if (overrides != null) req.putAll(overrides);
        String taskId = admin.submitReindex(String.valueOf(old.get("sourcePhysical")),
                String.valueOf(old.get("newIndex")),
                overrides == null || !(overrides.get("requestsPerSecond") instanceof Number) ? null
                        : ((Number) overrides.get("requestsPerSecond")).doubleValue(),
                overrides == null || !(overrides.get("slices") instanceof Number) ? null
                        : ((Number) overrides.get("slices")).intValue());
        old.put("status", "RUNNING");
        old.put("stage", "FULL_REINDEX");
        old.put("currentTaskId", taskId);
        old.put("error", null);
        old.put("updatedAt", System.currentTimeMillis());
        old.put("rounds", ((Number) old.getOrDefault("rounds", 0)).intValue() + 1);
        event(old, "RETRY", "FULL_REINDEX", "reindex task=" + taskId);
        workers.submit(() -> run(old, taskId));
        return snapshot(old);
    }

    public Map<String, Object> throttle(String jobId, double rps) throws IOException {
        Map<String, Object> job = requireJob(jobId);
        Object task = job.get("currentTaskId");
        if (task == null || !"RUNNING".equals(job.get("status"))) {
            throw new IllegalStateException("job " + jobId + " has no running reindex task");
        }
        admin.raw("POST", "/_tasks/" + task + "/_rethrottle?requests_per_second=" + rps, null);
        return snapshot(job);
    }

    public Map<String, Object> events(String jobId) {
        Map<String, Object> job = requireJob(jobId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobId", jobId);
        out.put("events", job.get("events"));
        return out;
    }

    private Map<String, Object> snapshot(Map<String, Object> job) {
        Map<String, Object> copy = new LinkedHashMap<>(job);
        copy.remove("events");
        return copy;
    }

    private Map<String, Object> requireJob(String jobId) {
        Map<String, Object> job = jobs.get(jobId);
        if (job == null) throw new IllegalArgumentException("作业不存在: " + jobId);
        return job;
    }

    private static String requireIndex(String index) {
        if (index == null || index.trim().isEmpty()) throw new IllegalArgumentException("index 不能为空");
        return index.trim();
    }

    @SuppressWarnings("unchecked")
    private String sourceSettings(String source) throws IOException {
        Map<String, Object> response = admin.getIndexSettings(source);
        Object indexNode = response.get(source);
        if (!(indexNode instanceof Map)) {
            if (response.size() == 1) indexNode = response.values().iterator().next();
        }
        if (indexNode instanceof Map) {
            Object settings = ((Map<String, Object>) indexNode).get("settings");
            if (settings instanceof Map) {
                Object index = ((Map<String, Object>) settings).get("index");
                if (index instanceof Map) {
                    return JSON.writeValueAsString(index);
                }
            }
        }
        return null;
    }

    private long docCount(String index) {
        try {
            Map<String, Object> count = admin.count(index, "{}");
            Object value = count.get("count");
            return value instanceof Number ? ((Number) value).longValue() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> timeFields(String mappingJson) {
        List<String> out = new ArrayList<>();
        try {
            if (mappingJson == null) return out;
            Map<String, Object> mapping = JSON.readValue(mappingJson, Map.class);
            Object props = mapping.get("properties");
            if (props instanceof Map) {
                for (Map.Entry<String, Object> e : ((Map<String, Object>) props).entrySet()) {
                    if (e.getValue() instanceof Map) {
                        Object type = ((Map<String, Object>) e.getValue()).get("type");
                        if ("date".equals(String.valueOf(type))) out.add(e.getKey());
                    }
                }
            }
        } catch (Exception ignored) {
            // 候选探测失败不反噬 prepare
        }
        return out;
    }

    private static String suggestDest(String index) {
        return index + "_rebuild_" + new java.text.SimpleDateFormat("yyyyMMddHHmmss").format(new java.util.Date());
    }

    private static String str(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static Map<String, Object> progress(ReindexProgress p) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", p.getTotal());
        out.put("created", p.getCreated());
        out.put("updated", p.getUpdated());
        out.put("deleted", p.getDeleted());
        out.put("versionConflicts", p.getVersionConflicts());
        out.put("status", p.getStatus());
        return out;
    }

    private static void event(Map<String, Object> job, String status, String stage, String detail) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> events = (List<Map<String, Object>>) job.get("events");
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("ts", System.currentTimeMillis());
        e.put("status", status);
        e.put("stage", stage);
        e.put("detail", detail);
        events.add(e);
    }
}
