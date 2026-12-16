package probe;
import cn.kycraft.lattice.core.compat.CompatCapability;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
@BeanOnlyIn.Client
public final class Probe {
    public static final CompatCapability<String> CAPABILITY = new CompatCapability<>("consumer", () -> "ready");
}
