package io.github.lif0.ambientdash;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Replay the already emitted serial lines through the trial decoder without storing the trip. */
public final class Gt6SpeedReplay {
    public static void main(String[] args) throws Exception {
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in));
        Gt6Sample sample = new Gt6Sample();
        int windows = 0, moving = 0, usable = 0, gt6 = 0, raw = 0;
        List<Integer> intervals = new ArrayList<>();
        long previous = -1;
        String line;
        while ((line = input.readLine()) != null) {
            line = line.trim();
            int split = line.indexOf(' ');
            if (split < 0 || !line.contains("SerialPortData:")) continue;
            long time = Math.round(Double.parseDouble(line.substring(0, split)) * 1000);
            if (line.contains("sendData: 0xf2 0x00 0x70 0x03 0x0f 0x01 0x01")) {
                if (sample.armTrial(time)) windows++;
                previous = -1;
            }
            sample.line(line, time, time);
            if (sample.failed()) {
                sample = new Gt6Sample();
                previous = -1;
            }
            int start = line.indexOf("receiveData: ");
            if (start < 0) continue;
            byte[] b = Gt6CanStream.parse(line.substring(start+13));
            if (!Gt6CanStream.validPacket(b) || (b[2]&255) != 0xa1) continue;
            if (b[4] == 0x19 && b.length == 24) gt6 = ((b[11]&255)<<8) | (b[12]&255);
            if (Gt6CanStream.frameId(b) != 0x1a0) continue;
            raw++;
            if (gt6 <= 3) continue;
            moving++;
            if (sample.read(time).liveSpeed == null) continue;
            usable++;
            if (previous >= 0) intervals.add((int)(time - previous));
            previous = time;
        }
        Collections.sort(intervals);
        System.out.println("Armed windows=" + windows + " DSC frames=" + raw +
                " GT6 above 3=" + moving + " usable at DSC arrival=" + usable +
                " median interval ms=" + (intervals.isEmpty() ? "n/a" : intervals.get(intervals.size()/2)));
    }
}
