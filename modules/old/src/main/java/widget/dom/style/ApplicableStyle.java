package cn.kycraft.lattice.widget.dom.style;

import cn.kycraft.lattice.widget.dom.tree.Element;

public interface ApplicableStyle<V, R, T extends Element<T>> extends StyleApplier<R, V>, StyleType<V, T>, Comparable<ApplicableStyle<?, ?, ?>> {

}
