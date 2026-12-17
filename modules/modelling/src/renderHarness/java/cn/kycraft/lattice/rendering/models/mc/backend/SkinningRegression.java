package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.backend.context.IrisSkinningAttributes;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.TransformFeedbackProgram;
import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.GlslProgram;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.GpuUploadRing;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.SkinningAttributes;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.TextureUploadRing;
import cn.kycraft.lattice.rendering.models.uml.math.DualQuaternion;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.structure.Pair;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryUtil;

import java.nio.*;
import java.util.List;
import java.util.Map;

import static cn.kycraft.lattice.rendering.models.mc.backend.GlFixture.*;

/** Exercises the production samplerBuffer ABI, integer/float attributes and TF shader. */
final class SkinningRegression {
    private static final int FLOATS_PER_VERTEX = TransformFeedbackProgram.STRIDE / Float.BYTES;
    private static final int VERTICES = 5;

    static void run() throws Exception {
        try (GlFixture fixture = new GlFixture();
             GpuUploadRing sourceRing = new GpuUploadRing();
             TextureUploadRing boneRing = new TextureUploadRing()) {
            int program = TransformFeedbackProgram.linkSkinning(resource("/assets/lattice/shaders/ksg_skinning.transform.glsl"));
            int output=GL15.glGenBuffers();
            ByteBuffer vertices=MemoryUtil.memCalloc(VERTICES * 104).order(ByteOrder.nativeOrder());
            FloatBuffer bones=MemoryUtil.memAllocFloat(72), result=MemoryUtil.memAllocFloat(VERTICES * FLOATS_PER_VERTEX);
            try {
                for (int i = 0; i < VERTICES; i++) {
                    int offset=i*104;
                    vertices.putFloat(offset,1).putFloat(offset+4,2).putFloat(offset+8,3);
                    vertices.put(offset+14,(byte)127);
                    vertices.putFloat(offset + 16, 1).putFloat(offset + 28, i == 4 ? -1 : 1);
                    vertices.putInt(offset+32,i==3?1:i==4?2:0);
                    vertices.putFloat(offset+36,0).putFloat(offset+40,1);
                    vertices.putFloat(offset+52,i==0?1:i==1?0:.25f);
                    vertices.putFloat(offset+56,i==0?0:i==1?1:.75f);
                }
                BonePalettePacker.put(bones,new Matrix4f().translation(2,0,0),new Matrix4f().translation(-1,0,0),new Matrix3f());
                BonePalettePacker.put(bones,new Matrix4f().translation(0,4,0),new Matrix4f().translation(0,-2,0),new Matrix3f());
                bones.flip();
                bindBones(boneRing, bones);
                bindVertices(sourceRing, vertices);
                int vanillaLocation = RenderState.UML_VERTEX_FORMAT.getElements().indexOf(RenderState.BONE_BINDING_TYPE);
                if (vanillaLocation == 8) throw new AssertionError("Fixture must distinguish vanilla and TF attribute locations");
                // Vanilla ShaderInstance binds names in vertex-format order; TF uses its own fixed map.
                GL20.glVertexAttribPointer(vanillaLocation,1,GL11.GL_INT,false,104,32L);
                SkinningAttributes.bindingType(vanillaLocation,104,32);
                if (GL20.glGetVertexAttribi(vanillaLocation,GL30.GL_VERTEX_ATTRIB_ARRAY_INTEGER) != 1)
                    throw new AssertionError("Vanilla binding type must be an integer attribute");
                GL15.glBindBuffer(GL30.GL_TRANSFORM_FEEDBACK_BUFFER,output);
                GL15.glBufferData(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, VERTICES * TransformFeedbackProgram.STRIDE, GL15.GL_DYNAMIC_READ);
                GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER,0,output);
                GL20.glUseProgram(program); integer(program,"ksg_BoneTransforms",0);
                GL11.glEnable(GL30.GL_RASTERIZER_DISCARD);
                dispatch(result, sourceRing, boneRing);
                float[] expected={2,2,3, 1,4,3, 1.25f,3.5f,3, 1.25f,3.5f,3, 1.25f,3.5f,3};
                verifyPositions(result, expected, "BDEF/SDEF/QDEF translations and nonzero indices");
                // Upload the same source allocation after a morph, then animate bone 1.
                vertices.putFloat(104,5);
                bindVertices(sourceRing, vertices);
                expected[3]=5;
                dispatch(result, sourceRing, boneRing); verifyPositions(result, expected, "morphed source reupload");
                bones.clear();
                BonePalettePacker.put(bones,new Matrix4f().translation(2,0,0),new Matrix4f().translation(-1,0,0),new Matrix3f());
                BonePalettePacker.put(bones,new Matrix4f().translation(0,6,0),new Matrix4f().translation(0,-2,0),new Matrix3f());
                bones.flip(); bindBones(boneRing, bones);
                expected[4]=6; expected[7]=5; expected[10]=5; expected[13]=5;
                dispatch(result, sourceRing, boneRing); verifyPositions(result, expected, "bone palette update");
                // A rotating bone makes the blended real quaternion non-unit before
                // normalization. Compare the production GPU path to the production CPU DQ.
                Matrix4f absolute0 = new Matrix4f().translation(2,0,0);
                Matrix4f absolute1 = new Matrix4f().translation(0,6,0).rotateZ((float)Math.PI/2);
                Matrix4f inverse0 = new Matrix4f().translation(-1,0,0), inverse1 = new Matrix4f().translation(0,-2,0);
                bones.clear();
                BonePalettePacker.put(bones,absolute0,inverse0,new Matrix3f());
                BonePalettePacker.put(bones,absolute1,inverse1,new Matrix3f(absolute1));
                bones.flip(); bindBones(boneRing, bones);
                dispatch(result, sourceRing, boneRing);
                Matrix4f skin0 = new Matrix4f(absolute0).mul(inverse0), skin1 = new Matrix4f(absolute1).mul(inverse1);
                DualQuaternion blend = DualQuaternion.blend(List.of(
                        Pair.of(new Transform(skin0,new Matrix3f(skin0)).toDualQuaternion(),.25f),
                        Pair.of(new Transform(skin1,new Matrix3f(skin1)).toDualQuaternion(),.75f)));
                Vector3f cpu = blend.transformPoint(new Vector3f(1,2,3));
                expect(result.get(4 * FLOATS_PER_VERTEX), cpu.x, 1e-5, "rotating QDEF CPU/GPU x");
                expect(result.get(4 * FLOATS_PER_VERTEX + 1), cpu.y, 1e-5, "rotating QDEF CPU/GPU y");
                expect(result.get(4 * FLOATS_PER_VERTEX + 2), cpu.z, 1e-5, "rotating QDEF CPU/GPU z");
                // Opposing rotations require quaternion hemisphere correction without
                // turning the original positive skin weights into a negative sum.
                absolute0.identity().translation(2,0,0).rotateX((float)Math.toRadians(100));
                absolute1.identity().translation(0,6,0).rotateX((float)Math.toRadians(-100));
                bones.clear();
                BonePalettePacker.put(bones,absolute0,inverse0,new Matrix3f(absolute0));
                BonePalettePacker.put(bones,absolute1,inverse1,new Matrix3f(absolute1));
                bones.flip(); bindBones(boneRing, bones); dispatch(result, sourceRing, boneRing);
                skin0.set(absolute0).mul(inverse0); skin1.set(absolute1).mul(inverse1);
                blend = DualQuaternion.blend(List.of(
                        Pair.of(new Transform(skin0,new Matrix3f(skin0)).toDualQuaternion(),.25f),
                        Pair.of(new Transform(skin1,new Matrix3f(skin1)).toDualQuaternion(),.75f)));
                cpu = blend.transformPoint(new Vector3f(1,2,3));
                expect(result.get(4 * FLOATS_PER_VERTEX), cpu.x, 1e-5, "opposing QDEF CPU/GPU x");
                expect(result.get(4 * FLOATS_PER_VERTEX + 1), cpu.y, 1e-5, "opposing QDEF CPU/GPU y");
                expect(result.get(4 * FLOATS_PER_VERTEX + 2), cpu.z, 1e-5, "opposing QDEF CPU/GPU z");
                // Both bones share the root yaw. All three skinning modes should carry
                // the same rotated tangent frame through to the Iris draw.
                for (int degrees = 0; degrees < 360; degrees += 90) {
                    Matrix4f yaw = new Matrix4f().rotationY((float) Math.toRadians(degrees));
                    bones.clear();
                    for (int bone = 0; bone < 2; bone++) {
                        BonePalettePacker.put(bones, yaw, new Matrix4f(), new Matrix3f(yaw));
                    }
                    bones.flip();
                    bindBones(boneRing, bones);
                    dispatch(result, sourceRing, boneRing);
                    verifyFacing(result, yaw, degrees);
                }
                verifyScaledBdef(vertices, bones, result, sourceRing, boneRing);
                verifyIrisDraw(output, result);
                noError("production transform feedback");
            } finally {
                GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
                GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER,0,0);
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0); GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER,0);
                GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER,0);
                GL20.glDeleteProgram(program);
                GL15.glDeleteBuffers(output);
                MemoryUtil.memFree(vertices);MemoryUtil.memFree(bones);MemoryUtil.memFree(result);
            }
        }
    }

    private static void verifyScaledBdef(ByteBuffer vertices, FloatBuffer bones, FloatBuffer result,
                                         GpuUploadRing source, TextureUploadRing palette) {
        // A diagonal normal and a tangent with a third component distinguish a forward
        // transform from merely projecting an inverse-transposed tangent onto the plane.
        for (int vertex : new int[]{0, 2}) {
            int offset = vertex * 104;
            vertices.put(offset + 12, (byte) 127).put(offset + 13, (byte) 127).put(offset + 14, (byte) 0);
            vertices.putFloat(offset + 16, 1).putFloat(offset + 20, -1).putFloat(offset + 24, 1);
            vertices.putFloat(offset + 28, -1);
        }
        // Vertex 1 has a missing tangent. Its +Z normal should yield a finite +X fallback.
        vertices.putFloat(104 + 16, 0).putFloat(104 + 28, -1);
        bindVertices(source, vertices);
        bones.clear();
        BonePalettePacker.put(bones, new Matrix4f().translation(7, 8, 9).scale(2, 1, 2),
                new Matrix4f().scaling(2, 1, 1), new Matrix3f());
        BonePalettePacker.put(bones, new Matrix4f().scaling(1, 2, 1), new Matrix4f(), new Matrix3f());
        bones.flip();
        bindBones(palette, bones);
        dispatch(result, source, palette);
        verifyBasis(result, 0, new Vector3f(1, 4, 0), new Vector3f(4, -1, 2));
        verifyBasis(result, 1, new Vector3f(0, 0, 1), new Vector3f(1, 0, 0));
        // 1:3 blend gives N=(13,10,0)/16 and T=(7,-7,5)/4 before projection.
        verifyBasis(result, 2, new Vector3f(13, 10, 0), new Vector3f(1610, -2093, 1345));
    }

    private static void verifyBasis(FloatBuffer result, int vertex, Vector3f normal, Vector3f tangent) {
        int offset = vertex * FLOATS_PER_VERTEX;
        Vector3f actualNormal = new Vector3f(offset + 3, result);
        Vector3f actualTangent = new Vector3f(offset + 6, result);
        String label = "scaled BDEF vertex=" + vertex;
        expect(actualNormal.distance(normal.normalize()), 0, 1e-5, label + " normal");
        expect(actualTangent.distance(tangent.normalize()), 0, 1e-5, label + " tangent");
        expect(actualNormal.dot(actualTangent), 0, 1e-5, label + " N dot T");
        expect(result.get(offset + 9), -1, 0, label + " handedness");
    }

    private static void bindVertices(GpuUploadRing ring, ByteBuffer data) {
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, ring.upload(data));
        SkinningAttributes.configure(104,0,12,16,32,36,52,68,80,92);
    }
    private static void bindBones(TextureUploadRing ring, FloatBuffer data) {
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, ring.upload(data));
    }
    private static void dispatch(FloatBuffer result, GpuUploadRing source, TextureUploadRing bones) {
        source.markSubmitted(); bones.markSubmitted();
        GL30.glBeginTransformFeedback(GL11.GL_POINTS);
        GL11.glDrawArrays(GL11.GL_POINTS, 0, VERTICES);
        GL30.glEndTransformFeedback();
        result.clear(); GL15.glGetBufferSubData(GL30.GL_TRANSFORM_FEEDBACK_BUFFER,0,result);
    }
    private static void verifyPositions(FloatBuffer actual, float[] expected, String message) {
        for (int i = 0; i < expected.length; i++) {
            int index = (i / 3) * FLOATS_PER_VERTEX + i % 3;
            expect(actual.get(index), expected[i], 1e-5, message + " component=" + i);
        }
    }

    private static void verifyFacing(FloatBuffer result, Matrix4f yaw, int degrees) {
        Vector3f normal = yaw.transformDirection(new Vector3f(0, 0, 1));
        Vector3f tangent = yaw.transformDirection(new Vector3f(1, 0, 0));
        for (int i = 0; i < VERTICES; i++) {
            Vector3f position = yaw.transformPosition(new Vector3f(i == 1 ? 5 : 1, 2, 3));
            int offset = i * FLOATS_PER_VERTEX;
            String label = "yaw=" + degrees + " vertex=" + i;
            for (int axis = 0; axis < 3; axis++) {
                expect(result.get(offset + axis), position.get(axis), 1e-5, label + " position");
                expect(result.get(offset + 3 + axis), normal.get(axis), 1e-5, label + " normal");
                expect(result.get(offset + 6 + axis), tangent.get(axis), 1e-5, label + " tangent");
            }
            expect(result.get(offset + 9), i == 4 ? -1 : 1, 0, label + " handedness");
        }
    }

    private static void verifyIrisDraw(int output, FloatBuffer expected) throws Exception {
        if (!RenderSystem.isOnRenderThread()) RenderSystem.initRenderThread();
        VertexFormat format = DefaultVertexFormat.NEW_ENTITY;
        IrisSkinningAttributes attributes = new IrisSkinningAttributes();
        int shader = GlslProgram.link(resource("/shaders/iris_skinning.vert.glsl"), null,
                Map.of("iris_Position", 0, "iris_Normal", 5, "at_tangent", 8),
                new String[]{"seenPosition", "seenNormal", "seenTangent"});
        int staticBuffer = GL15.glGenBuffers();
        int readback = GL15.glGenBuffers();
        try (GlFixture draw = new GlFixture()) {
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, staticBuffer);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, VERTICES * format.getVertexSize(), GL15.GL_STATIC_DRAW);
            format.setupBufferState();
            GL15.glBindBuffer(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, readback);
            GL15.glBufferData(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, expected.capacity() * Float.BYTES, GL15.GL_DYNAMIC_READ);
            GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, readback);
            GL20.glUseProgram(shader);
            attributes.bind(shader, output);
            GL30.glBeginTransformFeedback(GL11.GL_POINTS);
            GL11.glDrawArrays(GL11.GL_POINTS, 0, VERTICES);
            GL30.glEndTransformFeedback();
            attributes.restore(staticBuffer, format);
            float[] actual = new float[expected.capacity()];
            GL15.glGetBufferSubData(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, actual);
            for (int i = 0; i < actual.length; i++) {
                expect(actual[i], expected.get(i), 1e-5, "Iris draw component=" + i);
            }
            for (int i = 0; i < format.getElements().size(); i++) {
                expect(GL20.glGetVertexAttribi(i, GL20.GL_VERTEX_ATTRIB_ARRAY_ENABLED), 1, 0, "static slot " + i);
                expect(GL20.glGetVertexAttribi(i, GL15.GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING), staticBuffer, 0, "static VBO " + i);
            }
            expect(GL20.glGetVertexAttribi(8, GL20.GL_VERTEX_ATTRIB_ARRAY_ENABLED), 0, 0, "extra tangent slot");
            int positionOnly = draw.program(resource("/assets/lattice/shaders/core/lattice_oit_composite.vsh"), null);
            attributes.bind(positionOnly, output);
            expect(GL20.glGetVertexAttribi(5, GL15.GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING), staticBuffer, 0, "inactive normal");
            expect(GL20.glGetVertexAttribi(8, GL20.GL_VERTEX_ATTRIB_ARRAY_ENABLED), 0, 0, "inactive tangent");
            attributes.restore(staticBuffer, format);
        } finally {
            GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, 0);
            GL15.glDeleteBuffers(readback);
            GL15.glDeleteBuffers(staticBuffer);
            GL20.glDeleteProgram(shader);
        }
    }
}
