package io.github.lif0.ambientdash;

import java.util.Arrays;

public final class TestGt6CanProbe {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    static void checksum(byte[] b) {
        int sum = 0;
        for (int i = 1; i < b.length - 1; i++) sum += b[i] & 255;
        b[b.length - 1] = (byte)(255 - sum);
    }

    static void log(Gt6Sample sample, long ms, String direction, byte[] b) {
        StringBuilder line = new StringBuilder((1000000 + ms) / 1000.0 + " 2418 2418 D SerialPortData: " + direction + "Data:");
        for (byte value : b) line.append(String.format(" 0x%02x", value & 255));
        sample.line(line.toString(), 1000000 + ms, ms);
    }

    static byte[] frame(byte[] template, int id, int... data) {
        byte[] b = template.clone();
        b[7] = (byte)(id >> 8);
        b[8] = (byte)id;
        for (int i = 0; i < data.length; i++) b[12+i] = (byte)data[i];
        checksum(b);
        return b;
    }

    static void testFastSpeed(byte[] raw) {
        Gt6Speed speed = new Gt6Speed();
        int[] ticks = {724,725,726,729};
        for (long now = 0; now < Gt6Speed.LIMIT_MS; now += 100) {
            speed.wheels(ticks, now);
            speed.vehicle(0x1000 | 455, now+5);
            check(Math.abs(speed.value(now+35,48,100) - 46.865) < .001);
            check(speed.receiving(now+35));
            check(Gt6Speed.leased(0,now,now+35));
        }
        check(!Gt6Speed.leased(0,45000,46600));
        check(!Gt6Speed.leased(0,1200,2800));
        check(!Gt6Speed.leased(0,47000,47000));
        check(speed.value(45151,48,100) == null);
        check(!speed.receiving(45700));
        check(speed.value(44950,48,1201) == null);
        check(speed.value(44950,0,10) == null);
        check(speed.value(44950,80,10) == null);
        speed.vehicle(0x1fff,44960);
        check(speed.value(44961,48,0) == null);
        speed.vehicle(455,44990);
        check(speed.value(44991,48,0) == null);
        speed.wheels(new int[]{0,725,726,729},45000);
        check(speed.value(45001,48,10) == null);

        Gt6Sample sample = new Gt6Sample();
        byte[] dash = new byte[24];
        dash[0]=(byte)0xf2;
        dash[2]=(byte)0xa1;
        dash[3]=19;
        dash[4]=0x19;
        dash[12]=48;
        checksum(dash);
        log(sample,1,"receive",dash);
        check(sample.armTrial(2));
        log(sample,3,"send",Gt6CanStream.parse("0xf2 0x00 0x70 0x03 0x0f 0x01 0x01 0x7b"));
        log(sample,5,"receive",raw);
        log(sample,6,"receive",frame(raw,0xce,212,2,213,2,214,2,217,2));
        check(sample.read(7).liveSpeed == null);
        log(sample,10,"receive",frame(raw,0x1a0,199,17));
        check(sample.trialHealthy(11) && Math.abs(sample.read(11).liveSpeed - 46.865) < .001);
        log(sample,20,"send",Gt6CanStream.parse("0xf2 0x00 0x70 0x03 0x0f 0x00 0x00 0x7d"));
        check(!sample.trialHealthy(21) && sample.read(21).liveSpeed == null);
        System.out.println("PASS: 450 paired samples, stale/disagreeing signals, stop, guard timeout");
    }

    static void testWindow(byte[] raw) {
        Gt6Sample sample = new Gt6Sample();
        byte[] dash = new byte[24];
        dash[0] = (byte)0xf2;
        dash[2] = (byte)0xa1;
        dash[3] = 19;
        dash[4] = 0x19;
        checksum(dash);
        byte[] start = Gt6CanStream.parse("0xf2 0x00 0x70 0x03 0x0f 0x01 0x01 0x7b");
        byte[] stop = Gt6CanStream.parse("0xf2 0x00 0x70 0x03 0x0f 0x00 0x00 0x7d");
        check(!sample.arm(0));
        log(sample, 1, "receive", dash);
        check(sample.ready(1) && !sample.ready(2501));
        log(sample, 2600, "receive", raw);
        check(!sample.arm(2601) && sample.snapshot(2601) == null);
        log(sample, 6000, "receive", dash);
        check(sample.arm(6001));
        log(sample, 6010, "send", start);
        log(sample, 6100, "receive", raw);
        log(sample, 6200, "receive", frame(raw, 0x330, 7, 0xa5, 2));
        log(sample, 6300, "receive", frame(raw, 0x3b4, 0xc4, 0xf3));
        log(sample, 6400, "receive", frame(raw, 0xce, 15,0,15,0,16,0,14,0));
        log(sample, 6500, "receive", Gt6CanStream.parse("0xf2 0x00 0xa1 0x02 0x12 0x14 0x36"));
        Gt6Sample.Reading state = sample.read(6501);
        check(state.doorMask == 20 && state.batteryMv == 14460 && state.distanceKm == 173319);
        check(state.liveSpeed == null);
        check(sample.snapshot(6101).oilC == 115);
        check(!sample.completed(6101));
        log(sample, 7600, "send", stop);
        log(sample, 7650, "receive", frame(raw, 0x330, 0, 0, 0));
        check(sample.read(7651).distanceKm == 173319);
        byte[] late = raw.clone();
        late[13] = 50;
        checksum(late);
        log(sample, 7700, "receive", late);
        log(sample, 9000, "receive", dash);
        log(sample, 9200, "send", stop);
        check(sample.completed(9300) && sample.snapshot(9300).oilC == 115);
        check(sample.snapshot(41100) == null);
        check(sample.read(41400).batteryMv == null);
        check(sample.read(66500).doorMask == null && sample.read(1806200).distanceKm == null);
        log(sample, 41110, "send", start);
        check(sample.failed() && !sample.arm(41110) && sample.read(41110) == null);
        sample = new Gt6Sample();
        log(sample, 1, "receive", dash);
        check(sample.arm(1));
        log(sample, 2, "send", start);
        log(sample, 3, "receive", raw);
        log(sample, 4, "receive", Gt6CanStream.parse("0xf2 0x00 0x11 0x02 0x05 0x00 0xe7"));
        check(sample.failed() && sample.snapshot(4) == null);
    }

