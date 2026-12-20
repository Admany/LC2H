package org.admany.lc2h.dev.diagnostics;

import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;

public final class ThreadDumpFormatter {
    private ThreadDumpFormatter() {
    }

    public static void append(StringBuilder output, ThreadInfo thread) {
        output.append('"').append(thread.getThreadName()).append("\" Id=")
            .append(thread.getThreadId()).append(' ').append(thread.getThreadState());
        if (thread.getLockInfo() != null) {
            output.append(" on ").append(thread.getLockInfo());
        }
        if (thread.getLockOwnerId() != -1) {
            output.append(" owned by \"").append(thread.getLockOwnerName())
                .append("\" Id=").append(thread.getLockOwnerId());
        }
        output.append('\n');
        StackTraceElement[] frames = thread.getStackTrace();
        for (int depth = 0; depth < frames.length; depth++) {
            output.append("\tat ").append(frames[depth]).append('\n');
            for (MonitorInfo monitor : thread.getLockedMonitors()) {
                if (monitor.getLockedStackDepth() == depth) {
                    output.append("\t- locked ").append(monitor).append('\n');
                }
            }
        }
        for (var lock : thread.getLockedSynchronizers()) {
            output.append("\t- locked synchronizer ").append(lock).append('\n');
        }
        output.append('\n');
    }
}
