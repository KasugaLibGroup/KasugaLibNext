package cn.kycraft.lattice.widget.renderer;

import cn.kycraft.lattice.rendering.RenderContext;
import cn.kycraft.lattice.widget.dom.DomElement;

public interface ElementRenderer {

    void addElement(DomElement element, int index);

    void removeElement(DomElement element, int index);

    void render(RenderContext context);
}
