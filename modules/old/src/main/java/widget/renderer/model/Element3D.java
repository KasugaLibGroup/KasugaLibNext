package cn.kycraft.lattice.widget.renderer.model;

import cn.kycraft.lattice.rendering.RenderContext;
import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.DomSchema;
import cn.kycraft.lattice.widget.renderer.ElementRenderer;

public class Element3D extends DomElement {
    public Element3D(DomSchema schema) {
        super(schema);
    }

    @Override
    protected ElementRenderer createRenderer(DomElement domElement) {
        return new ModelElementRenderer(this);
    }
}
