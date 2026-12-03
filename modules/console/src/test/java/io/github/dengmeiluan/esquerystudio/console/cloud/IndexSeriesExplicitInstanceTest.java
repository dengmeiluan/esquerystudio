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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** MCP/REST 可选 provider/instanceId：显式实例优先，缺省回落连接反查；非阿里云不补。 */
public class IndexSeriesExplicitInstanceTest {

    private static class CapturingService extends CloudMonitorService {
        String capturedConn;
        String capturedInstance;

        CapturingService() {
            super(new ESQueryStudioCloudProperties(), null);
        }

        @Override
        public String cloudInstanceIdOfConn(String connId) {
            return "from-lookup";
        }

        @Override
        public List<Map<String, Object>> fillAliyunEmonIndexSeries(
                List<Map<String, Object>> base, String connId, String instanceId,
                Long fromMs, Long toMs, String interval, String agg, int limit) {
            this.capturedConn = connId;
            this.capturedInstance = instanceId;
            return base;
        }
    }

    private static List<Map<String, Object>> emptyBase() {
        return new ArrayList<>(Collections.<Map<String, Object>>emptyList());
    }

    @Test
    public void explicitInstanceWinsAndFallsBackToConnectionLookup() {
        CapturingService svc = new CapturingService();
        svc.fillIndexSeries(emptyBase(), "cc-1", "aliyun", "es-cn-explicit",
                null, null, "1m", "avg", 200);
        assertThat(svc.capturedConn).isEqualTo("cc-1");
        assertThat(svc.capturedInstance).isEqualTo("es-cn-explicit");

        svc.capturedInstance = null;
        svc.fillIndexSeries(emptyBase(), "cc-1", null, null,
                null, null, "1m", "avg", 200);
        assertThat(svc.capturedInstance).isEqualTo("from-lookup");
    }

    @Test
    public void nonAliyunProviderSkipsEmonFill() {
        CapturingService svc = new CapturingService();
        List<Map<String, Object>> base = emptyBase();
        List<Map<String, Object>> out = svc.fillIndexSeries(base, "cc-1", "tencent", "es-tencent",
                null, null, "1m", "avg", 200);
        assertThat(svc.capturedInstance).isNull();
        assertThat(out).isSameAs(base);
    }

    @Test
    public void missingInstanceAndLookupReturnsBaseUnchanged() {
        CapturingService svc = new CapturingService();
        svc.capturedInstance = null;
        List<Map<String, Object>> base = emptyBase();
        /* 连接反查也落空（cloudInstanceIdOfConn 覆写为 null 的变体） */
        CapturingService noLookup = new CapturingService() {
            @Override
            public String cloudInstanceIdOfConn(String connId) {
                return null;
            }
        };
        List<Map<String, Object>> out = noLookup.fillIndexSeries(base, "cc-1", null, null,
                null, null, "1m", "avg", 200);
        assertThat(out).isSameAs(base);
    }
}
