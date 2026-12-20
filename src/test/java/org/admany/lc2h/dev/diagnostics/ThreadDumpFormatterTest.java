package org.admany.lc2h.dev.diagnostics;

import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThreadDumpFormatterTest {
    @Test
    void retainsEveryCapturedFrame() {
        var info = ManagementFactory.getThreadMXBean()
            .getThreadInfo(Thread.currentThread().getId(), Integer.MAX_VALUE);
        assertTrue(info.getStackTrace().length > 8);
        StringBuilder output = new StringBuilder();
        ThreadDumpFormatter.append(output, info);
        assertEquals(info.getStackTrace().length,
            output.toString().lines().filter(line -> line.startsWith("\tat ")).count());
        assertTrue(output.toString().contains(info.getStackTrace()[info.getStackTrace().length - 1].toString()));
    }
}
