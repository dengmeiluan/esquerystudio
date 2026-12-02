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

import static org.assertj.core.api.Assertions.assertThat;

/** E-Mon 流控识别：只对 Throttling.User 重试，普通 400（如 project not found）不重试。 */
public class AliyunEmonThrottleTest {

    @Test
    public void detectsUserFlowControl() {
        String body = "{\"RequestId\":\"01A22BB7-5D3C-5176-A7B1-B68EF5C90DF\","
                + "\"Message\":\"Request was denied due to user flow control.\","
                + "\"Recommend\":\"https://api.aliyun.com/troubleshoot?q=Throttling.User&product=elasticsearch\"}";
        assertThat(AliyunEsCloudProvider.isEmonFlowControl(400, body)).isTrue();
        assertThat(AliyunEsCloudProvider.isEmonFlowControl(400, "Throttling.User")).isTrue();
    }

    @Test
    public void doesNotRetryBusinessErrors() {
        assertThat(AliyunEsCloudProvider.isEmonFlowControl(400,
                "{\"Message\":\"project id not found\"}")).isFalse();
        assertThat(AliyunEsCloudProvider.isEmonFlowControl(500,
                "{\"Message\":\"Request was denied due to user flow control.\"}")).isFalse();
        assertThat(AliyunEsCloudProvider.isEmonFlowControl(200, "")).isFalse();
    }
}
