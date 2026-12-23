package com.example.caterpillarmod;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** Posicion de cada cubo del modelo, tick por tick, generada desde las animaciones. */
final class HitboxData {
    static final int CUBES = 21;
    static final float[][][][] FRAMES = load(10);

    private static float[][][][] load(int count) {
        try (InputStream raw = HitboxData.class.getResourceAsStream("/caterpillar_hitbox.bin");
             DataInputStream in = new DataInputStream(raw)) {
            float[][][][] all = new float[count][][][];
            for (int a = 0; a < count; a++) {
                all[a] = new float[in.readInt()][CUBES][12];
                for (float[][] frame : all[a])
                    for (float[] box : frame)
                        for (int i = 0; i < 12; i++) box[i] = in.readFloat();
            }
            return all;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
