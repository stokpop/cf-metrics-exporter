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

import io.github.rabobank.cme.otlp.OtlpEnvironment;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class OtlpEnvironmentTest {

    private static final String SPRING = "MANAGEMENT_OTLP_METRICS_EXPORT_URL";
    private static final String OTEL_METRICS = "OTEL_EXPORTER_OTLP_METRICS_ENDPOINT";
    private static final String OTEL_BASE = "OTEL_EXPORTER_OTLP_ENDPOINT";

    @Test
    void springVariableWinsOverOpenTelemetryVariables() {
        Map<String, String> env = Map.of(SPRING, "http://spring/v1/metrics", OTEL_METRICS, "http://metrics", OTEL_BASE, "http://base");

        assertEquals("http://spring/v1/metrics", OtlpEnvironment.metricsUrl(env));
    }

    @Test
    void metricsEndpointIsUsedAsIsAndWinsOverBaseEndpoint() {
        Map<String, String> env = Map.of(OTEL_METRICS, "http://metrics/custom", OTEL_BASE, "http://base");

        assertEquals("http://metrics/custom", OtlpEnvironment.metricsUrl(env));
    }

    @Test
    void baseEndpointGetsMetricsPath() {
        assertEquals("http://base:4318/v1/metrics", OtlpEnvironment.metricsUrl(Map.of(OTEL_BASE, "http://base:4318")));
        assertEquals("http://base:4318/v1/metrics", OtlpEnvironment.metricsUrl(Map.of(OTEL_BASE, "http://base:4318/")));
    }

    @Test
    void emptyVariablesAreIgnored() {
        assertEquals("http://base/v1/metrics", OtlpEnvironment.metricsUrl(Map.of(SPRING, "", OTEL_METRICS, " ", OTEL_BASE, "http://base")));
        assertNull(OtlpEnvironment.metricsUrl(Map.of()));
    }

    @Test
    void grpcEndpointIsNotUsed() {
        assertNull(OtlpEnvironment.metricsUrl(Map.of(OTEL_BASE, "http://base:4317", "OTEL_EXPORTER_OTLP_PROTOCOL", "grpc")));
        assertNull(OtlpEnvironment.metricsUrl(Map.of(OTEL_METRICS, "http://base:4317", "OTEL_EXPORTER_OTLP_METRICS_PROTOCOL", "grpc")));
        assertEquals("http://base/v1/metrics", OtlpEnvironment.metricsUrl(Map.of(OTEL_BASE, "http://base",
                "OTEL_EXPORTER_OTLP_PROTOCOL", "grpc", "OTEL_EXPORTER_OTLP_METRICS_PROTOCOL", "http/protobuf")));
    }

    @Test
    void serviceAttributesAreTakenFromResourceAttributes() {
        Map<String, String> env = Map.of("OTEL_RESOURCE_ATTRIBUTES",
                "service.namespace=team%20a, service.instance.id = abc+1 ,deployment.environment=test,service.name=from-attributes");

        assertEquals(Map.of("service.namespace", "team a", "service.instance.id", "abc+1", "service.name", "from-attributes"),
                OtlpEnvironment.serviceAttributes(env));
    }

    @Test
    void serviceNameVariableWinsOverResourceAttributes() {
        Map<String, String> env = Map.of("OTEL_SERVICE_NAME", "from-name", "OTEL_RESOURCE_ATTRIBUTES", "service.name=from-attributes");

        assertEquals(Map.of("service.name", "from-name"), OtlpEnvironment.serviceAttributes(env));
    }

    @Test
    void invalidResourceAttributesAreIgnoredAsAWhole() {
        assertEquals(Map.of(), OtlpEnvironment.serviceAttributes(Map.of("OTEL_RESOURCE_ATTRIBUTES", "service.name=a,oops")));
        assertEquals(Map.of(), OtlpEnvironment.serviceAttributes(Map.of("OTEL_RESOURCE_ATTRIBUTES", "service.name=%zz")));
    }
}
