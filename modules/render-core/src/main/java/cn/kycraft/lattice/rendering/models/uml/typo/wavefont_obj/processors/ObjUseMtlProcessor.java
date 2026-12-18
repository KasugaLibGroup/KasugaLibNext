package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.processors;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjContextData;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjModelLoader;

public class ObjUseMtlProcessor extends ObjKeyProcessor {

        public ObjUseMtlProcessor() {
            super("usemtl");
        }

    @Override
    public void process(String[] data, SerialContext<ObjContextData> context) {
        ObjModelLoader loader = (ObjModelLoader) context.getLoader();
        ObjContextData contextData = loader.ensureContext(context);
        contextData.useMtl(data[1]);
    }
}
