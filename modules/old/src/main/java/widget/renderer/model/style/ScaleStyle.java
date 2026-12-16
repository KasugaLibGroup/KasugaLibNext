package cn.kycraft.lattice.widget.renderer.model.style;

import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.style.StyleMap;
import cn.kycraft.lattice.widget.renderer.model.ModelElementRenderer;
import net.minecraft.world.phys.Vec3;

public class ScaleStyle extends Style3D<Vec3> {
    @Override
    protected void applyStyle(StyleMap<DomElement> styleTypes, DomElement instance, Vec3 element, ModelElementRenderer renderer) {
        if(element == null){
            renderer.setScale(1,1,1);
            return;
        }
        renderer.setScale(element.x, element.y, element.z);
    }
}
