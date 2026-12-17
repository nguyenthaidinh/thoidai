package nro.server;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Properties;

final class AutoMaintenance {
    private static final int WARNING_SECONDS = 300;

    static LocalTime readTime(Properties config) {
        String enabled = config.getProperty("server.maintenance.enabled", "true").trim();
        if ("false".equalsIgnoreCase(enabled)) {
            return null;
        }
        String time = config.getProperty("server.maintenance.time", "05:00").trim();
        if (!"true".equalsIgnoreCase(enabled) || !time.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) {
            System.err.println("Invalid server.maintenance.enabled or server.maintenance.time (HH:mm). Auto maintenance disabled.");
            return null;
        }
        return LocalTime.parse(time);
    }

    static ZonedDateTime nextShutdown(ZonedDateTime now, LocalTime time) {
        ZonedDateTime today = now.toLocalDate().atTime(time).atZone(now.getZone());
        return today.isAfter(now) ? today : today.plusDays(1);
    }

    static void schedule(LocalTime time) {
        if (time == null) {
            return;
        }
        ZonedDateTime target = nextShutdown(ZonedDateTime.now(), time);
        Thread timer = new Thread(() -> {
            try {
                while (!Maintenance.isRuning) {
                    long remaining = Duration.between(ZonedDateTime.now(), target).toMillis();
                    if (remaining <= WARNING_SECONDS * 1000L) {
                        Maintenance.gI().start((int) Math.max(1, (remaining + 999) / 1000));
                        return;
                    }
                    Thread.sleep(Math.min(60000L, remaining - WARNING_SECONDS * 1000L));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "AutoMaintenance");
        timer.setDaemon(true);
        timer.start();
    }
}
