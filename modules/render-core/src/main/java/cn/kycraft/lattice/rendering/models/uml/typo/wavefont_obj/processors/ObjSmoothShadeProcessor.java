package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.processors;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjContextData;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjModelLoader;

public class ObjSmoothShadeProcessor extends ObjKeyProcessor {

    public ObjSmoothShadeProcessor() {
        super("s");
    }

    @Override
    public void process(String[] data, SerialContext<ObjContextData> context) {
        ObjModelLoader loader = (ObjModelLoader) context.getLoader();
        ObjContextData contextData = loader.ensureContext(context);
        String dataStr = data[1];
        contextData.s(
                dataStr.equals("on") || dataStr.equals("1") ||
                dataStr.compareToIgnoreCase("true") == 0
        );
    }
}
