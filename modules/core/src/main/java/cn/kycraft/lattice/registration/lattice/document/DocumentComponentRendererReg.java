package cn.kycraft.lattice.registration.lattice.document;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.content.document.DocumentComponentRenderer;
import cn.kycraft.lattice.content.document.DocumentComponentType;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.beans.rendering.RenderingRegistry;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.stages.RegistrationStage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

public class DocumentComponentRendererReg<T> extends Reg<DocumentComponentRendererReg<T>, Void> implements DocumentComponentConfigurations<DocumentComponentRendererReg<T>> {

    private final Supplier<DocumentComponentRendererSupplier<T>> renderer;

    public DocumentComponentRendererReg(Supplier<DocumentComponentRendererSupplier<T>> renderer) {
        this.renderer = renderer;
    }

    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(RegistrationStage.BAKING_COMPLETE, ctx -> {
            Collection<DocumentComponentType<?>> types = transform(DocumentComponentRendererModifiers.DOCUMENT_COMPONENTS, new ArrayList<>());
            for (DocumentComponentType<?> type : types) {
                //noinspection unchecked
                Lattice.getBean(RenderingRegistry.class).registerDocumentComponentRenderer(
                        (DocumentComponentType<T>) type, this.renderer
                );
            }
        });
    }

    @Override
    public Void getEntry() {
        return null;
    }
}
