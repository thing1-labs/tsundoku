package org.booklore.tsundoku.report;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.AppenderBase;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * What a problem report may say about the server side (hl-67n.41): each user's last requests and
 * the warnings and errors logged while they ran, found by request id. Kept in memory only, for an
 * hour, and redacted as it is recorded, so a report can quote it without anyone reading the server
 * log.
 */
@Component
public class RecentRequests {

    static final int PER_USER = 20;
    static final int LINES_PER_REQUEST = 20;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    public record Entry(String id, Instant at, String method, String path, int status, long millis, List<String> log) {
    }

    private final Cache<Long, Deque<Entry>> byUser = Caffeine.newBuilder().maximumSize(1000).expireAfterWrite(Duration.ofHours(1)).build();
    private final Cache<String, List<String>> logById = Caffeine.newBuilder().maximumSize(5000).expireAfterWrite(Duration.ofHours(1)).build();
    private Appender appender;

    public void record(long userId, Entry entry) {
        Deque<Entry> q = byUser.get(userId, k -> new ArrayDeque<>());
        synchronized (q) {
            q.addFirst(entry);
            while (q.size() > PER_USER) {
                q.removeLast();
            }
        }
    }

    void recordLog(String requestId, String line) {
        List<String> lines = logById.get(requestId, k -> new ArrayList<>());
        synchronized (lines) {
            if (lines.size() < LINES_PER_REQUEST) {
                lines.add(Redact.text(line));
            }
        }
    }

    /** Newest first, each with the log lines of its request. */
    public List<Entry> forUser(long userId) {
        Deque<Entry> q = byUser.getIfPresent(userId);
        if (q == null) {
            return List.of();
        }
        List<Entry> out = new ArrayList<>();
        synchronized (q) {
            for (Entry e : q) {
                List<String> lines = logById.getIfPresent(e.id());
                List<String> copy;
                if (lines == null) {
                    copy = List.of();
                } else {
                    synchronized (lines) {
                        copy = List.copyOf(lines);
                    }
                }
                out.add(new Entry(e.id(), e.at(), e.method(), e.path(), e.status(), e.millis(), copy));
            }
        }
        return out;
    }

    @PostConstruct
    void attach() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext ctx)) {
            return;
        }
        appender = new Appender(this);
        appender.setContext(ctx);
        appender.setName("tsundoku-report");
        appender.start();
        ctx.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
    }

    @PreDestroy
    void detach() {
        if (appender != null && LoggerFactory.getILoggerFactory() instanceof LoggerContext ctx) {
            ctx.getLogger(Logger.ROOT_LOGGER_NAME).detachAppender(appender);
            appender.stop();
        }
    }

    static String format(ILoggingEvent e) {
        String logger = e.getLoggerName();
        String shortName = logger == null ? "" : logger.substring(logger.lastIndexOf('.') + 1);
        StringBuilder b = new StringBuilder()
                .append(TIME.format(Instant.ofEpochMilli(e.getTimeStamp()))).append(' ')
                .append(e.getLevel()).append(' ').append(shortName).append(": ").append(e.getFormattedMessage());
        for (IThrowableProxy t = e.getThrowableProxy(); t != null; t = t.getCause()) {
            b.append(" | ").append(t.getClassName()).append(": ").append(t.getMessage());
        }
        return b.toString();
    }

    /** Copies WARN and ERROR lines that belong to a request into the buffer. */
    static final class Appender extends AppenderBase<ILoggingEvent> {
        private final RecentRequests owner;

        Appender(RecentRequests owner) {
            this.owner = owner;
        }

        @Override
        protected void append(ILoggingEvent e) {
            if (!e.getLevel().isGreaterOrEqual(Level.WARN)) {
                return;
            }
            String id = e.getMDCPropertyMap().get(RequestIds.MDC_KEY);
            if (id != null) {
                owner.recordLog(id, format(e));
            }
        }
    }
}
