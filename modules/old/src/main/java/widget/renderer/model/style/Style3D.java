package cn.kycraft.lattice.widget.renderer.model.style;

import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.DomStyleType;
import cn.kycraft.lattice.widget.dom.style.StyleMap;
import cn.kycraft.lattice.widget.renderer.model.ModelElementRenderer;

public class Style3D<T, R> implements DomStyleType<T, R> {
    @Override
    public final void applyStyle(StyleMap<DomElement> styleTypes, DomElement instance, T element) {
        if(!(instance.getRenderer() instanceof ModelElementRenderer renderer)) {
            return;
        }
        this.applyStyle(styleTypes, instance, element, renderer);
    }

    protected void applyStyle(StyleMap<DomElement> styleTypes, DomElement instance, T element, ModelElementRenderer renderer) {

    }
}
