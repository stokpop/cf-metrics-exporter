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

import io.github.rabobank.cme.Gauge;
import io.github.rabobank.cme.Logger;
import io.github.rabobank.cme.MetricEmitter;
import io.github.rabobank.cme.domain.ApplicationInfo;
import io.github.rabobank.cme.util.HttpUtil;
import io.github.rabobank.cme.util.NameBasedUuid;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * OTLP HTTP JSON exporter for RPS metric and gauges.
 * Sends Gauge datapoint with resource attributes from Cloud Foundry.
 */
public class OtlpRpsExporter implements MetricEmitter {

    private static final Logger log = Logger.getLogger(OtlpRpsExporter.class);

    // namespace the OpenTelemetry semantic conventions define for a UUID version 5 as service.instance.id
    private static final UUID SERVICE_INSTANCE_ID_NAMESPACE = UUID.fromString("4d63009a-8d0f-11ee-aad7-4c796ed8e320");

    private final URI otlpMetricsUri; // e.g. http://host:4318/v1/metrics
    private final ApplicationInfo app;
    private final Map<String, String> serviceAttributes;
    private final String environmentTagKey;
    private final String environmentTagValue;

    private final HttpClient httpClient;

    public OtlpRpsExporter(URI otlpMetricsUri, ApplicationInfo app, String environmentVarName, Map<String, String> env) {
        this.otlpMetricsUri = otlpMetricsUri;
        this.app = app;
        this.serviceAttributes = serviceAttributes(app, OtlpEnvironment.serviceAttributes(env));
        this.environmentTagKey = environmentVarName;
        this.environmentTagValue = environmentVarName == null ? null : env.get(environmentVarName);
        this.httpClient = HttpClient.newHttpClient(); // no basic auth or mTLS supported as of now
    }

    private static Map<String, String> serviceAttributes(ApplicationInfo app, Map<String, String> fromEnv) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("service.namespace", app.getOrganizationName() + "." + app.getSpaceName());
        attributes.put("service.name", app.getApplicationName());
        // the same after a restart, so a restart does not start new series
        attributes.put("service.instance.id", NameBasedUuid.version5(SERVICE_INSTANCE_ID_NAMESPACE,
                app.getApplicationId() + ":" + app.getIndex()).toString());
        attributes.putAll(fromEnv);
        return attributes;
    }

    @Override
    public void emitMetric(String metricName, int currentRps) {
        log.debug("Sending RPS: %d", currentRps);
        send(List.of(new Gauge(metricName, currentRps, "1/s")));
    }

    @Override
    public boolean supportsGauges() {
        return true;
    }

    @Override
    public void emitGauges(List<Gauge> gauges) {
        send(gauges);
    }

    // one request for all metrics: every request blocks the scheduler thread
    private void send(List<Gauge> gauges) {
        try {
            String body = buildOtlpJson(gauges, calculateCurrentTimeNanos());
            HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(otlpMetricsUri)
                    .timeout(HttpUtil.HTTP_REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(publisher)
                    .build();

            HttpUtil.sendRequest(httpClient, request);

        } catch (Exception t) {
            log.error("Failed to send OTLP metrics", t);
        }
    }

    @Override
    public String name() {
        return "OtlpRpsExporter";
    }

    private static long calculateCurrentTimeNanos() {
        Instant now = Instant.now();
        return now.getEpochSecond() * 1_000_000_000 + now.getNano();
    }

    private String buildOtlpJson(List<Gauge> gauges, long timeUnixNano) {
        StringBuilder resourceAttrs = new StringBuilder();
        // OpenTelemetry service attributes, for example used by Prometheus for the job and instance labels
        serviceAttributes.forEach((key, value) -> appendAttr(resourceAttrs, key, value));
        // application, space, org, instance number
        appendAttr(resourceAttrs, "cf_application_name", app.getApplicationName());
        appendAttr(resourceAttrs, "cf_space_name", app.getSpaceName());
        appendAttr(resourceAttrs, "cf_organization_name", app.getOrganizationName());
        appendAttr(resourceAttrs, "cf_instance_index", String.valueOf(app.getIndex()));
        if (environmentTagKey != null && environmentTagValue != null) {
            appendAttr(resourceAttrs, "environment", environmentTagValue);
        }
        // Remove trailing comma if present
        String attrsJson = resourceAttrs.length() > 0 ? resourceAttrs.substring(0, resourceAttrs.length() - 1) : "";

        String metricsJson = gauges.stream()
                .map(gauge -> buildMetricJson(gauge, timeUnixNano))
                .collect(Collectors.joining(",\n"));

        // Build minimal OTLP JSON (metrics/v1) with a Gauge datapoint per metric
        return "{\n" +
            "  \"resourceMetrics\": [ {\n" +
            "    \"resource\": { \"attributes\": [" + attrsJson + "] },\n" +
            "    \"scopeMetrics\": [ {\n" +
            "      \"metrics\": [\n" +
            metricsJson + "\n" +
            "      ]\n" +
            "    } ]\n" +
            "  } ]\n" +
            "}";
    }

    private static String buildMetricJson(Gauge gauge, long timeUnixNano) {
        return "      {\n" +
            "        \"name\": \"" + gauge.name() + "\",\n" +
            "        \"unit\": \"" + gauge.unit() + "\",\n" +
            "        \"gauge\": { \"dataPoints\": [ {\n" +
            "          \"asDouble\": " + gauge.value() + ",\n" +
            "          \"timeUnixNano\": " + timeUnixNano + "\n" +
            "        } ] }\n" +
            "      }";
    }

    private static void appendAttr(StringBuilder sb, String key, String value) {
        if (value == null) {
            return;
        }
        sb.append("{\"key\":\"").append(escape(key)).append("\",\"value\":{\"stringValue\":\"")
          .append(escape(value)).append("\"}},");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

}
