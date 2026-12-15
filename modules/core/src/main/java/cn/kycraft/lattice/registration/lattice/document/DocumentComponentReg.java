package cn.kycraft.lattice.registration.lattice.document;

import cn.kycraft.lattice.content.document.DocumentComponentRegistries;
import cn.kycraft.lattice.content.document.DocumentComponentType;
import cn.kycraft.lattice.registration.minecraft.common.MinecraftDeferRegistryReg;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Supplier;

public class DocumentComponentReg<T extends DocumentComponentType<?>> extends MinecraftDeferRegistryReg<DocumentComponentReg<T>, DocumentComponentType<?>, T> {

    private final Supplier<T> supplier;

    public DocumentComponentReg(String name, Supplier<T> supplier) {
        super(name, DocumentComponentRegistries.DOCUMENT_COMPONENT_KEY);
        this.supplier = supplier;
    }

    @Override
    protected T createObject(ResourceLocation id) {
        return supplier.get();
    }
}
