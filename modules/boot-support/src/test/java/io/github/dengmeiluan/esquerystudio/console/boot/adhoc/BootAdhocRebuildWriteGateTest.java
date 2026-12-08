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

import org.junit.Test;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** boot-support 托管重建的写门槛：不许绕过 allow-writes，读面仍可用。 */
public class BootAdhocRebuildWriteGateTest {

    @Test
    public void everyMutatingEndpointIsDeniedByDefault() throws Exception {
        BootAdhocRebuildController controller = controller(false, true);
        assertEquals(403, controller.start(Collections.<String, Object>emptyMap()).getStatusCodeValue());
        assertEquals(403, controller.abort("job-1").getStatusCodeValue());
        assertEquals(403, controller.confirmSwitch("job-1").getStatusCodeValue());
        assertEquals(403, controller.retry(body("job-1")).getStatusCodeValue());
        assertEquals(403, controller.throttle("job-1", body("job-1")).getStatusCodeValue());
        ResponseEntity<Map<String, Object>> abort = controller.abort("job-1");
        assertEquals("WRITES_DISABLED", abort.getBody().get("code"));
    }

    @Test
    public void readsStayAvailableWithoutWriteSwitch() throws Exception {
        BootAdhocRebuildController controller = controller(false, true);
        ResponseEntity<java.util.List<Map<String, Object>>> jobs = controller.jobs();
        assertEquals(200, jobs.getStatusCodeValue());
        assertTrue(jobs.getBody().isEmpty());
    }

    @Test
    public void anonymousCallersAreRejectedBeforeWriteSwitch() throws Exception {
        BootAdhocRebuildController controller = controller(false, false);
        assertEquals(401, controller.abort("job-1").getStatusCodeValue());
        assertEquals(401, controller.jobs().getStatusCodeValue());
        assertTrue(controller.jobs().getBody().isEmpty());
    }

    private static BootAdhocRebuildController controller(boolean allowWrites, boolean bootstrapAuth)
            throws Exception {
        BootAdhocRebuildController controller =
                new BootAdhocRebuildController(new BootAdhocRebuildService(null));
        set(controller, "allowWrites", allowWrites);
        set(controller, "bootstrapAuth", bootstrapAuth);
        return controller;
    }

    private static Map<String, Object> body(String jobId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobId", jobId);
        return body;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
