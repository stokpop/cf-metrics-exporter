/*
 * Copyright (C) 2026 Peter Paul Bakker - Rabobank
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
package io.github.rabobank.cme;

import com.github.tomakehurst.wiremock.common.Json;
import io.github.rabobank.cme.domain.ApplicationInfo;
import io.github.rabobank.cme.otlp.OtlpRpsExporter;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OtlpRpsExporterTest {

    @Test
    void payloadContainsResourceAttributes() throws Exception {
        // Given
        ApplicationInfo ai = new ApplicationInfo("app-id", 1, "app-name", "space", "org");
        OtlpRpsExporter exp = new OtlpRpsExporter(URI.create("http://example/v1/metrics"), ai, null, Map.of());
        // When
        Method m = OtlpRpsExporter.class.getDeclaredMethod("buildOtlpJson", List.class, long.class);
        m.setAccessible(true);
        String json = (String) m.invoke(exp, List.of(new Gauge("custom_throughput", 42, "1/s")), 123L);
        // Then
        assertTrue(json.contains("\"name\": \"custom_throughput\""));
        assertTrue(json.contains("\"asDouble\": 42"));
        assertTrue(json.contains("cf_application_name"));
        assertTrue(json.contains("app-name"));
        assertTrue(json.contains("cf_space_name"));
        assertTrue(json.contains("space"));
        assertTrue(json.contains("cf_organization_name"));
        assertTrue(json.contains("org"));
        assertTrue(json.contains("cf_instance_index"));
        assertTrue(json.contains("1"));
    }

    @Test
    void payloadContainsGaugeNameUnitAndValue() throws Exception {
        // Given
        ApplicationInfo ai = new ApplicationInfo("app-id", 1, "app-name", "space", "org");
        OtlpRpsExporter exp = new OtlpRpsExporter(URI.create("http://example/v1/metrics"), ai, null, Map.of());
        // When
        Method m = OtlpRpsExporter.class.getDeclaredMethod("buildOtlpJson", List.class, long.class);
        m.setAccessible(true);
        String json = (String) m.invoke(exp, List.of(new Gauge("direct_memory_used", 3_000_000_000L, "By")), 123L);
        // Then
        assertTrue(json.contains("\"name\": \"direct_memory_used\""));
        assertTrue(json.contains("\"unit\": \"By\""));
        assertTrue(json.contains("\"asDouble\": 3000000000"));
    }

    @Test
    void payloadContainsAllGaugesAsSeparateMetrics() throws Exception {
        // Given
        ApplicationInfo ai = new ApplicationInfo("app-id", 1, "app-name", "space", "org");
        OtlpRpsExporter exp = new OtlpRpsExporter(URI.create("http://example/v1/metrics"), ai, null, Map.of());
        // When
        Method m = OtlpRpsExporter.class.getDeclaredMethod("buildOtlpJson", List.class, long.class);
        m.setAccessible(true);
        String json = (String) m.invoke(exp, List.of(new Gauge("first", 1, "By"), new Gauge("second", 2, "By")), 123L);
        // Then
        Map<?, ?> payload = Json.read(json, Map.class);
        Map<?, ?> resource = (Map<?, ?>) ((List<?>) payload.get("resourceMetrics")).get(0);
        Map<?, ?> scope = (Map<?, ?>) ((List<?>) resource.get("scopeMetrics")).get(0);
        List<?> names = ((List<?>) scope.get("metrics")).stream()
                .map(metric -> ((Map<?, ?>) metric).get("name"))
                .collect(Collectors.toList());
        assertEquals(List.of("first", "second"), names);
    }

    @Test
    void payloadContainsOpenTelemetryServiceAttributes() throws Exception {
        // Given
        ApplicationInfo ai = new ApplicationInfo("app-id", 1, "app-name", "space", "org");
        OtlpRpsExporter exp = new OtlpRpsExporter(URI.create("http://example/v1/metrics"), ai, null, Map.of());
        // When
        Method m = OtlpRpsExporter.class.getDeclaredMethod("buildOtlpJson", List.class, long.class);
        m.setAccessible(true);
        String json = (String) m.invoke(exp, List.of(new Gauge("first", 1, "By")), 123L);
        // Then
        Map<?, ?> payload = Json.read(json, Map.class);
        Map<?, ?> resourceMetrics = (Map<?, ?>) ((List<?>) payload.get("resourceMetrics")).get(0);
        List<?> attributes = (List<?>) ((Map<?, ?>) resourceMetrics.get("resource")).get("attributes");
        Map<Object, Object> values = attributes.stream()
                .map(attribute -> (Map<?, ?>) attribute)
                .collect(Collectors.toMap(attribute -> attribute.get("key"),
                        attribute -> ((Map<?, ?>) attribute.get("value")).get("stringValue")));
        assertEquals("app-name", values.get("service.name"));
        assertEquals("org.space", values.get("service.namespace"));
        // UUID version 5 of "app-id:1" in the OpenTelemetry service.instance.id namespace
        assertEquals("9681c727-fa9c-52db-9427-55213b454a56", values.get("service.instance.id"));
        assertEquals("app-name", values.get("cf_application_name"));
    }

    @Test
    void serviceAttributesFromTheEnvironmentReplaceTheDefaults() throws Exception {
        // Given
        ApplicationInfo ai = new ApplicationInfo("app-id", 1, "app-name", "space", "org");
        OtlpRpsExporter exp = new OtlpRpsExporter(URI.create("http://example/v1/metrics"), ai, null,
                Map.of("OTEL_RESOURCE_ATTRIBUTES", "service.instance.id=from-env"));
        // When
        Method m = OtlpRpsExporter.class.getDeclaredMethod("buildOtlpJson", List.class, long.class);
        m.setAccessible(true);
        String json = (String) m.invoke(exp, List.of(new Gauge("first", 1, "By")), 123L);
        // Then
        assertTrue(json.contains("{\"key\":\"service.instance.id\",\"value\":{\"stringValue\":\"from-env\"}}"));
        assertEquals(1, json.split("service.instance.id", -1).length - 1);
        assertTrue(json.contains("{\"key\":\"service.name\",\"value\":{\"stringValue\":\"app-name\"}}"));
    }
}
