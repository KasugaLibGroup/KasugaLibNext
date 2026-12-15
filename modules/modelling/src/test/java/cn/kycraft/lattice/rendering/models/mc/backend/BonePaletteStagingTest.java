package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstanceFixture;
import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ReadOnlyBufferException;

import static org.junit.jupiter.api.Assertions.*;

class BonePaletteStagingTest {
    @Test void packsExactlyNineTexelsAtTheCurrentPositionOfSlicedBuffers() {
        Matrix4f absolute = new Matrix4f(1, 2, 3, 0, 4, 5, 6, 0, 7, 8, 9, 0, 10, 11, 12, 1);
        Matrix4f inverse = new Matrix4f().translation(-1, -2, -3);
        Matrix3f normal = new Matrix3f(13, 14, 15, 16, 17, 18, 19, 20, 21);
        float[] expected = {
                1, 2, 3, 10, 4, 5, 6, 11, 7, 8, 9, 12,
                1, 0, 0, -1, 0, 1, 0, -2, 0, 0, 1, -3,
                13, 14, 15, 0, 16, 17, 18, 0, 19, 20, 21, 0
        };
        FloatBuffer direct = ByteBuffer.allocateDirect(48 * Float.BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (FloatBuffer storage : new FloatBuffer[]{FloatBuffer.allocate(48), direct}) {
            FloatBuffer target = storage.position(5).slice().position(2).limit(38);
            BonePalettePacker.put(target, absolute, inverse, normal);
            assertEquals(38, target.position());
            assertEquals(38, target.limit());
            float[] actual = new float[expected.length];
            storage.get(7, actual);
            assertArrayEquals(expected, actual);
            assertEquals(0f, storage.get(6));
            assertEquals(0f, storage.get(43));
            target.position(3);
            assertThrows(BufferOverflowException.class, () -> BonePalettePacker.put(target, absolute, inverse, normal));
            assertEquals(0f, storage.get(43));
            assertEquals(38, target.limit());
            if (target.isDirect()) assertEquals(3, target.position());
            FloatBuffer readOnly = target.position(2).asReadOnlyBuffer();
            assertThrows(ReadOnlyBufferException.class, () -> BonePalettePacker.put(readOnly, absolute, inverse, normal));
        }
    }


    @Test void batchPaletteCanBeStagedAndUpdatedWithoutAnyOpenGlContext() throws Exception {
        var instance=ModelInstanceFixture.minimal();instance.update();
        try(var tbo=new BoneTransformTBO(instance.getSkeletonInstance())) {
            assertEquals(0,tbo.getBufferId());assertTrue(tbo.isValid());
            assertEquals(36,tbo.getUploadCache().remaining());
            long before=tbo.getSkeletonVersion();instance.forceUpdate();instance.update();tbo.updateForVersion();
            assertTrue(tbo.getSkeletonVersion()>before);assertEquals(0,tbo.getBufferId());
        }
    }
}
