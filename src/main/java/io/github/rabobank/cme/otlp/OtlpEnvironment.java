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
package io.github.rabobank.cme.otlp;

import io.github.rabobank.cme.Logger;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * OTLP settings from the Spring and OpenTelemetry environment variables.
 */
public final class OtlpEnvironment {

    private static final Logger log = Logger.getLogger(OtlpEnvironment.class);

    private static final Set<String> SERVICE_ATTRIBUTES = Set.of("service.name", "service.namespace", "service.instance.id");

    private OtlpEnvironment() {
    }

    /**
     * @return the url to send metrics to, or null if none is configured
     */
    public static String metricsUrl(Map<String, String> env) {
        String springUrl = value(env, "MANAGEMENT_OTLP_METRICS_EXPORT_URL");
        if (springUrl != null) {
            return springUrl;
        }
        String metricsEndpoint = value(env, "OTEL_EXPORTER_OTLP_METRICS_ENDPOINT");
        String baseEndpoint = value(env, "OTEL_EXPORTER_OTLP_ENDPOINT");
        if (metricsEndpoint == null && baseEndpoint == null) {
            return null;
        }
        String protocol = value(env, "OTEL_EXPORTER_OTLP_METRICS_PROTOCOL");
        if (protocol == null) {
            protocol = value(env, "OTEL_EXPORTER_OTLP_PROTOCOL");
        }
        if ("grpc".equals(protocol)) {
            log.warn("OTLP protocol grpc is not supported, the OpenTelemetry endpoint is not used.");
            return null;
        }
        if (metricsEndpoint != null) {
            return metricsEndpoint;
        }
        String separator = baseEndpoint.endsWith("/") ? "" : "/";
        return baseEndpoint + separator + "v1/metrics";
    }

    /**
     * @return the service attributes set via OTEL_SERVICE_NAME and OTEL_RESOURCE_ATTRIBUTES
     */
    public static Map<String, String> serviceAttributes(Map<String, String> env) {
        Map<String, String> attributes = new HashMap<>(parseResourceAttributes(value(env, "OTEL_RESOURCE_ATTRIBUTES")));
        attributes.keySet().retainAll(SERVICE_ATTRIBUTES);
        String serviceName = value(env, "OTEL_SERVICE_NAME");
        if (serviceName != null) {
            attributes.put("service.name", serviceName);
        }
        return attributes;
    }

    // format: key1=value1,key2=value2 with percent encoded values, invalid input is ignored as a whole
    private static Map<String, String> parseResourceAttributes(String resourceAttributes) {
        Map<String, String> attributes = new HashMap<>();
        if (resourceAttributes == null) {
            return attributes;
        }
        for (String entry : resourceAttributes.split(",")) {
            int equalsIndex = entry.indexOf('=');
            if (equalsIndex < 0) {
                log.warn("OTEL_RESOURCE_ATTRIBUTES is ignored, no '=' in '%s'.", entry);
                return Map.of();
            }
            String attributeValue = entry.substring(equalsIndex + 1).trim();
            try {
                // URLDecoder reads '+' as a space, here it is a literal '+'
                String decoded = URLDecoder.decode(attributeValue.replace("+", "%2B"), StandardCharsets.UTF_8);
                if (!decoded.isEmpty()) {
                    attributes.put(entry.substring(0, equalsIndex).trim(), decoded);
                }
            } catch (IllegalArgumentException e) {
                log.warn("OTEL_RESOURCE_ATTRIBUTES is ignored, invalid value '%s'.", attributeValue);
                return Map.of();
            }
        }
        return attributes;
    }

    private static String value(Map<String, String> env, String name) {
        String value = env.get(name);
        return value == null || value.isBlank() ? null : value.trim();
    }
}
