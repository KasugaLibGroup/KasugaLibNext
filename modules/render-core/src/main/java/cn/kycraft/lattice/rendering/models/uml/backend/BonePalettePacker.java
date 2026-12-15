package cn.kycraft.lattice.rendering.models.uml.backend;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;
import org.joml.Matrix3fc;
import org.joml.Matrix4fc;

/** The production samplerBuffer ABI: 3 absolute, 3 inverse, 3 normal RGBA texels per bone. */
public final class BonePalettePacker {
    public static final int FLOATS_PER_BONE = 36;

    private BonePalettePacker() {}

    public static void put(FloatBuffer target, Matrix4fc absolute, Matrix4fc inverse, Matrix3fc normal) {
        // Keep heap writes sequential. Direct buffers need just one position update per bone.
        if (target.isDirect()) {
            if (target.remaining() < FLOATS_PER_BONE) throw new BufferOverflowException();
            putDirect(target, absolute, inverse, normal);
            return;
        }
        putAffine(target, absolute);
        putAffine(target, inverse);
        target.put(normal.m00()).put(normal.m01()).put(normal.m02()).put(0);
        target.put(normal.m10()).put(normal.m11()).put(normal.m12()).put(0);
        target.put(normal.m20()).put(normal.m21()).put(normal.m22()).put(0);
    }

    private static void putDirect(FloatBuffer target, Matrix4fc absolute, Matrix4fc inverse, Matrix3fc normal) {
        int start = target.position();
        putAffine(target, start, absolute);
        putAffine(target, start + 12, inverse);
        putTexel(target, start + 24, normal.m00(), normal.m01(), normal.m02(), 0);
        putTexel(target, start + 28, normal.m10(), normal.m11(), normal.m12(), 0);
        putTexel(target, start + 32, normal.m20(), normal.m21(), normal.m22(), 0);
        target.position(start + FLOATS_PER_BONE);
    }

    private static void putAffine(FloatBuffer target, Matrix4fc matrix) {
        target.put(matrix.m00()).put(matrix.m01()).put(matrix.m02()).put(matrix.m30());
        target.put(matrix.m10()).put(matrix.m11()).put(matrix.m12()).put(matrix.m31());
        target.put(matrix.m20()).put(matrix.m21()).put(matrix.m22()).put(matrix.m32());
    }

    private static void putAffine(FloatBuffer target, int start, Matrix4fc matrix) {
        putTexel(target, start, matrix.m00(), matrix.m01(), matrix.m02(), matrix.m30());
        putTexel(target, start + 4, matrix.m10(), matrix.m11(), matrix.m12(), matrix.m31());
        putTexel(target, start + 8, matrix.m20(), matrix.m21(), matrix.m22(), matrix.m32());
    }

    private static void putTexel(FloatBuffer target, int start, float x, float y, float z, float w) {
        target.put(start, x);
        target.put(start + 1, y);
        target.put(start + 2, z);
        target.put(start + 3, w);
    }
}
