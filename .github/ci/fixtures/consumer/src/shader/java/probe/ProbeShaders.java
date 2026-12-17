package probe;
import java.util.List;
import cn.kycraft.lattice.shader.ShaderProgram;
import cn.kycraft.lattice.shader.ShaderProgramProvider;
public class ProbeShaders implements ShaderProgramProvider {
    public List<ShaderProgram> shaderPrograms() {
        return List.of(ShaderProgram.fullscreen("probe:solid", shader -> shader.fragmentColor(shader.vec4(1, 0, 0, 1))));
    }
}
