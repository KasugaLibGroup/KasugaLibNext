package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.CreativeTabModifiers;
import cn.kycraft.lattice.registration.data_driven.TypeHandler;
import cn.kycraft.lattice.registration.data_driven.context.BuildContext;
import cn.kycraft.lattice.registration.data_driven.context.JsonRegistryGroup;
import cn.kycraft.lattice.registration.data_driven.context.RegBuildContext;
import cn.kycraft.lattice.registration.data_driven.dedup.EffectiveId;
import cn.kycraft.lattice.registration.data_driven.pipeline.DefinitionKey;
import cn.kycraft.lattice.registration.data_driven.pipeline.HandlerCapability;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim;
import cn.kycraft.lattice.registration.data_driven.validation.ValidationContext;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.List;
import java.util.Set;

/**
 * Base {@link TypeHandler} for content that creates a {@link Reg} node.
 *
 * <p>Subclasses supply the JSON id, create the registration, and may contribute inherited
 * properties such as a registry group, creative tab or item properties. Duplicate ids,
 * registry claims and diagnostics are handled by the shared pipeline.</p>
 *
 * @param <T> the parsed definition type
 */
public abstract class RegTypeHandler<T> implements TypeHandler<T> {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Returns the raw registration id from a parsed definition.
     *
     * <p>The template splits an optional namespace from the path and uses the same value when
     * resolving identity and diagnostics.</p>
     *
     * @param definition parsed content definition
     * @return an id with or without an explicit namespace
     */
    protected abstract String resolveRawId(T definition);

    /**
     * Creates the registration node for the id path. The template supplies the path without its
     * namespace and attaches the namespace, parent group, and creative tab after construction.
     * Returning {@code null} logs a missing-factory warning and skips the definition.
     *
     * @param definition parsed content definition
     * @param path id path without its namespace
     * @return a registration node, or {@code null} to skip this definition
     */
    protected abstract Reg<?, ?> createRegistration(T definition, String path);

    /**
     * The factory type carried by the JSON object definition (e.g. {@code "simple_block"}),
     * as opposed to {@link #getTypeName()} which is the top-level field name (e.g. {@code "blocks"}).
     * Used in diagnostics so log messages name the actual {@code type} value.
     */
    protected String resolveType(T definition) { return getTypeName(); }

    /** Applies registration modifiers specific to this definition type after common setup. */
    protected void configureTypeSpecific(T definition, Reg<?, ?> reg) {}

    /** Returns the optional registry-group id to which the generated node should attach. */
    protected String resolveRegistryGroup(T definition) { return null; }

    /**
     * Reserved hook for resolving item properties. The current template does not call this hook;
     * subclasses that need item modifiers should apply them from {@link #configureTypeSpecific}.
     */
    protected JsonObject resolveItemProperties(T definition) { return null; }

    /** Returns an explicit creative-tab id, or {@code null} to inherit it from the registry group. */
    protected ResourceLocation resolveCreativeTab(T definition) { return null; }

    /** Returns the factory category used by strict preflight for this handler. */
    protected ValidationContext.FactoryType factoryType() {
        return ValidationContext.FactoryType.BLOCK;
    }

    /** Returns the Minecraft registry id claimed by this handler, or {@code null} for no claim. */
    protected String claimRegistry(T definition) {
        return switch (getTypeName()) {
            case "blocks" -> "minecraft:block";
            case "items" -> "minecraft:item";
            default -> null;
        };
    }

    protected String resolveNamespace(String rawId) {
        String[] parts = rawId.split(":", 2);
        return parts.length > 1 ? parts[0] : "minecraft";
    }

    /** Returns the path segment of a raw id, or the whole id when it has no namespace. */
    protected String resolvePath(String rawId) {
        String[] parts = rawId.split(":", 2);
        return parts.length > 1 ? parts[1] : parts[0];
    }

    /**
     * Identity used for duplicate resolution: the raw id normalized to the namespace it will actually
     * register under (see {@link EffectiveId}). This makes {@code "foo"} and {@code "minecraft:foo"}
     * collide as they should, instead of silently registering the same location twice.
     *
     * @param modId      the owning mod's id, used for ids without their own namespace
     * @param definition the parsed block or item definition
     * @return the effective id of {@code definition}
     */
    @Override
    public String resolveIdentity(String modId, T definition) {
        return EffectiveId.ofLegacy(modId, resolveRawId(definition));
    }

    @Override
    public String resolveIdentity(String modId, T definition, boolean strict) {
        return strict
                ? EffectiveId.of(modId, resolveRawId(definition))
                : resolveIdentity(modId, definition);
    }

