package probe;
import lib.kasuga.core.compat.CompatCapability;
import lib.kasuga.inject.class_loader.BeanOnlyIn;
@BeanOnlyIn.Client
public final class Probe {
    public static final CompatCapability<String> CAPABILITY = new CompatCapability<>("consumer", () -> "ready");
}
