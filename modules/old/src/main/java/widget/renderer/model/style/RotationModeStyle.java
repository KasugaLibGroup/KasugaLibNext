package cn.kycraft.lattice.widget.renderer.model.style;

import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.style.StyleMap;
import cn.kycraft.lattice.widget.renderer.model.ModelElementRenderer;
import cn.kycraft.lattice.widget.renderer.model.RotationMode;
import net.minecraft.world.phys.Vec3;

public class RotationModeStyle extends Style3D<RotationMode> {
    @Override
    protected void applyStyle(StyleMap<DomElement> styleTypes, DomElement instance, RotationMode element, ModelElementRenderer renderer) {
        if(element == null){
            renderer.setRotationMode(RotationMode.XYZ);
            return;
        }
        renderer.setRotationMode(element);
    }
}
