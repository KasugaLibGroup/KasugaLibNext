package cn.kycraft.lattice.registration.data_driven;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.context.BuildContext;
import cn.kycraft.lattice.registration.data_driven.pipeline.DefinitionKey;
import cn.kycraft.lattice.registration.data_driven.pipeline.HandlerCapability;
import cn.kycraft.lattice.registration.data_driven.pipeline.ArtifactPreparationContext;
import cn.kycraft.lattice.registration.data_driven.pipeline.LocatedDefinition;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim;
import cn.kycraft.lattice.registration.data_driven.validation.ValidationContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Extension point for one top-level data-driven content type.
 *
 * <p>Handlers are registered in {@code TypeHandlerRegistry} and run in three phases:
 * groups ({@link #PHASE_GROUPS}), blocks and items ({@link #PHASE_CONTENT}), and embedded
 * definitions such as block entities ({@link #PHASE_EMBEDDED}). A handler parses raw JSON
 * without side effects, optionally validates and declares registry claims, and finally applies
 * the definition to a {@link BuildContext}.</p>
 *
 * <pre>{@code
 * public final class WidgetHandler implements TypeHandler<WidgetDef> {
 *     public String getTypeName() { return "widgets"; }
 *     public int getPhase() { return PHASE_CONTENT; }
 *     public WidgetDef parse(JsonObject json) { ... }
 *     public void apply(WidgetDef definition, BuildContext context) { ... }
 * }
 * }</pre>
 *
 * @param <T> the parsed definition type
 */
public interface TypeHandler<T> {

    /** Construction-phase handler applied first: groups must exist before content attaches to them. */
    int PHASE_GROUPS = 0;

    /** Construction-phase handler applied after groups: blocks and items. */
    int PHASE_CONTENT = 1;

    /** Construction-phase handler applied after its parent blocks: embedded entities (block entities). */
    int PHASE_EMBEDDED = 2;

    /** Top-level JSON field this handler consumes, e.g. {@code "blocks"} or {@code "items"}. */
    String getTypeName();

    /** Parses one JSON object into an immutable or handler-private definition value. */
    T parse(JsonObject json);

    /**
     * Lifecycle phase this handler is applied in. Handlers with a lower value are applied first
     * within their phase; groups must be applied before blocks/items so that blocks can attach to
     * already-created groups, and embedded entities after their parent blocks.
     */
    int getPhase();

    /** Registers the parsed definition into the supplied build context. */
    void apply(T definition, BuildContext context);

    /**
     * Capabilities declared to strict multi-source preparation. Existing handlers retain their
     * historical behavior by declaring none; strict callers reject those handlers before apply.
     */
    default Set<HandlerCapability> capabilities() {
        return Set.of();
    }

    /**
     * Whether this handler explicitly implements its strict preflight contract.
     *
     * <p>Declaring {@link HandlerCapability#STRICT_PREFLIGHT} is not enough: strict callers require
     * this separate opt-in so a handler cannot inherit the historical no-op validation default and
     * accidentally pass a strict session. Legacy callers do not inspect this method.
     */
    default boolean strictValidationImplemented() {
        return false;
    }

    /**
     * Performs side-effect-free validation against the complete prepared definition directory.
     * Handlers that support strict preparation must implement this method.
     */
    default void validate(T definition, ValidationContext context) {
    }

    /**
     * Compiles immutable domain artifacts once after all definitions have been selected and checked.
     * The returned types become available through {@link cn.kycraft.lattice.registration.data_driven.pipeline.PreparedContent#artifacts()}
     * and the apply {@link BuildContext}. Diagnostics must be reported through the per-definition
     * validation contexts supplied by {@code context}.
     */
    default Map<Class<?>, ?> prepareArtifacts(
            List<? extends LocatedDefinition<?>> definitions,
            ArtifactPreparationContext context
    ) {
        return Map.of();
    }

    /**
     * Declares every final Minecraft registry entry produced by this definition.
     * The return value is empty for configuration handlers and may be empty for a registration
     * handler whose factory creates no direct registry entry in this session.
     */
    default List<RegistryClaim> claims(T definition, ValidationContext context) {
        return List.of();
    }

    /**
     * Returns the definition that must be applied before this one. This is used for stable parent
     * ordering and cycle detection inside a handler phase.
     */
    default DefinitionKey parentDefinition(T definition) {
        return null;
    }

    /**
     * Top-level JSON field whose entries carry this handler's data as a nested object. An embedded
     * type never occupies a top-level field of its own; it only ever arrives through
     * {@link #extractEmbedded(JsonObject)}. {@code null} means "this is a top-level type".
     */
    default String getParentTypeName() { return null; }

    /**
     * Key inside a parent entry's object that holds this embedded type's definition, e.g.
     * {@code block_entity} inside a {@code blocks} entry. Only meaningful when
     * {@link #getParentTypeName()} is non-null; diagnostics name it so an author who wrote the type
     * as a top-level field is told exactly where it belongs.
     *
     * @return the embedded key, or {@code null} when this handler is not embedded
     */
    default String getEmbeddedKeyName() { return null; }

    /**
     * Extracts this handler's definitions from one parent definition when
     * {@link #getParentTypeName()} is non-null.
     *
     * <p>Return {@code null} or an empty list when the parent contains no embedded value. Returned
     * objects are passed to {@link #parse(JsonObject)} and then follow this handler's normal
     * validation, identity, and apply lifecycle.</p>
     *
     * @param parentJson one parsed entry belonging to the declared parent type
     * @return the embedded JSON objects, or {@code null} when none are present
     */
    default List<JsonObject> extractEmbedded(JsonObject parentJson) { return null; }

    /**
     * Stable identity of one parsed definition within its own type field, used by the loader to
     * resolve duplicate ids before any registration side effect happens. Two definitions of the same
     * handler that return equal, non-{@code null} identities are duplicates.
     *
     * <p>The default returns {@code null}, meaning "no identity, never deduplicated", so custom
     * handlers (e.g. a generic effect type with no registry id) keep working unchanged.
     *
     * @param modId      the owning mod's id, for ids that carry no namespace of their own
     * @param definition the parsed definition
     * @return the normalized identity, or {@code null} to opt out of duplicate detection
     */
    default String resolveIdentity(String modId, T definition) { return null; }

    /**
     * Policy-aware identity used by the strict multi-source pipeline. Legacy handlers keep their
     * previous behavior unless they opt into the distinction explicitly.
     */
    default String resolveIdentity(String modId, T definition, boolean strict) {
        return resolveIdentity(modId, definition);
    }
}
