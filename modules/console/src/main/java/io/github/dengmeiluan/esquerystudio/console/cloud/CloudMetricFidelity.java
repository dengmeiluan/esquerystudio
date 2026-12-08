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
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 口径对齐：每个指标的采样周期/统计类型由厂商目录决定，请求只能落在支持范围内。
 * 不做静默回退——对齐后的周期/口径写回结果并在 caliberNote 说明。
 */
final class CloudMetricFidelity {

    static final int MAX_POINTS = 1440;
    /**
     * 长窗口可用的采样周期阶梯（秒）。CMS 目录 DescribeMetricMetaList 只声明到 300s，
     * 但 DescribeMetricList 实测接受 900/1800/3600/21600/86400（7d@3600s 回 168 点、14d@3600s 回 336 点）。
     * 放开上限后长窗可以单次请求覆盖全区段，不必按 300s 分段几十次。
     */
    static final List<Integer> PERIOD_LADDER = Collections.unmodifiableList(
            java.util.Arrays.asList(60, 300, 900, 1800, 3600, 21600, 86400));
    private static final List<String> PRIORITY = Collections.unmodifiableList(
            java.util.Arrays.asList("avg", "max", "min", "last", "sum", "value"));

    private CloudMetricFidelity() { }

    static String normalizeStat(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("average".equals(s)) return "avg";
        if ("maximum".equals(s)) return "max";
        if ("minimum".equals(s)) return "min";
        return s;
    }

    static List<String> normalizeStats(Collection<String> raw) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (raw != null) for (String s : raw) {
            String n = normalizeStat(s);
            if (!n.isEmpty()) set.add(n);
        }
        List<String> out = new ArrayList<>(set);
        Collections.sort(out, (a, b) -> {
            int ai = PRIORITY.indexOf(a);
            int bi = PRIORITY.indexOf(b);
            ai = ai < 0 ? 99 : ai;
            bi = bi < 0 ? 99 : bi;
            return ai != bi ? ai - bi : a.compareTo(b);
        });
        return out;
    }

    static List<Integer> supportedPeriods(CloudMetricDef def) {
        LinkedHashSet<Integer> set = new LinkedHashSet<>();
        if (def != null && def.getPeriodOptions() != null) {
            for (CloudMetricPeriod p : def.getPeriodOptions()) {
                if (p != null && p.getPeriod() > 0) set.add(p.getPeriod());
            }
        }
        if (set.isEmpty() && def != null) {
            for (Integer p : parsePeriods(def.getPeriods())) set.add(p);
        }
        List<Integer> out = new ArrayList<>(set);
        Collections.sort(out);
        return out;
    }

    static List<Integer> parsePeriods(String text) {
        List<Integer> out = new ArrayList<>();
        if (text == null) return out;
        for (String part : text.split("[,;\\s]+")) {
            if (part.trim().isEmpty()) continue;
            try {
                int v = Integer.parseInt(part.trim());
                if (v > 0 && !out.contains(v)) out.add(v);
            } catch (NumberFormatException ignored) { }
        }
        Collections.sort(out);
        return out;
    }

    /** 空列表表示该周期没有更细的统计声明（阿里云目录不提供统计类型）。 */
    static List<String> statsForPeriod(CloudMetricDef def, int period) {
        if (def != null && def.getPeriodOptions() != null) {
            for (CloudMetricPeriod p : def.getPeriodOptions()) {
                if (p != null && p.getPeriod() == period) return normalizeStats(p.getStats());
            }
        }
        return new ArrayList<>();
    }

    /**
     * 选择采样周期：优先请求值；超出 1440 点上限或厂商不支持时向上对齐到最近的受支持周期。
     * 厂商目录周期有上限时（阿里云只声明 30/60/300s），只在目录内对齐；
     * 需要更长周期才能覆盖窗口时由调用方追加 {@link #PERIOD_LADDER} 里的阶梯值。
     */
    static int choosePeriod(CloudMetricDef def, int requestedSeconds, long spanMs) {
        int requested = requestedSeconds <= 0 ? 60 : requestedSeconds;
        long span = Math.max(0L, spanMs);
        int minimum = requested;
        if (span > 0) {
            long need = (span + MAX_POINTS * 1000L - 1L) / (MAX_POINTS * 1000L);
            if (need > minimum) minimum = (int) Math.min(Integer.MAX_VALUE, need);
        }        List<Integer> supported = supportedPeriods(def);
        if (supported.isEmpty()) return minimum;
        if (supported.contains(minimum)) return minimum;
        for (Integer p : supported) if (p >= minimum) return p;
        return supported.get(supported.size() - 1);
    }

    /** 选择统计类型：请求值受支持则保留，否则按厂商目录的首选顺序对齐。 */
    static String chooseStat(Collection<String> supported, String requested) {
        String req = normalizeStat(requested);
        if (req.isEmpty()) req = "avg";
        List<String> list = normalizeStats(supported);
        if (list.isEmpty() || list.contains(req)) return req;
        for (String p : PRIORITY) if (list.contains(p)) return p;
        return list.get(0);
    }

    static String statLabel(String stat) {
        String s = normalizeStat(stat);
        if ("avg".equals(s)) return "均值";
        if ("max".equals(s)) return "峰值";
        if ("min".equals(s)) return "最小";
        if ("last".equals(s)) return "最新";
        if ("sum".equals(s)) return "求和";
        if ("value".equals(s)) return "原始值";
        return s;
    }

    static String periodsText(List<Integer> periods) {
        if (periods == null || periods.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Integer p : periods) {
            if (sb.length() > 0) sb.append('/');
            sb.append(p);
        }
        return sb.toString();
    }

    static String appendNote(String base, String extra) {
        if (extra == null || extra.trim().isEmpty()) return base;
        if (base == null || base.trim().isEmpty()) return extra.trim();
        return base.trim() + "；" + extra.trim();
    }
}
