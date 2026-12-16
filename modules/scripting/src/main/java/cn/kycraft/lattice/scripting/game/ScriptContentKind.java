package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.core.vfs.VfsPath;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.Set;

enum ScriptContentKind {
    BLOCK("block", BuiltInRegistries.BLOCK, Set.of(
            "place", "remove", "load", "unload", "tick", "random_tick", "scheduled_tick",
            "neighbor", "state_change", "inventory_change", "inventory_open", "inventory_close",
            "inventory_click", "inventory_clicked", "use", "attack", "break", "drops")),
    ENTITY("entity", BuiltInRegistries.ENTITY_TYPE, Set.of(
            "spawn", "load", "unload", "remove", "tick", "interact", "attack", "damage", "death",
            "equipment_change", "mount_attempt", "dismount_attempt", "effect_apply", "effect_remove", "effect_expire",
            "goal_start", "goal_tick", "goal_stop", "spawn_attempt", "travel", "drops", "projectile_hit")),
    ITEM("item", BuiltInRegistries.ITEM, Set.of(
            "inventory_tick", "craft", "use", "use_on", "interact_entity", "attack_entity", "finish", "pickup", "toss",
            "use_start", "use_tick", "use_stop")),
    EFFECT("effect", BuiltInRegistries.MOB_EFFECT, Set.of("apply", "tick", "remove", "expire")),
    SOUND("sound", BuiltInRegistries.SOUND_EVENT, Set.of()),
    DEVICE("device", DeviceRegistries.DEVICE, Set.of(
            "load", "create", "change", "remove", "merge", "attribute_add", "attribute_remove")),
    DEVICE_ATTRIBUTE("device_attribute_type", DeviceRegistries.DEVICE_ATTRIBUTE, Set.of()),
    DOCUMENT_COMPONENT("document_component_type", cn.kycraft.lattice.content.document.DocumentComponentRegistries.DOCUMENT_COMPONENT_REGISTRY, Set.of()),
    ITEM_COMPONENT("data_component_type", BuiltInRegistries.DATA_COMPONENT_TYPE, Set.of()),
    FLUID("fluid", BuiltInRegistries.FLUID, Set.of()),
    FLUID_TYPE("fluid_type", NeoForgeRegistries.FLUID_TYPES, Set.of()),
    CREATIVE_TAB("creative_tab", BuiltInRegistries.CREATIVE_MODE_TAB, Set.of());

    private final String prefix;
    final Registry<?> registry;
    final Set<String> hooks;

    ScriptContentKind(String prefix, Registry<?> registry, Set<String> hooks) {
        this.prefix = prefix;
        this.registry = registry;
        this.hooks = hooks;
    }

    String event(String hook) { return "content:" + prefix + "." + hook; }

    ResourceLocation id(String owner, String path) {
        ResourceLocation id = path.indexOf(':') < 0
                ? ResourceLocation.fromNamespaceAndPath(owner, path) : GameData.id(path);
        if (!owner.equals(id.getNamespace())) {
            throw new IllegalArgumentException("Expected content ID in the " + owner + " namespace: " + id);
        }
        VfsPath resourcePath = VfsPath.of(id.getPath());
        if (resourcePath.isRoot() || !resourcePath.asString().equals(id.getPath())) {
            throw new IllegalArgumentException("Invalid content path: " + id);
        }
        return id;
    }

    record Key(ScriptContentKind kind, ResourceLocation id) {}
}
