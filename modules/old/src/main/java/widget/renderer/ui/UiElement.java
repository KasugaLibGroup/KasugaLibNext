package cn.kycraft.lattice.widget.renderer.ui;

import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.DomSchema;
import cn.kycraft.lattice.widget.renderer.ElementRenderer;

public class UiElement extends DomElement {
    public UiElement(DomSchema schema) {
        super(schema);
    }

    @Override
    protected ElementRenderer createRenderer(DomElement domElement) {
        return new UiElementRenderer(this);
    }
}
