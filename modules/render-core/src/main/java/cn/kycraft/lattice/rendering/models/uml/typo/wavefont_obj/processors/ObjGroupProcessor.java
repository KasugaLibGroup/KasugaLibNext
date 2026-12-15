package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.processors;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjContextData;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjModelLoader;

public class ObjGroupProcessor extends ObjKeyProcessor {

    public ObjGroupProcessor() {
        super("g");
    }

    @Override
    public void process(String[] data, SerialContext<ObjContextData> context) {
        String material = context.isEmpty() ? null : context.peek().getMtlName();
        ((ObjModelLoader) context.getLoader()).endHighestGroup(context);
        ObjContextData contextData = new ObjContextData(data[1], true);
        contextData.useMtl(material);
        context.push(contextData);
    }
}
