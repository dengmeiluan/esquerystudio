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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** P0 回归：扩展观测面并发执行的单面隔离 + E-Mon 负结果缓存语义。 */
public class AliyunInsightsParallelTest {

    private static ExecutorService pool() {
        return Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "test-insights");
            t.setDaemon(true);
            return t;
        });
    }

    @Test
    public void failedFaceIsIsolatedAndOtherFacesKeepTheirData() throws Exception {
        ExecutorService pool = pool();
        try {
            CloudInsightSnapshot.Section ok = new CloudInsightSnapshot.Section();
            CloudInsightSnapshot.Section boom = new CloudInsightSnapshot.Section();
            Map<String, Long> faceMs = new ConcurrentHashMap<>();
            List<Future<?>> futures = new ArrayList<>();
            List<CloudInsightSnapshot.Section> sections = new ArrayList<>();

            sections.add(ok);
            futures.add(AliyunEsCloudProvider.submitInsightFace(pool, faceMs, "indices", ok, () -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", "idx-1");
                ok.rows(Collections.singletonList(row), 1);
                ok.setNote("来自 ListInstanceIndices");
            }));
            sections.add(boom);
            futures.add(AliyunEsCloudProvider.submitInsightFace(pool, faceMs, "shardRecoveries", boom, () -> {
                throw new IllegalStateException("注入失败：shardRecoveries");
            }));

            AliyunEsCloudProvider.awaitInsightFaces("aliyun", futures, sections);

            assertThat(ok.getState()).isEqualTo(CloudInsightSnapshot.State.DATA);
            assertThat(ok.getTotal()).isEqualTo(1);
            assertThat(ok.getRows()).hasSize(1);
            assertThat(ok.getNote()).isEqualTo("来自 ListInstanceIndices");
            assertThat(boom.getState()).isEqualTo(CloudInsightSnapshot.State.UNAVAILABLE);
            assertThat(boom.getNote()).contains("注入失败：shardRecoveries");
            assertThat(faceMs).containsKeys("indices", "shardRecoveries");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void negativeEmonResultsAreCachedButDataIsNot() {
        AliyunEsCloudProvider provider = new AliyunEsCloudProvider(new ESQueryStudioCloudProperties());

        CloudInsightSnapshot.Section unavailable = new CloudInsightSnapshot.Section();
        unavailable.setState(CloudInsightSnapshot.State.UNAVAILABLE);
        unavailable.setNote("该实例未开通 E-Mon 或 RAM 未授权：(Code: InvalidParameter)");
        provider.rememberInsightNegative("es-x|emonDashboards", unavailable);

        CloudInsightSnapshot.Section replay = new CloudInsightSnapshot.Section();
        assertThat(provider.applyInsightNegative("es-x|emonDashboards", replay)).isTrue();
        assertThat(replay.getState()).isEqualTo(CloudInsightSnapshot.State.UNAVAILABLE);
        assertThat(replay.getNote()).isEqualTo("该实例未开通 E-Mon 或 RAM 未授权：(Code: InvalidParameter)");
        assertThat(replay.getRows()).isEmpty();
        assertThat(replay.getTotal()).isZero();

        CloudInsightSnapshot.Section empty = new CloudInsightSnapshot.Section();
        empty.rows(Collections.<Map<String, Object>>emptyList(), 0);
        assertThat(empty.getState()).isEqualTo(CloudInsightSnapshot.State.EMPTY);
        provider.rememberInsightNegative("es-y|emonAlerts", empty);
        CloudInsightSnapshot.Section emptyReplay = new CloudInsightSnapshot.Section();
        assertThat(provider.applyInsightNegative("es-y|emonAlerts", emptyReplay)).isTrue();
        assertThat(emptyReplay.getState()).isEqualTo(CloudInsightSnapshot.State.EMPTY);

        CloudInsightSnapshot.Section data = new CloudInsightSnapshot.Section();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("projectId", "es-z");
        data.rows(Collections.singletonList(row), 1);
        provider.rememberInsightNegative("es-z|emonDashboards", data);
        assertThat(provider.applyInsightNegative("es-z|emonDashboards", new CloudInsightSnapshot.Section())).isFalse();
    }

    @Test
    public void assetFacesAreReplayedOnlyWhenTheResultIsUsable() {
        AliyunEsCloudProvider provider = new AliyunEsCloudProvider(new ESQueryStudioCloudProperties());

        CloudInsightSnapshot.Section indices = new CloudInsightSnapshot.Section();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", "idx-1");
        indices.rows(Collections.singletonList(row), 143);
        indices.setNote("来自 ListInstanceIndices");
        provider.rememberInsightAsset("es-x|indices", indices);

        CloudInsightSnapshot.Section replay = new CloudInsightSnapshot.Section();
        assertThat(provider.applyInsightAsset("es-x|indices", replay)).isTrue();
        assertThat(replay.getState()).isEqualTo(CloudInsightSnapshot.State.DATA);
        assertThat(replay.getTotal()).isEqualTo(143);
        assertThat(replay.getRows()).hasSize(1);
        assertThat(replay.getNote()).isEqualTo("来自 ListInstanceIndices");

        CloudInsightSnapshot.Section broken = new CloudInsightSnapshot.Section();
        broken.setState(CloudInsightSnapshot.State.UNAVAILABLE);
        broken.setNote("读取失败：boom");
        provider.rememberInsightAsset("es-y|indices", broken);
        assertThat(provider.applyInsightAsset("es-y|indices", new CloudInsightSnapshot.Section())).isFalse();

        CloudInsightSnapshot.Section missing = new CloudInsightSnapshot.Section();
        assertThat(provider.applyInsightAsset("es-never|indices", missing)).isFalse();
        assertThat(missing.getState()).isEqualTo(CloudInsightSnapshot.State.UNSUPPORTED);
    }
}