    public static void main(String[] args) {
        byte[] raw = Gt6CanStream.parse("0xf2 0x00 0xa1 0x10 0x1d 0x00 0x00 0x01 0xd0 0x00 0x00 0x08 "
                + "0x9e 0xa3 0x6c 0xd5 0xfe 0x23 0x0d 0x84 0x24");
        byte[] level = Gt6CanStream.parse("0xf2 0x00 0xa1 0x0a 0x1d 0x00 0x00 0x03 0x81 0x00 0x00 0x02 "
                + "0x55 0xf0 0x6c");
        testFastSpeed(raw);
        testWindow(raw);
        Gt6CanStream stream = new Gt6CanStream();
        check(stream.accept(raw, 0) == -1);
        stream.start();
        check(stream.accept(raw, 1) == 0x1d0);
        check(stream.accept(level, 2) == 0x381);
        Gt6CanStream.Snapshot first = stream.snapshot(2);
        check(first.coolantC == 110 && first.oilC == 115 && first.levelCode == 0x55f0);
        check(stream.accept(null, 3) == -1);
        for (int i = 0; i < raw.length; i++) {
            check(Gt6CanStream.frameId(Arrays.copyOf(raw, i)) == -1);
            byte[] copy = raw.clone();
            copy[i] ^= 1;
            check(Gt6CanStream.frameId(copy) == -1);
            check(stream.accept(copy, 1000) == -1);
        }
        for (int i = 0; i <= 11; i++) {
            if (i == 7 || i == 8) continue;
            byte[] copy = raw.clone();
            copy[i] ^= 1;
            checksum(copy);
            check(Gt6CanStream.frameId(copy) == -1);
        }
        check(Gt6CanStream.parse("0xg1") == null);
        byte[] wrongLength = level.clone();
        wrongLength[7] = raw[7];
        wrongLength[8] = raw[8];
        checksum(wrongLength);
        check(stream.accept(wrongLength, 1000) == -1);
        byte[] other = raw.clone();
        other[8] = (byte)0xa0;
        checksum(other);
        check(stream.accept(other, 1000) == -1);
        check(stream.snapshot(2000).oilC == 115);
        Gt6CanStream.Snapshot stale = stream.snapshot(2001);
        check(stale.coolantC == null && stale.oilC == null && stale.levelCode == 0x55f0);
        check(stream.snapshot(15002).levelCode == null);
        check(stream.accept(raw, 16000) == 0x1d0);
        raw[12] = (byte)0xff;
        checksum(raw);
        check(stream.accept(raw, 15999) == -1);
        check(stream.snapshot(16000).coolantC == 110);
        check(stream.accept(raw, 16001) == 0x1d0);
        check(stream.snapshot(16001).coolantC == null && stream.snapshot(16001).oilC == 115);
        raw[13] = (byte)0xfe;
        checksum(raw);
        check(stream.accept(raw, 16002) == 0x1d0);
        check(stream.snapshot(16002).oilC == null);
        check(stream.accept(level, 16003) == 0x381);
        stream.stop();
        check(stream.accept(level, 16004) == -1);
        stream.start();
        check(stream.snapshot(16005).levelCode == null);
        byte[] off = Gt6CanStream.parse("0xf2 0x00 0x11 0x02 0x05 0x00 0xe7");
        byte[] on = Gt6CanStream.parse("0xf2 0x00 0x11 0x02 0x05 0x01 0xe6");
        byte[] damaged = off.clone();
        damaged[6] ^= 1;
        raw[12] = (byte)0x9e;
        raw[13] = (byte)0xa3;
        checksum(raw);
        stream.accept(raw, 17000);
        stream.accept(level, 17001);
        stream.accept(damaged, 17002);
        check(stream.snapshot(17002).oilC == 115);
        stream.accept(off, 17003);
        Gt6CanStream.Snapshot stopped = stream.snapshot(17003);
        check(stopped.oilC == null && stopped.coolantC == null && stopped.levelCode == null);
        check(stream.accept(raw, 17004) == -1);
        stream.accept(on, 17005);
        check(stream.accept(level, 17006) == -1);
        stream.start();
        check(stream.accept(raw, 17007) == 0x1d0);
        System.out.println("PASS: A1/1D, checksum, invalid values, timeouts, ordering, stop/restart, ACC off");
    }
}
