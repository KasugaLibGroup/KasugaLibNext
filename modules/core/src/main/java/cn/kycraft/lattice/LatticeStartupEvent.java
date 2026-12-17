package cn.kycraft.lattice;

import net.neoforged.bus.api.Event;
import net.neoforged.fml.event.IModBusEvent;

/**
 * Mod-bus event posted after the shared Lattice context has finished starting.
 *
 * <p>Listeners may resolve beans with {@link Lattice#getBean(Class)} and configure registries
 * that were attached before startup. For code that can run either before or after startup,
 * prefer {@link Lattice#afterRunning(net.neoforged.bus.api.IEventBus, Runnable)}.</p>
 */
public class LatticeStartupEvent extends Event implements IModBusEvent {

}
