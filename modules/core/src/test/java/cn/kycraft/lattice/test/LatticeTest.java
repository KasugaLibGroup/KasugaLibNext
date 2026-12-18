package cn.kycraft.lattice.test;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.test.registration.ConfigurationTest;
import cn.kycraft.lattice.test.registration.MinecraftRegistrationTest;
import cn.kycraft.lattice.test.registration.minecraft.RenderingRegistryTest;
import cn.kycraft.lattice.test.registration.minecraft.block.BlockRegistryTest;
import cn.kycraft.lattice.test.registration.minecraft.block.shape.ShapeBindingTestBlocks;
import cn.kycraft.lattice.test.registration.minecraft.block_entity.BlockEntityRegistryTest;
import cn.kycraft.lattice.test.registration.minecraft.effect.EffectRegistryTest;
import cn.kycraft.lattice.test.registration.minecraft.entity.EntityRegistryTest;
import cn.kycraft.lattice.test.registration.minecraft.item.ItemRegistryTest;
import cn.kycraft.lattice.test.registration.minecraft.payload.PayloadRegistryTest;
import cn.kycraft.lattice.test.registration.minecraft.sound.SoundRegistryTest;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod(Lattice.MODID)
public class LatticeTest {
    public LatticeTest(IEventBus modEventBus, ModContainer modContainer) {
        // Register all test registrations with the mod event bus
        BlockRegistryTest.registry.register(modEventBus);
        ShapeBindingTestBlocks.REGISTRY.register(modEventBus);
        ItemRegistryTest.registry.register(modEventBus);
        EffectRegistryTest.registry.register(modEventBus);
        EntityRegistryTest.registry.register(modEventBus);
        SoundRegistryTest.registry.register(modEventBus);
        BlockEntityRegistryTest.registry.register(modEventBus);
        MinecraftRegistrationTest.registry.register(modEventBus);
        ConfigurationTest.registry.register(modEventBus);
        RenderingRegistryTest.registry.register(modEventBus);
        PayloadRegistryTest.registry.register(modEventBus);
    }
}
