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

import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleAuthInterceptor;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsolePrincipal;
import io.github.dengmeiluan.esquerystudio.console.auth.ConsoleRole;
import io.github.dengmeiluan.esquerystudio.console.multicluster.ConnStore;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 云端点权限：实例/指标读面随页面，账户配置面仅 ADMIN；无鉴权部署保持直通。 */
public class CloudMonitorControllerTest {

    @Test
    public void accountsRequiresAdminButInstancesStayReadableForViewer() {
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), connStore());
        CloudMonitorController controller = new CloudMonitorController(service, connStore());

        MockHttpServletRequest admin = request(new ConsolePrincipal("admin", ConsoleRole.ADMIN, false));
        Map<String, Object> accounts = controller.accounts(admin);
        assertThat(accounts.get("providers")).isNotNull();

        MockHttpServletRequest viewer = request(new ConsolePrincipal("viewer", ConsoleRole.VIEWER, false));
        assertThatThrownBy(() -> controller.accounts(viewer))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatus().value()).isEqualTo(403));
        assertThat(controller.instances(false, viewer).get("providers")).isNotNull();
    }

    @Test
    public void anonymousDeploymentKeepsReadAndAdminFacesOpen() {
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), connStore());
        CloudMonitorController controller = new CloudMonitorController(service, connStore());
        MockHttpServletRequest anonymous = new MockHttpServletRequest();
        assertThat(controller.instances(false, anonymous).get("providers")).isNotNull();
        assertThat(controller.accounts(anonymous).get("providers")).isNotNull();
    }

    @Test
    public void adminSeesMatchesEvenWhenVisibilitySnapshotHasNoPrefetchedRows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        java.util.Map<String, Object> conn = new java.util.LinkedHashMap<>();
        conn.put("id", "conn-prd");
        conn.put("name", "prd-general-es");
        conn.put("host", "es-cn-1.elasticsearch.aliyuncs.com");
        conn.put("minRole", "VIEWER");
        rows.add(conn);
        ConnStore store = (ConnStore) Proxy.newProxyInstance(ConnStore.class.getClassLoader(),
                new Class<?>[]{ConnStore.class}, (proxy, method, args) -> {
                    if ("list".equals(method.getName())) return rows;
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt == int.class) return 0;
                    if (rt.isPrimitive()) return 0;
                    return null;
                });

        CloudInstance instance = new CloudInstance();
        instance.setProvider("aliyun");
        instance.setInstanceId("es-cn-1");
        instance.setName("prd-general-es");
        instance.setEndpoint("es-cn-1.elasticsearch.aliyuncs.com");
        CloudEsProvider fake = new CloudEsProvider() {
            @Override public String id() { return "aliyun"; }
            @Override public String label() { return "阿里云"; }
            @Override public boolean enabled() { return true; }
            @Override public boolean configured() { return true; }
            @Override public String configHint() { return null; }
            @Override public List<String> regions() { return Collections.singletonList("cn-hangzhou"); }
            @Override public ListResult listInstances() {
                return new ListResult(Collections.singletonList(instance), Collections.<String>emptyList());
            }
            @Override public CloudInstanceDetail detail(String instanceId) { return new CloudInstanceDetail(); }
            @Override public List<CloudMetricDef> metricCatalog() { return Collections.emptyList(); }
            @Override public CloudMetricResult queryMetric(String instanceId, String metric, long fromMs, long toMs,
                                                           int periodSeconds, String stat, Map<String, String> dims) {
                return new CloudMetricResult();
            }
            @Override public void close() { }
        };
        CloudMonitorService service = new CloudMonitorService(new ESQueryStudioCloudProperties(), store,
                Collections.<CloudEsProvider>singletonList(fake));
        CloudMonitorController controller = new CloudMonitorController(service, store);
        MockHttpServletRequest admin = request(new ConsolePrincipal("admin", ConsoleRole.ADMIN, false));
        Map<String, Object> out = controller.instances(false, admin);
        assertThat(out.get("linkedInstances")).isEqualTo(1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> provs = (List<Map<String, Object>>) out.get("providers");
        @SuppressWarnings("unchecked")
        List<CloudInstance> instances = (List<CloudInstance>) provs.get(0).get("instances");
        assertThat(instances.get(0).getLink()).isNotNull();
        assertThat(instances.get(0).getLink().get("connId")).isEqualTo("conn-prd");
    }

    private static MockHttpServletRequest request(ConsolePrincipal principal) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setAttribute(ConsoleAuthInterceptor.ATTR_PRINCIPAL, principal);
        return req;
    }

    private static ConnStore connStore() {
        List<Map<String, Object>> rows = new ArrayList<>();
        return (ConnStore) Proxy.newProxyInstance(ConnStore.class.getClassLoader(),
                new Class<?>[]{ConnStore.class}, (proxy, method, args) -> {
                    if ("list".equals(method.getName())) return rows;
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt.isPrimitive()) return 0;
                    return null;
                });
    }
}