    @Override
    public Set<HandlerCapability> capabilities() {
        return Set.of(
                HandlerCapability.STRICT_PREFLIGHT,
                HandlerCapability.REGISTRY_CLAIMS
        );
    }

    @Override
    public boolean strictValidationImplemented() {
        return true;
    }

    @Override
    public void validate(T definition, ValidationContext context) {
        String rawId = resolveRawId(definition);
        int namespaceSeparator = rawId == null ? -1 : rawId.indexOf(':');
        if (rawId == null || namespaceSeparator <= 0
                || namespaceSeparator == rawId.length() - 1
                || ResourceLocation.tryParse(rawId) == null) {
            context.error(
                    cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.INVALID_IDENTITY,
                    "/id",
                    "Id '" + rawId + "' must be an explicit, valid namespace-qualified resource location",
                    "Write the id as '<namespace>:<path>'."
            );
        }

        String factory = resolveType(definition);
        if (factory == null || factory.isBlank()
                || !context.factoryAvailable(factoryType(), factory)) {
            context.error(
                    cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.UNKNOWN_FACTORY,
                    "/type",
                    "No " + factoryType() + " factory is registered as '" + factory + "'",
                    "Register the factory before starting strict preparation."
            );
        }

        String registryGroup = resolveRegistryGroup(definition);
        DefinitionKey groupKey = registryGroup == null
                ? null
                : new DefinitionKey("registry_groups", registryGroup);
        if (groupKey != null && context.find(groupKey).isEmpty()) {
            context.error(
                    cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code.UNKNOWN_REGISTRY_GROUP,
                    "/registry_group",
                    "Unknown registry group '" + registryGroup + "'",
                    "Define the group in registry_groups or remove registry_group."
            );
        } else if (groupKey != null) {
            context.requireDefinition(groupKey, "/registry_group");
        }
    }

    @Override
    public List<RegistryClaim> claims(T definition, ValidationContext context) {
        String registry = claimRegistry(definition);
        if (registry == null) return List.of();
        ResourceLocation id = ResourceLocation.tryParse(
                context.currentDefinition().key().id()
        );
        if (id == null) return List.of();
        return List.of(context.claim(registry, id));
    }

    /**
     * Creates and attaches one registration node.
     *
     * <p>A {@code null} factory result is logged and skipped. Runtime failures are rethrown in
     * strict mode; legacy mode logs and skips the definition.</p>
     *
     * @param definition parsed definition to apply
     * @param baseContext registration build context supplied by the data-driven loader
     */
    @Override
    public void apply(T definition, BuildContext baseContext) {
        RegBuildContext context = (RegBuildContext) baseContext;
        try {
            String rawId = resolveRawId(definition);
            String path = resolvePath(rawId);
            String namespace = resolveNamespace(rawId);

            Reg<?, ?> reg = createRegistration(definition, path);
            if (reg == null) {
                LOGGER.warn("No factory for type '{}' (id '{}')", resolveType(definition), rawId);
                return;
            }

            if (rawId.indexOf(':') >= 0 && (context.isStrict() || !namespace.equals("minecraft"))) {
                reg.withProperty(ResourceLocation.class,
                    loc -> ResourceLocation.fromNamespaceAndPath(namespace, loc.getPath()));
            }

            String registryGroupId = resolveRegistryGroup(definition);
            if (registryGroupId != null) {
                JsonRegistryGroup group = context.getRegistryGroup(registryGroupId);
                reg.setParent(group != null ? group : context.getRootGroup());
            } else {
                reg.setParent(context.getRootGroup());
            }

            ResourceLocation tab = resolveCreativeTab(definition);
            if (tab != null) {
                reg.configure(CreativeTabModifiers.set(() -> tab));
            } else if (registryGroupId != null) {
                ResourceLocation groupTab = context.getRegistryGroupCreativeTab(registryGroupId);
                if (groupTab != null) {
                    reg.configure(CreativeTabModifiers.set(() -> groupTab));
                }
            }

            configureTypeSpecific(definition, reg);

            if (context.getReg(getTypeName(), rawId) != null) {
                LOGGER.warn("Duplicate id '{}' in field '{}' reached the apply phase; the loader should "
                        + "already have resolved it, so a registration was likely built directly instead "
                        + "of through the data-driven loader", rawId, getTypeName());
            }
            context.putReg(getTypeName(), rawId, reg);
        } catch (RuntimeException e) {
            if (context.isStrict()) throw e;
            LOGGER.warn("Failed to apply registration for '{}': {}",
                resolveRawId(definition), e.getMessage());
            LOGGER.debug("Full stack trace", e);
        }
    }
}
