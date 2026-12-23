package io.github.lif0.ambientdash;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Counts GT6 receive packets on stdin. Does not open a port or start a capture. */
public final class Gt6CanProbe {
    private static final Pattern SERIAL = Pattern.compile(
        "^\\s*([0-9]+\\.[0-9]+)\\s+.*?SerialPortData:\\s+receiveData:\\s+(.*)$");
    private static final Pattern MARKER = Pattern.compile(
        "^\\s*([0-9]+\\.[0-9]+)\\s+.*?FeedbackActivity:\\s+LOG_MCU_CAN([123])_CAPTURE_(START|SAVE|END)\\s*$");


    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        Gt6CanStream stream = new Gt6CanStream();
        int dashboard = 0, nonzeroTail = 0, bad = 0, temps = 0, levels = 0;
        int[] min = {255,255,255,255}, max = new int[4];
        int zeroRpm = 0, invalidDashboard = 0;
        int recording = 0, saving = 0, outside = 0;
        long saveAt = -1, lastAfterSave = -1;
        int late = 0;
        String phase = "unmarked";
        for (String line; (line = in.readLine()) != null;) {
            Matcher marker = MARKER.matcher(line);
            if (marker.find()) {
                phase = marker.group(3);
                long markerTime = Math.round(Double.parseDouble(marker.group(1)) * 1000);
                stream.stop();
                // The envelope has no bus number. Decode only a known CAN1 session.
                boolean can1 = "1".equals(marker.group(2));
                if (can1 && "END".equals(phase) && saveAt >= 0 && markerTime >= saveAt) {
                    System.out.printf(Locale.ROOT, "CAN1_after_save=%d last_delay_ms=%s save_to_end_ms=%d%n",
                            late, lastAfterSave >= saveAt ? Long.toString(lastAfterSave - saveAt) : "n/a",
                            markerTime - saveAt);
                }
                if (can1 && "START".equals(phase)) stream.start();
                saveAt = can1 && "SAVE".equals(phase) ? markerTime : -1;
                lastAfterSave = -1;
                late = 0;
                continue;
            }
            Matcher m = SERIAL.matcher(line);
            if (!m.matches()) continue;
            byte[] b = Gt6CanStream.parse(m.group(2));
            if (b == null || b.length < 5) continue;
            long time = Math.round(Double.parseDouble(m.group(1)) * 1000);
            if (b[2] == 0x11) stream.accept(b, time);
            if ((b[2] & 255) != 0xa1) continue;
            if (b[4] == 0x19 && b.length == 24) {
                if (!Gt6CanStream.validPacket(b)) {
                    invalidDashboard++;
                    continue;
                }
                dashboard++;
                if (b[13] == 0 && b[14] == 0) zeroRpm++;
                for (int i = 0; i < 4; i++) {
                    int value = b[19+i] & 255;
                    min[i] = Math.min(min[i], value);
                    max[i] = Math.max(max[i], value);
                }
                if ((b[19] | b[20] | b[21] | b[22]) != 0) nonzeroTail++;
            }
            if (b[4] != 0x1d) continue;
            if (Gt6CanStream.frameId(b) < 0) { bad++; continue; }
            if ("START".equals(phase)) recording++;
            else if ("SAVE".equals(phase)) {
                saving++;
                if (saveAt >= 0) {
                    late++;
                    lastAfterSave = time;
                }
            }
            else outside++;
            int updated = stream.accept(b, time);
            if (updated == Gt6CanStream.TEMPERATURES) temps++;
            if (updated == Gt6CanStream.LEVEL) levels++;
        }
        stream.stop();
        if (dashboard > 0) {
            System.out.printf(Locale.ROOT, "zero_rpm=%d invalid_dashboard=%d tail_min_max", zeroRpm, invalidDashboard);
            for (int i = 0; i < 4; i++) System.out.printf(Locale.ROOT, " %02x-%02x", min[i], max[i]);
            System.out.println();
        }
        System.out.printf(Locale.ROOT, "dashboard=%d nonzero_tail=%d CAN=%d invalid=%d "
                + "recording=%d saving=%d outside_markers=%d CAN1_temperature=%d CAN1_level=%d%n",
                dashboard, nonzeroTail, recording + saving + outside, bad, recording, saving, outside,
                temps, levels);
    }
}
