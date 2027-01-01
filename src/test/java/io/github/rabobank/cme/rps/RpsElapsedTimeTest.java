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
package io.github.rabobank.cme.rps;

import org.junit.jupiter.api.Test;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RpsElapsedTimeTest {

    // just short of 10 seconds: counted as 9 whole seconds this would give 11 instead of 10 requests per second
    private static final long ELAPSED_MILLIS = 9_900;

    public interface RequestProcessorMBean {
        // lower case: Tomcat names the attribute "requestCount"
        int getrequestCount();
    }

    public static class RequestProcessor implements RequestProcessorMBean {
        @Override
        public int getrequestCount() {
            return 100;
        }
    }

    @Test
    void springRequestRpsUsesElapsedMilliseconds() throws Exception {
        SpringRequestRPS rps = new SpringRequestRPS();
        atomicLong(SpringRequestRPS.class, "LAST_RESET_TIME", null).set(0);
        rps.rps();
        for (int i = 0; i < 100; i++) {
            SpringRequestRPS.incrementRequestCount();
        }
        atomicLong(SpringRequestRPS.class, "LAST_RESET_TIME", null).set(System.currentTimeMillis() - ELAPSED_MILLIS);

        assertEquals(10, rps.rps());
    }

    @Test
    void tomcatMBeanRpsUsesElapsedMilliseconds() throws Exception {
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        ObjectName name = new ObjectName("Tomcat:type=GlobalRequestProcessor,name=\"http-nio-test\"");
        server.registerMBean(new RequestProcessor(), name);
        try {
            TomcatMBeanRPS rps = new TomcatMBeanRPS();
            atomicLong(TomcatMBeanRPS.class, "lastTimestampMillis", rps).set(System.currentTimeMillis() - ELAPSED_MILLIS);

            assertEquals(10, rps.rps());
        } finally {
            server.unregisterMBean(name);
        }
    }

    private static AtomicLong atomicLong(Class<?> type, String fieldName, Object instance) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (AtomicLong) field.get(instance);
    }
}
