package cn.kycraft.lattice.widget.renderer.ui.elements;

import cn.kycraft.lattice.rendering.RenderContext;
import cn.kycraft.lattice.widget.renderer.ui.UiElement;
import cn.kycraft.lattice.widget.renderer.ui.UiElementRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;

public class UiTextRenderer extends UiElementRenderer {
    private final UiTextElement textElement;

    public UiTextRenderer(UiTextElement element) {
        super(element);
        this.textElement = element;
    }

    @Override
    public double renderSelf(RenderContext context) {

    }
}
