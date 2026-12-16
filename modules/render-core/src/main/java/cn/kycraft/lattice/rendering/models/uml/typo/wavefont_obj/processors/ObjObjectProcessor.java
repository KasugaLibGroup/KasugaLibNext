package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.processors;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjContextData;

public class ObjObjectProcessor extends ObjKeyProcessor {


    public ObjObjectProcessor() {
        super("o");
    }

    @Override
    public void process(String[] data, SerialContext<ObjContextData> context) {
        ObjContextData contextData = new ObjContextData(data[1], false);
        if (!context.isEmpty()) contextData.useMtl(context.peek().getMtlName());
        context.push(contextData);
    }
}
