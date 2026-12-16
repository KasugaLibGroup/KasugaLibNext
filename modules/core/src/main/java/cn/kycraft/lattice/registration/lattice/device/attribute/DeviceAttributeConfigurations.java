package cn.kycraft.lattice.registration.lattice.device.attribute;

import cn.kycraft.lattice.registration.core.IChildrenConfiguration;
import cn.kycraft.lattice.registration.core.IModifierConfigure;

public interface DeviceAttributeConfigurations<S> extends IModifierConfigure<S> {
    default S indexable() {
        return configure(DeviceAttributeModifiers.INDEXABLE);
    }

    default S unique() {
        return configure(DeviceAttributeModifiers.UNIQUE);
    }

    default S notPersistent() {
        return configure(DeviceAttributeModifiers.NOT_PERSISTENT);
    }
}
