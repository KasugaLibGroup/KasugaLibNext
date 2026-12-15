package cn.kycraft.lattice.rendering.lighting;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

class LightTilesTest {
    private static final int LIGHTS = 8;
    private static final int WIDTH = 257, HEIGHT = 129;
    private static final int COLUMNS = 5, ROWS = 3;
    private static final int HEADERS = LIGHTS * LightBuffer.BYTES_PER_LIGHT;
    private static final int INDICES = HEADERS + COLUMNS * ROWS * 16;
    private final ByteBuffer data = ByteBuffer.allocate(4096).order(ByteOrder.nativeOrder());
    private final LightTiles tiles = new LightTiles();

    @Test void reflectedAndShearedPanelReachesTilesBeyondItsCenterRange() {
        LightSource panel = LightSource.area(0, 0, 0, .48f, .16f).range(.01f).build();
        LightBuffer.write(data, new LightFrame(panel, new Matrix4d().scaling(-3, 1, 1).m10(.5)), 0, 0, 0);
        fill(LightSource.point(0, 0, 0).range(.01f).build());
        append(new Matrix4f());
        assertTrue(contains(0, 1, 0));
        assertTrue(contains(3, 1, 0));
        assertFalse(contains(0, 1, 1));
        assertTrue(contains(2, 1, 7));
    }

    @Test void sphereCrossingEyePlaneCoversEvenPartialEdgeTiles() {
        LightBuffer.write(data, LightSource.volumetric(0, 0, -.1).range(.5f).build(), 0, 0, 0);
        fill(LightSource.point(0, 0, -6).range(.01f).build());
        append(new Matrix4f().perspective(1, (float) WIDTH / HEIGHT, .05f, 100));
        for (int y = 0; y < ROWS; y++) {
            for (int x = 0; x < COLUMNS; x++) assertTrue(contains(x, y, 0));
        }
        assertFalse(contains(4, 2, 1));
    }

    @Test void smallListsUseTilesForLocalVolumesRegardlessOfInsertionOrder() {
        Matrix4f clip = new Matrix4f();
        LightSource point = LightSource.point(0, 0, 0).range(.01f).build();
        LightSource volume = LightSource.volumetric(0, 0, 0).range(.01f).medium(.5f, .2f).build();
        LightBuffer.write(data, point, 0, 0, 0);
        LightBuffer.write(data, volume, 0, 0, 0);
        assertTrue(tiles.prepare(data, 2, clip, WIDTH, HEIGHT, 4096) > 0);
        data.clear();
        LightBuffer.write(data, volume, 0, 0, 0);
        assertTrue(tiles.prepare(data, 1, clip, WIDTH, HEIGHT, 4096) > 0);
        data.clear();
        LightBuffer.write(data, volume.toBuilder().range(3).build(), 0, 0, 0);
        assertEquals(0, tiles.prepare(data, 1, clip, WIDTH, HEIGHT, 4096));
        data.clear();
        LightBuffer.write(data, volume.toBuilder().medium(0, .2f).build(), 0, 0, 0);
        assertEquals(0, tiles.prepare(data, 1, clip, WIDTH, HEIGHT, 4096));
    }

    @Test void smallDenseOrOversizedListsFallBackWithoutTouchingLightRecords() {
        fill(LightSource.point(0, 0, 0).range(2).build());
        Matrix4f clip = new Matrix4f();
        assertEquals(0, tiles.prepare(data, LIGHTS, clip, WIDTH, HEIGHT, 4096));
        data.clear();
        fill(LightSource.point(.25, .25, 0).range(.01f).build());
        assertEquals(0, tiles.prepare(data, 7, clip, WIDTH, HEIGHT, 4096));
        assertEquals(0, tiles.prepare(data, LIGHTS, clip, WIDTH, HEIGHT, INDICES / 16 + 1));
        assertEquals(HEADERS, data.position());
        assertEquals(.25f, data.getFloat(0));
        append(clip);
        assertFalse(contains(0, 0, 0));
        assertTrue(contains(2, 1, 7));
    }

    private void fill(LightSource light) {
        while (data.position() < HEADERS) LightBuffer.write(data, light, 0, 0, 0);
    }

    private void append(Matrix4f clip) {
        int bytes = tiles.prepare(data, LIGHTS, clip, WIDTH, HEIGHT, data.capacity() / 16);
        assertTrue(bytes > 0);
        tiles.append(data, LIGHTS);
        assertEquals(HEADERS + bytes, data.position());
        assertEquals(0, data.position() % 16);
    }

    private boolean contains(int x, int y, int light) {
        int header = HEADERS + (y * COLUMNS + x) * 16;
        int start = (int) data.getFloat(header);
        int count = (int) data.getFloat(header + 4);
        for (int i = 0; i < count; i++) {
            if (data.getFloat(INDICES + (start + i) * 4) == light) return true;
        }
        return false;
    }
}
