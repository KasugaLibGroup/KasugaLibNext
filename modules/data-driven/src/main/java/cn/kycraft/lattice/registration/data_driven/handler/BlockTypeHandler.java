package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import java.util.Objects;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.data_driven.property.JsonItemParser;
import cn.kycraft.lattice.registration.data_driven.property.JsonPropertyParser;
import cn.kycraft.lattice.registration.data_driven.context.BuildContext;
import cn.kycraft.lattice.registration.data_driven.state.StatefulBlockFactory;
import cn.kycraft.lattice.registration.data_driven.validation.ValidationContext;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.List;
import java.util.ArrayList;
import java.util.function.Function;

/**
 * Built-in handler for {@code "blocks"} entries and their optional state properties.
 *
 * <p>Delegates factory creation to {@code FactoryRegistry} and rejects {@code state_properties}
 * when the selected factory does not implement {@code StatefulBlockFactory}.</p>
 */
public class BlockTypeHandler extends RegTypeHandler<BlockDef> {

    @Override
    public String getTypeName() { return "blocks"; }

    @Override
    public int getPhase() { return PHASE_CONTENT; }

    @Override
    public BlockDef parse(JsonObject json) {
        BlockDef definition = DataJson.GSON.fromJson(json, BlockDef.class);
        Objects.requireNonNull(definition.id(), "id");
        Objects.requireNonNull(definition.type(), "type");
        return definition;
    }

    @Override
    public void apply(BlockDef definition, BuildContext context) {
        if (definition.stateProperties() != null
                && !(FactoryRegistry.get(definition.type()) instanceof StatefulBlockFactory)) {
            throw new IllegalArgumentException("Block '" + definition.id() + "' declares state_properties, but factory '"
                    + definition.type() + "' does not support them");
        }
        super.apply(definition, context);
    }

    @Override
    protected String resolveRawId(BlockDef definition) {
        return definition.id();
    }

    @Override
    protected String resolveType(BlockDef definition) {
        return definition.type();
    }

    @Override
    protected String resolveRegistryGroup(BlockDef definition) {
        return definition.registryGroup();
    }

    @Override
    protected ResourceLocation resolveCreativeTab(BlockDef definition) {
        String tab = DataJson.creativeTab(definition.itemProperties());
        return tab == null ? null : ResourceLocation.parse(tab);
    }

    @Override
    public void validate(BlockDef definition, ValidationContext context) {
        super.validate(definition, context);
        if (definition.properties() != null) {
            for (var issue : JsonPropertyParser.getInstance().validateStrict(definition.properties())) {
                context.error(
                        cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.CONTENT_INVALID,
                        "/properties" + issue.relativeJsonPointer(),
                        issue.message(),
                        "Fix the block property value according to the strict schema."
                );
            }
        }
        if (definition.itemProperties() != null) {
            for (var issue : JsonItemParser.INSTANCE.validateStrict(definition.itemProperties())) {
                context.error(
                        cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.CONTENT_INVALID,
                        "/item_properties" + issue.relativeJsonPointer(),
                        issue.message(),
                        "Fix the item property value according to the strict schema."
                );
            }
        }
        if (definition.stateProperties() != null
                && context.factoryAvailable(ValidationContext.FactoryType.BLOCK, definition.type())
                && !context.factorySupports(
                        ValidationContext.FactoryType.BLOCK,
                        definition.type(),
                        StatefulBlockFactory.class)) {
            context.error(
                    cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.UNKNOWN_FACTORY,
                    "/type",
                    "Block factory '" + definition.type() + "' does not support state_properties",
                    "Use a StatefulBlockFactory or remove state_properties."
            );
        }
    }

    @Override
    public List<cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim> claims(
            BlockDef definition,
            ValidationContext context
    ) {
        List<cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim> claims =
                new ArrayList<>(super.claims(definition, context));
        if (FactoryRegistry.createsBlockItem(definition.type())) {
            ResourceLocation id = ResourceLocation.tryParse(
                    context.currentDefinition().key().id()
            );
            if (id != null) {
                claims.add(context.claim("minecraft:item", id));
            }
        }
        return List.copyOf(claims);
    }

    @Override
    protected Reg<?, ?> createRegistration(BlockDef definition, String path) {
        FactoryRegistry.BlockFactory factory = FactoryRegistry.get(definition.type());
        if (factory == null) return null;
        if (definition.stateProperties() != null) {
            return ((StatefulBlockFactory) factory).create(path, definition.params(), definition.stateProperties());
        }
        return factory.create(path, definition.params());
    }

    @Override
    @SuppressWarnings("unchecked")
    protected void configureTypeSpecific(BlockDef definition, Reg<?, ?> reg) {
        if (definition.properties() != null) {
            List<Function<BlockBehaviour.Properties, BlockBehaviour.Properties>> mods =
                JsonPropertyParser.getInstance().parseBlockProperties(definition.properties());
            for (Function<BlockBehaviour.Properties, BlockBehaviour.Properties> m : mods) {
                reg.withProperty(BlockBehaviour.Properties.class, m);
            }
        }

        // Parse block-level item_properties and store on the BlockReg.
        // When the child ItemReg calls applyProperties(Item.Properties.class, ...),
        // these modifiers are picked up via the parent chain and naturally
        // override group-level item properties from RegistryGroupHandler.
        if (definition.itemProperties() != null) {
            List<Function<Item.Properties, Item.Properties>> itemMods =
                JsonItemParser.INSTANCE.parseItemProperties(definition.itemProperties());
            for (Function<Item.Properties, Item.Properties> m : itemMods) {
                reg.withProperty(Item.Properties.class, m);
            }
        }
    }
}
