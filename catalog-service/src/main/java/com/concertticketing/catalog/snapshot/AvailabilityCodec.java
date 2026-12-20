package com.concertticketing.catalog.snapshot;

/** Koltuk başına 2 bit: 0 boş, 1 tutuluyor, 2 satıldı. 50.000 koltuk = 12.500 bayt. İndeks i → bayt i/4, bit (i%4)*2. */
public final class AvailabilityCodec {

    public static final int FREE = 0;
    public static final int HELD = 1;
    public static final int SOLD = 2;

    private AvailabilityCodec() {
    }

    public static byte[] encode(int[] states) {
        byte[] out = new byte[(states.length + 3) / 4];
        for (int i = 0; i < states.length; i++) {
            out[i / 4] |= (byte) ((states[i] & 0b11) << ((i % 4) * 2));
        }
        return out;
    }

    public static int[] decode(byte[] bitmap, int count) {
        int[] states = new int[count];
        for (int i = 0; i < count; i++) {
            states[i] = (bitmap[i / 4] >> ((i % 4) * 2)) & 0b11;
        }
        return states;
    }

    /** Redis değerinden durum: anahtar yok = boş, "SOLD" = satıldı, başka her değer (holdId) = tutuluyor. */
    public static int stateOf(String redisValue) {
        if (redisValue == null) {
            return FREE;
        }
        return "SOLD".equals(redisValue) ? SOLD : HELD;
    }
}
