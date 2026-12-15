package cn.kycraft.lattice.widget.renderer.ui.style;

import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.DomStyleType;
import cn.kycraft.lattice.widget.dom.style.StyleMap;
import cn.kycraft.lattice.widget.renderer.ui.UiElementRenderer;

public class UiElementStyle<T> implements DomStyleType<T> {
    @Override
    public final void applyStyle(StyleMap<DomElement> styleTypes, DomElement instance, T element) {
        if(!(instance.getRenderer() instanceof UiElementRenderer renderer)) {
            return;
        }
        this.applyStyle(styleTypes, instance, element, renderer);
    }

    protected void applyStyle(StyleMap<DomElement> styleTypes, DomElement instance, T element, UiElementRenderer renderer) {

    }
}
