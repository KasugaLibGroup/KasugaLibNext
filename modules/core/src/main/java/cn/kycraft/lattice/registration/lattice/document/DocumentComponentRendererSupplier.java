package cn.kycraft.lattice.registration.lattice.document;

import cn.kycraft.lattice.content.document.DocumentComponentRenderer;

import java.util.function.Supplier;

public interface DocumentComponentRendererSupplier<T> {
    public DocumentComponentRenderer<T> get();
}
