package cn.kycraft.lattice.widget.renderer.ui.elements;

import cn.kycraft.lattice.widget.dom.DomAttributeType;
import cn.kycraft.lattice.widget.dom.DomElement;
import cn.kycraft.lattice.widget.dom.DomSchema;
import cn.kycraft.lattice.widget.dom.tree.AttributeType;
import cn.kycraft.lattice.widget.renderer.ElementRenderer;
import cn.kycraft.lattice.widget.renderer.ui.UiElement;

public class UiTextElement extends UiElement {

    protected static DomAttributeType<String> TEXT = DomAttributeType.createDefault();

    public UiTextElement(DomSchema schema) {
        super(schema);
    }

    @Override
    protected ElementRenderer createRenderer(DomElement domElement) {
        return new UiTextRenderer(this);
    }

    public String getText() {
        return this.getAttribute(TEXT);
    }

    public void setText(String text) {
        this.setAttribute(TEXT, text);
    }
}
