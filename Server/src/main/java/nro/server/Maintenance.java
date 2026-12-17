package nro.server;

import nro.services.Service;
import nro.utils.Log;

/**
 *
 * @author 💖 YTB KhanhDTK 💖
 * 
 *
 */
public class Maintenance extends Thread {

    public static volatile boolean isRuning = false;

    private static Maintenance i;

    private int seconds;

    private Maintenance() {

    }

    public static synchronized Maintenance gI() {
        if (i == null) {
            i = new Maintenance();
        }
        return i;
    }

    public synchronized void start(int seconds) {
        if (!isRuning) {
            isRuning = true;
            this.seconds = seconds;
            this.start();
        }
    }

    @Override
    public void run() {
        long deadline = System.nanoTime() + seconds * 1_000_000_000L;
        int previous = -1;
        while (true) {
            long left = deadline - System.nanoTime();
            if (left <= 0) {
                break;
            }
            int remaining = (int) ((left + 999_999_999L) / 1_000_000_000L);
            if (remaining != previous && (previous == -1 || remaining % 60 == 0
                    || remaining == 30 || remaining <= 10)) {
                String duration = remaining % 60 == 0 ? remaining / 60 + " phút" : remaining + " giây";
                Service.getInstance().sendThongBaoAllPlayer("Hệ thống sẽ bảo trì sau " + duration
                        + ", vui lòng thoát game để tránh mất vật phẩm");
            }
            previous = remaining;
            try {
                Thread.sleep(Math.min(1000L, (left + 999_999L) / 1_000_000L));
            } catch (InterruptedException ignored) {
                // Keep the original shutdown deadline.
            }
        }
        Log.error("BEGIN MAINTENANCE...............................");
        ServerManager.gI().close(100);
    }

}
