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

package io.github.dengmeiluan.esquerystudio.console.boot.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class BootMappingAutoRegistrarTest {

    @Document(indexName = "orders")
    static class Order {
        @Id
        String id;

        @Field(type = FieldType.Keyword)
        String orderNo;

        @Field(type = FieldType.Text, analyzer = "ik_max_word", searchAnalyzer = "ik_smart")
        String title;

        @Field(type = FieldType.Date, format = DateFormat.date_optional_time)
        Date createdAt;

        @Field(type = FieldType.Nested)
        Address address;
    }

    static class Address {
        @Field(type = FieldType.Keyword)
        String city;
    }

    private final BootMappingAutoRegistrar registrar =
            new BootMappingAutoRegistrar(null, null, null, "startup",
                    "io.github.dengmeiluan.esquerystudio.console.boot.mapping");

    @Test
    @SuppressWarnings("unchecked")
    public void derivesCommonFieldTypesAndNestedProperties() throws Exception {
        Map<String, Object> mapping = registrar.deriveMapping(Order.class);
        Map<String, Object> props = (Map<String, Object>) mapping.get("properties");

        Map<String, Object> orderNo = (Map<String, Object>) props.get("orderNo");
        assertEquals("keyword", orderNo.get("type"));

        Map<String, Object> title = (Map<String, Object>) props.get("title");
        assertEquals("text", title.get("type"));
        assertEquals("ik_max_word", title.get("analyzer"));
        assertEquals("ik_smart", title.get("search_analyzer"));

        Map<String, Object> createdAt = (Map<String, Object>) props.get("createdAt");
        assertEquals("date", createdAt.get("type"));
        assertTrue(String.valueOf(createdAt.get("format")).contains("date_optional_time"));

        Map<String, Object> address = (Map<String, Object>) props.get("address");
        assertEquals("nested", address.get("type"));
        Map<String, Object> addressProps = (Map<String, Object>) address.get("properties");
        assertNotNull(addressProps.get("city"));

        String json = new ObjectMapper().writeValueAsString(mapping);
        assertTrue(json.contains("\"orderNo\""));
        assertTrue(json.contains("\"city\""));
    }

    @Test
    public void scansDocumentEntitiesFromConfiguredPackages() throws Exception {
        List<Class<?>> classes = registrar.scanEntities();
        assertTrue("test entity must be discovered", classes.contains(Order.class));
    }
}
