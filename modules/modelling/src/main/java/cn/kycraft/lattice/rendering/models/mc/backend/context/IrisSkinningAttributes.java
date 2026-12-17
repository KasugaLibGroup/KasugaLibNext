package cn.kycraft.lattice.rendering.models.mc.backend.context;

import cn.kycraft.lattice.rendering.models.mc.backend.transform.TransformFeedbackProgram;
import cn.kycraft.lattice.rendering.models.uml.util.ModelProfiler;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;

/** Overrides only the skinned attributes of the currently bound Iris VAO for one draw. */
public final class IrisSkinningAttributes {
    private static final String[] POSITIONS = {"iris_Position", "Position", "vaPosition", "a_Position"};
    private static final String[] NORMALS = {"iris_Normal", "Normal", "vaNormal", "a_Normal"};
    private static final String[] TANGENTS = {"at_tangent", "iris_Tangent", "Tangent", "vaTangent", "a_Tangent"};

    private boolean loggedMissingPosition;
    private int position = -1;
    private int normal = -1;
    private int tangent = -1;

    public int position() {
        return position;
    }

    public void bind(int shaderId, int outputBufferId) {
        position = location(shaderId, POSITIONS);
        if (position < 0) {
            position = 0;
            if (!loggedMissingPosition) {
                loggedMissingPosition = true;
                ModelProfiler.record("skinning.gpu.iris.positionAttribute", ModelProfiler.start(),
                        "missing=true, fallback=0");
            }
        }
        normal = location(shaderId, NORMALS);
        tangent = location(shaderId, TANGENTS);

        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, outputBufferId);
        bindAttribute(position, 3, TransformFeedbackProgram.POSITION_OFFSET);
        bindAttribute(normal, 3, TransformFeedbackProgram.NORMAL_OFFSET);
        bindAttribute(tangent, 4, TransformFeedbackProgram.TANGENT_OFFSET);
    }

    public void restore(int staticBufferId, VertexFormat format) {
        if (position < 0) return;
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, staticBufferId);
        format.setupBufferState();
        // The format re-enables its own slots. Only extra shader locations need disabling.
        int count = format.getElements().size();
        if (position >= count) GL20.glDisableVertexAttribArray(position);
        if (normal >= count) GL20.glDisableVertexAttribArray(normal);
        if (tangent >= count) GL20.glDisableVertexAttribArray(tangent);
        position = -1;
    }

    private static int location(int shaderId, String[] names) {
        for (String name : names) {
            int location = GL20.glGetAttribLocation(shaderId, name);
            if (location >= 0) return location;
        }
        return -1;
    }

    private static void bindAttribute(int location, int size, int offset) {
        if (location < 0) return;
        GL20.glEnableVertexAttribArray(location);
        GL20.glVertexAttribPointer(location, size, GL11.GL_FLOAT, false, TransformFeedbackProgram.STRIDE, offset);
    }
}
