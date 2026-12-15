package cn.kycraft.lattice.widget.dom;

import cn.kycraft.lattice.widget.dom.tree.AttributeType;
import cn.kycraft.lattice.widget.dom.tree.Document;
import cn.kycraft.lattice.widget.renderer.ElementRenderer;
import net.minecraft.resources.ResourceLocation;

public class DomSchema implements Document<DomElement, ResourceLocation> {
    @Override
    public DomElement createElement(ResourceLocation elementIdentifier) {
        return null;
    }

    @Override
    public AttributeType<?, DomElement> getAttributeType(ResourceLocation attributeIdentifier) {
        return null;
    }

    public ElementRenderer createRenderer(DomElement domElement) {
        return null;
    }
}
