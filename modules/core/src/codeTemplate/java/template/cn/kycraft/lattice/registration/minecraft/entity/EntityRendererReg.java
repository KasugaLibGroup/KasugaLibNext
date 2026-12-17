package template.cn.kycraft.lattice.registration.minecraft.entity;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.internal.generator.annotations.CodeTemplate;
import cn.kycraft.lattice.internal.generator.annotations.RegGenerator;
import cn.kycraft.lattice.internal.generator.facades.RegFacade;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.beans.rendering.RenderingRegistry;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.minecraft.entity.EntityRendererBuilder;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/** Registers an entity renderer builder for selected entity types on the client. */
@CodeTemplate(generator = "Reg")
@RegGenerator(
        modifiers = {
                @RegGenerator.Modifier(
                        type = "EntityTypes",
                        target = Collection.class,
                        extendedType = "Collection<EntityType<?>>"
                )
        }
)
public class EntityRendererReg<E extends Entity> extends Reg<EntityRendererReg<E>, Void> {

    private final Supplier<EntityRendererBuilder<E>> provider;

    /**
     * Creates a renderer registration.
     *
     * @param provider supplies the renderer builder when the client registration stage runs
     */
    public EntityRendererReg(Supplier<EntityRendererBuilder<E>> provider) {
        super();
        this.provider = provider;
    }

    @Override
    public void register(RegisterContext<?> context) {
        super.register(context);
        context.onStage(RegistrationStage.BAKING_COMPLETE, (ctx)->{
            Collection<EntityType<?>> validEntities = RegFacade.transformObject("EntityTypes", new HashSet<>());
            for (EntityType<?> validEntity : validEntities) {
                //noinspection unchecked
                Lattice.getBean(RenderingRegistry.class)
                        .registerEntityRenderer((EntityType<E>) validEntity, provider);
            }
        });
    }

    @Override
    public Void getEntry() {
        throw new IllegalStateException("EntityRendererReg does not have an entry");
    }

    public void block() {}

    @RegGenerator.ModifyFunction(type = "EntityTypes")
    public Collection<EntityType<?>> withEntity(Collection<EntityType<?>> originalValue, Supplier<EntityType<?>> entitySupplier) {
        originalValue.add(entitySupplier.get());
        return originalValue;
    }

    @RegGenerator.ModifyFunction(type = "EntityTypes")
    public Collection<EntityType<?>> withEntities(Collection<EntityType<?>> originalValue, BiPredicate<ResourceLocation, EntityType<?>> predicate) {
        LinkedList<EntityType<?>> matchedList = new LinkedList<>();
        for (Map.Entry<ResourceKey<EntityType<?>>, EntityType<?>> entry : BuiltInRegistries.ENTITY_TYPE.entrySet()) {
            if (predicate.test(entry.getKey().location(), entry.getValue())) {
                matchedList.add(entry.getValue());
            }
        }
        originalValue.addAll(matchedList);
        return originalValue;
    }
}
