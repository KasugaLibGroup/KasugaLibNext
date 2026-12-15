package cn.kycraft.lattice.widget.renderer.model.style;

import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.style.StyleMap;
import cn.kycraft.lattice.widget.renderer.model.ModelElementRenderer;
import net.minecraft.world.phys.Vec3;

public class TranslateStyle extends Style3D<Vec3> {
    @Override
    protected void applyStyle(StyleMap<DomElement> styleTypes, DomElement instance, Vec3 element, ModelElementRenderer renderer) {
        if(element == null){
            renderer.setTranslate(1,1,1);
            return;
        }
        renderer.setTranslate(element.x, element.y, element.z);
    }
}
