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

import io.github.dengmeiluan.esquerystudio.console.boot.auth.ConsoleAuthProvider;
import io.github.dengmeiluan.esquerystudio.console.boot.auth.ConsolePrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** boot-support 的托管重建 API：与完整控制台同路径、同最小契约。 */
@RestController
@RequestMapping("/api/adhoc-rebuild")
public class BootAdhocRebuildController {

    private static final MediaType JSON = MediaType.APPLICATION_JSON;

    private final BootAdhocRebuildService service;

    @Autowired(required = false)
    private ConsoleAuthProvider authProvider;

    @Value("${esquerystudio.boot.dev-bootstrap-auth:false}")
    private boolean bootstrapAuth;

    @Value("${esquerystudio.boot.allow-writes:false}")
    private boolean allowWrites;

    public BootAdhocRebuildController(BootAdhocRebuildService service) {
        this.service = service;
    }

    @GetMapping("/prepare")
    public ResponseEntity<Map<String, Object>> prepare(@RequestParam("index") String index) throws Exception {
        return authenticated() ? ResponseEntity.ok(service.prepare(index)) : unauthorized();
    }

    @PostMapping("/start")
    public ResponseEntity<Map<String, Object>> start(@RequestBody Map<String, Object> body) throws Exception {
        if (!authenticated()) return unauthorized();
        if (!allowWrites) return writesDisabled();
        return ResponseEntity.ok(service.start(body));
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status(@RequestParam("jobId") String jobId) {
        return authenticated() ? ResponseEntity.ok(service.status(jobId)) : unauthorized();
    }

    @GetMapping("/jobs")
    public ResponseEntity<java.util.List<Map<String, Object>>> jobs() {
        return authenticated() ? ResponseEntity.ok(service.listJobs()) : unauthorizedList();
    }

    @GetMapping("/jobs/{jobId}/events")
    public ResponseEntity<Map<String, Object>> events(@PathVariable("jobId") String jobId) {
        return authenticated() ? ResponseEntity.ok(service.events(jobId)) : unauthorized();
    }

    @PostMapping("/abort")
    public ResponseEntity<Map<String, Object>> abort(@RequestParam("jobId") String jobId) throws Exception {
        if (!authenticated()) return unauthorized();
        // abort 会撤掉 Elasticsearch 的 _reindex 任务，属于写操作，必须与 start/confirm 同门槛。
        if (!allowWrites) return writesDisabled();
        return ResponseEntity.ok(service.abort(jobId));
    }

    @PostMapping("/confirm-switch")
    public ResponseEntity<Map<String, Object>> confirmSwitch(@RequestParam("jobId") String jobId) throws Exception {
        if (!authenticated()) return unauthorized();
        if (!allowWrites) return writesDisabled();
        return ResponseEntity.ok(service.confirmSwitch(jobId));
    }

    @PostMapping("/retry")
    public ResponseEntity<Map<String, Object>> retry(@RequestBody Map<String, Object> body) throws Exception {
        if (!authenticated()) return unauthorized();
        if (!allowWrites) return writesDisabled();
        String jobId = body.get("jobId") == null ? null : String.valueOf(body.get("jobId"));
        @SuppressWarnings("unchecked")
        Map<String, Object> overrides = body.get("overrides") instanceof Map
                ? (Map<String, Object>) body.get("overrides") : null;
        return ResponseEntity.ok(service.retry(jobId, overrides));
    }

    @DeleteMapping("/jobs/{jobId}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable("jobId") String jobId) {
        return authenticated() ? ResponseEntity.ok(service.delete(jobId)) : unauthorized();
    }

    @DeleteMapping("/jobs")
    public ResponseEntity<Map<String, Object>> cleanup(@RequestParam("olderThanDays") int olderThanDays) {
        return authenticated() ? ResponseEntity.ok(service.deleteOlderThan(olderThanDays)) : unauthorized();
    }

    @PostMapping("/jobs/{jobId}/throttle")
    public ResponseEntity<Map<String, Object>> throttle(@PathVariable("jobId") String jobId,
                                                        @RequestBody Map<String, Object> body) throws Exception {
        if (!authenticated()) return unauthorized();
        if (!allowWrites) return writesDisabled();
        Object rps = body.get("requestsPerSecond");
        if (!(rps instanceof Number)) {
            throw new IllegalArgumentException("requestsPerSecond 必须为数字（-1 表示恢复全速）");
        }
        return ResponseEntity.ok(service.throttle(jobId, ((Number) rps).doubleValue()));
    }

    private boolean authenticated() {
        if (bootstrapAuth) return true;
        if (authProvider == null) return false;
        Optional<ConsolePrincipal> principal = authProvider.currentPrincipal();
        return principal != null && principal.isPresent();
    }

    private static ResponseEntity<Map<String, Object>> writesDisabled() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "WRITES_DISABLED");
        body.put("message", "writes disabled: esquerystudio.boot.allow-writes=false");
        return ResponseEntity.status(403).contentType(JSON).body(body);
    }

    private static ResponseEntity<Map<String, Object>> unauthorized() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "UNAUTHORIZED");
        body.put("message", "host auth not configured");
        return ResponseEntity.status(401).contentType(JSON).body(body);
    }

    private static ResponseEntity<java.util.List<Map<String, Object>>> unauthorizedList() {
        return ResponseEntity.status(401).contentType(JSON).body(java.util.Collections.emptyList());
    }
}
