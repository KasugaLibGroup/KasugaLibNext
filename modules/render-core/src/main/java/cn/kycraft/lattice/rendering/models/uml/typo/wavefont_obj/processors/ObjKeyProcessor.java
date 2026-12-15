package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.processors;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.text_stream.LineSepProcessor;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.ObjContextData;
import lombok.Getter;

public abstract class ObjKeyProcessor extends LineSepProcessor<ObjContextData> {

    @Getter
    private final String key;

    public ObjKeyProcessor(String key) {
        super(" ", true);
        this.key = key;
    }

    @Override
    public abstract void process(String[] data, SerialContext<ObjContextData> context);

    @Override
    public boolean isValidInput(String[] data) {
        return data.length > 0 && data[0].equals(key);
    }
}
